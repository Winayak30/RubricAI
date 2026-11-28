package com.rubricai.submission;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.common.config.RateLimitProperties;
import com.rubricai.common.config.SubmissionProperties;
import com.rubricai.common.error.ConflictException;
import com.rubricai.common.error.InvalidRequestException;
import com.rubricai.common.error.UnprocessableEntityException;
import com.rubricai.common.ratelimit.RateLimitExceededException;
import com.rubricai.common.ratelimit.RateLimitResult;
import com.rubricai.common.ratelimit.RedisRateLimiter;
import com.rubricai.common.web.PageRequests;
import com.rubricai.common.web.PageResponse;
import com.rubricai.common.web.TraceIdFilter;
import com.rubricai.exam.rubric.RubricService;
import com.rubricai.submission.dto.SubmissionCreateResponse;
import com.rubricai.submission.dto.SubmissionEvaluationView;
import com.rubricai.submission.dto.SubmissionRequest;
import com.rubricai.submission.dto.SubmissionResponse;
import com.rubricai.submission.publish.SubmissionPublisherService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SubmissionService {

    private static final Sort BY_CREATED_AT_DESC = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SubmissionRepository submissions;
    private final RubricService rubric;
    private final RedisRateLimiter rateLimiter;
    private final RateLimitProperties rateLimits;
    private final SubmissionProperties submissionProperties;
    private final SubmissionPublisherService publisherService;
    private final ObjectProvider<SubmissionEvaluationLookup> evaluationLookup;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readOnlyTx;

    public SubmissionService(SubmissionRepository submissions,
                             RubricService rubric,
                             RedisRateLimiter rateLimiter,
                             RateLimitProperties rateLimits,
                             SubmissionProperties submissionProperties,
                             SubmissionPublisherService publisherService,
                             ObjectProvider<SubmissionEvaluationLookup> evaluationLookup,
                             Clock clock,
                             PlatformTransactionManager txManager) {
        this.submissions = submissions;
        this.rubric = rubric;
        this.rateLimiter = rateLimiter;
        this.rateLimits = rateLimits;
        this.submissionProperties = submissionProperties;
        this.publisherService = publisherService;
        this.evaluationLookup = evaluationLookup;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
    }

    public SubmissionCreateResponse submit(SubmissionRequest request, String idempotencyKey, AuthenticatedUser caller) {
        // 1. Rate limiting per student id
        checkRateLimit(caller.id());

        // 2. Validate idempotency key format
        IdempotencyKeys.validate(idempotencyKey);

        // 3. Validate answerText length against configured maximum
        if (request.answerText() != null && request.answerText().length() > submissionProperties.maxAnswerLength()) {
            throw new InvalidRequestException("answerText",
                    "must not exceed " + submissionProperties.maxAnswerLength() + " characters");
        }

        // 4. Pre-check for existing row with same (student_id, idempotency_key)
        Optional<Submission> existing = submissions.findByStudentIdAndIdempotencyKey(caller.id(), idempotencyKey);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), request);
        }

        // 5. Semantic validation: question exists (404 if missing) and rubric is complete (422 if not)
        boolean complete = rubric.isComplete(request.questionId());
        if (!complete) {
            throw new UnprocessableEntityException("The rubric for this question is incomplete");
        }

        // 6. Insert in transaction; unique constraint on (student_id, idempotency_key) handles races
        try {
            return tx.execute(status -> {
                Optional<Submission> insideTx = submissions.findByStudentIdAndIdempotencyKey(caller.id(), idempotencyKey);
                if (insideTx.isPresent()) {
                    return handleExisting(insideTx.get(), request);
                }

                Instant now = clock.instant();
                Submission submission = submissions.saveAndFlush(new Submission(
                        request.questionId(),
                        caller.id(),
                        request.answerText(),
                        idempotencyKey,
                        now));

                UUID submissionId = submission.getId();
                String traceId = MDC.get(TraceIdFilter.MDC_KEY);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        publisherService.publishAndMark(submissionId, traceId);
                    }
                });

                return SubmissionCreateResponse.from(submission);
            });
        } catch (DataIntegrityViolationException ex) {
            Submission raced = submissions.findByStudentIdAndIdempotencyKey(caller.id(), idempotencyKey)
                    .orElseThrow(() -> ex);
            return handleExisting(raced, request);
        }
    }

    public PageResponse<SubmissionResponse> list(AuthenticatedUser caller, Pageable requested) {
        return readOnlyTx.execute(status -> {
            Pageable pageable = PageRequests.of(requested, BY_CREATED_AT_DESC);
            Page<Submission> page = submissions.findByStudentId(caller.id(), pageable);
            SubmissionEvaluationLookup lookup = evaluationLookup.getIfAvailable();
            if (lookup == null || page.isEmpty()) {
                return PageResponse.from(page, SubmissionResponse::from);
            }
            List<UUID> ids = page.map(Submission::getId).getContent();
            Map<UUID, SubmissionEvaluationView> summaries = lookup.findForSubmissions(ids);
            return PageResponse.from(page, s -> SubmissionResponse.from(s, summaries.get(s.getId())));
        });
    }

    public SubmissionResponse get(UUID id, AuthenticatedUser caller) {
        return readOnlyTx.execute(status -> {
            Submission submission = submissions.findById(id)
                    .orElseThrow(() -> Ownership.notFound("Submission"));
            if (!submission.getStudentId().equals(caller.id())) {
                throw Ownership.notFound("Submission");
            }
            SubmissionEvaluationLookup lookup = evaluationLookup.getIfAvailable();
            SubmissionEvaluationView evaluation = lookup == null
                    ? null
                    : lookup.findForSubmission(id).orElse(null);
            return SubmissionResponse.from(submission, evaluation);
        });
    }

    private void checkRateLimit(UUID studentId) {
        String key = "rl:submission:" + studentId;
        RateLimitResult result = rateLimiter.tryAcquire(
                key,
                rateLimits.submission().maxAttempts(),
                rateLimits.submission().window());
        if (!result.allowed()) {
            throw new RateLimitExceededException(result.retryAfterSeconds());
        }
    }

    private SubmissionCreateResponse handleExisting(Submission existing, SubmissionRequest request) {
        if (existing.getQuestionId().equals(request.questionId())
                && existing.getAnswerText().equals(request.answerText())) {
            return SubmissionCreateResponse.from(existing);
        }
        throw new ConflictException("Idempotency key was already used with a different question or answer");
    }
}

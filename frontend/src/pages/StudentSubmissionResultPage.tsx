import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StudentQuestionResponse, SubmissionResponse } from '../api/types';
import { ErrorBanner } from '../components/ErrorBanner';
import { EvidenceHighlighter } from '../components/EvidenceHighlighter';
import { formatScore, MarginScore } from '../components/MarginScore';
import { RuledSkeleton } from '../components/RuledSkeleton';

export function StudentSubmissionResultPage() {
  const { id } = useParams<{ id: string }>();
  const [activeEvidence, setActiveEvidence] = useState<string | null>(null);
  const [pollDelay, setPollDelay] = useState(1200);

  const submissionQuery = useQuery<SubmissionResponse>({
    queryKey: ['student', 'submission', id],
    queryFn: () => api.submissions.get(id!),
    enabled: Boolean(id),
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      if (status === 'PENDING' || status === 'PROCESSING') {
        return pollDelay;
      }
      return false;
    },
  });

  useEffect(() => {
    const status = submissionQuery.data?.status;
    if (status === 'PENDING' || status === 'PROCESSING') {
      const timer = window.setTimeout(() => {
        setPollDelay((prev) => Math.min(4000, Math.round(prev * 1.4)));
      }, pollDelay);
      return () => window.clearTimeout(timer);
    }
  }, [submissionQuery.data?.status, pollDelay]);

  const submission = submissionQuery.data;

  const questionQuery = useQuery({
    queryKey: ['student', 'question', submission?.questionId],
    queryFn: () => api.questions.get<StudentQuestionResponse>(submission!.questionId),
    enabled: Boolean(submission?.questionId),
  });

  if (submissionQuery.isLoading) {
    return (
      <div className="mx-auto max-w-5xl px-6 py-10">
        <RuledSkeleton lines={6} label="Opening marked paper" />
      </div>
    );
  }

  if (submissionQuery.error || !submission) {
    return (
      <div className="mx-auto max-w-4xl px-6 py-10">
        <ErrorBanner error={submissionQuery.error || new Error('Submission not found.')} />
        <div className="mt-4">
          <Link to="/student/submissions" className="text-sm underline">
            ← Back to My Submissions
          </Link>
        </div>
      </div>
    );
  }

  const evaluation = submission.evaluation;
  const isPendingOrProcessing =
    submission.status === 'PENDING' || submission.status === 'PROCESSING';
  const isFailed = submission.status === 'FAILED';
  const isNeedsReview =
    submission.status === 'DONE' && (!evaluation || evaluation.status === 'NEEDS_REVIEW');
  const isGraded =
    submission.status === 'DONE' &&
    evaluation !== null &&
    (evaluation.status === 'AUTO_APPROVED' || evaluation.status === 'REVIEWED');

  const evidenceSpans =
    isGraded && evaluation.criteria
      ? evaluation.criteria.map((c) => ({
          quote: c.evidence,
          criterionLabel: c.description,
        }))
      : [];

  return (
    <div className="mx-auto max-w-6xl px-6 py-10">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-rule pb-4">
        <div className="flex items-center gap-2 font-mono text-xs uppercase tracking-widest text-ink-muted">
          <Link to="/student/submissions" className="underline hover:text-ink">
            My Submissions
          </Link>
          <span>/</span>
          <span>Marked Paper</span>
        </div>
        <span className="font-mono text-xs text-ink-muted">
          Submitted {new Date(submission.createdAt).toLocaleString()}
        </span>
      </div>

      {/* Question Prompt */}
      <div className="mt-6 border-b border-rule pb-5">
        <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">Question</p>
        <h1 className="mt-2 font-serif text-2xl font-medium leading-snug text-ink">
          {questionQuery.data?.text || 'Loading question…'}
        </h1>
      </div>

      {/* Two-column marked paper layout */}
      <div className="mt-8 grid gap-10 lg:grid-cols-[1.15fr_0.85fr]">
        {/* Left: Student's answer with ochre evidence highlights */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
              Your Submitted Answer
            </h2>
            {evidenceSpans.length > 0 ? (
              <span className="font-mono text-[11px] text-ink-muted">
                Ochre highlights show cited evidence
              </span>
            ) : null}
          </div>

          <div className="border border-rule bg-paper-dark/25 p-6">
            <EvidenceHighlighter
              text={submission.answerText}
              spans={evidenceSpans}
              activeQuote={activeEvidence}
            />
          </div>
        </section>

        {/* Right: Evaluation / Awaiting teacher review / In progress */}
        <aside className="space-y-6">
          {isPendingOrProcessing ? (
            <div className="border border-rule bg-paper-dark/30 p-6">
              <p className="font-mono text-xs uppercase tracking-widest text-ochre">
                {submission.status === 'PENDING' ? 'Received' : 'Being evaluated'}
              </p>
              <h2 className="mt-2 font-serif text-2xl font-semibold text-ink">
                Evaluation in progress
              </h2>
              <p className="mt-2 text-sm text-ink-muted">
                Your answer is being scored against the rubric. This page updates automatically.
              </p>
            </div>
          ) : null}

          {isFailed ? (
            <div role="alert" className="border border-red-pen/50 bg-red-pen/5 p-6">
              <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
                Evaluation failed
              </p>
              <h2 className="mt-2 font-serif text-2xl font-semibold text-ink">
                Could not complete grading
              </h2>
              <p className="mt-2 text-sm text-ink-muted">
                An error occurred while evaluating this answer. Please contact your instructor or
                submit again.
              </p>
            </div>
          ) : null}

          {isNeedsReview ? (
            <div className="border border-ochre/50 bg-ochre/5 p-6">
              <p className="font-mono text-xs uppercase tracking-widest text-ochre">
                Under Instructor Review
              </p>
              <h2 className="mt-2 font-serif text-2xl font-semibold text-ink">
                Awaiting teacher review
              </h2>
              <p className="mt-2 text-sm leading-relaxed text-ink-muted">
                Your submission has been held for teacher verification. Marks and criterion feedback
                will appear here as soon as the review is finalized.
              </p>
            </div>
          ) : null}

          {isGraded && evaluation ? (
            <div className="space-y-6">
              <div className="flex items-start justify-between gap-4 border-b border-rule pb-5">
                <MarginScore
                  score={evaluation.totalFinalScore ?? 0}
                  maxMarks={evaluation.maxMarks ?? questionQuery.data?.maxMarks ?? 0}
                  label="Final mark"
                />
                <span
                  className={`border px-2.5 py-1 font-mono text-[11px] uppercase tracking-wider ${
                    evaluation.status === 'REVIEWED'
                      ? 'border-ink bg-paper-dark text-ink'
                      : 'border-approved/40 bg-approved/10 text-approved'
                  }`}
                >
                  {evaluation.status === 'REVIEWED' ? 'Reviewed by teacher' : 'Auto-approved'}
                </span>
              </div>

              <div>
                <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                  Criterion Breakdown
                </h2>
                <div className="mt-3 divide-y divide-rule border-y border-rule">
                  {(evaluation.criteria ?? []).map((c) => (
                    <div
                      key={c.criterionId}
                      onMouseEnter={() => setActiveEvidence(c.evidence)}
                      onMouseLeave={() => setActiveEvidence(null)}
                      className="py-4 transition-colors hover:bg-paper-dark/30"
                    >
                      <div className="flex items-baseline justify-between gap-4">
                        <p className="text-sm font-medium text-ink">{c.description}</p>
                        <span className="shrink-0 font-mono text-sm font-semibold tabular-nums text-red-pen">
                          {formatScore(c.finalScore)} / {formatScore(c.maxMarks)}
                        </span>
                      </div>
                      <p className="mt-1.5 text-sm leading-relaxed text-ink-muted">
                        {c.justification}
                      </p>
                      {c.evidence ? (
                        <button
                          type="button"
                          onClick={() =>
                            setActiveEvidence((prev) =>
                              prev === c.evidence ? null : c.evidence,
                            )
                          }
                          className="mt-2 block text-left font-mono text-[11px] text-ink-muted underline decoration-ochre/60 underline-offset-4 hover:text-ink"
                        >
                          Evidence: &ldquo;{c.evidence}&rdquo;
                        </button>
                      ) : null}
                    </div>
                  ))}
                </div>
              </div>
            </div>
          ) : null}
        </aside>
      </div>
    </div>
  );
}

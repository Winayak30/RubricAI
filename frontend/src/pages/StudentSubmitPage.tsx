import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StudentQuestionResponse, SubmissionResponse, SubmissionStatus } from '../api/types';
import { Button, ButtonLink } from '../components/Button';
import { Chip } from '../components/Chip';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginMark';
import { RuledSkeleton } from '../components/RuledSkeleton';
import { RuledTextarea } from '../components/RuledTextarea';

function generateIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `sub-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function countWords(text: string): number {
  const trimmed = text.trim();
  if (!trimmed) return 0;
  return trimmed.split(/\s+/).length;
}

const STEPS: { key: SubmissionStatus; label: string; caption: string }[] = [
  { key: 'PENDING', label: 'Received', caption: 'Queued for grading' },
  { key: 'PROCESSING', label: 'Being evaluated', caption: 'Running rubric & verification signals' },
  { key: 'DONE', label: 'Evaluated', caption: 'Marking complete' },
];

export function StudentSubmitPage() {
  const { questionId } = useParams<{ questionId: string }>();
  const queryClient = useQueryClient();

  const [answerText, setAnswerText] = useState('');
  const [idempotencyKey, setIdempotencyKey] = useState(() => generateIdempotencyKey());
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<unknown>(null);

  const [submissionId, setSubmissionId] = useState<string | null>(null);
  const [polledSubmission, setPolledSubmission] = useState<SubmissionResponse | null>(null);
  const [pollError, setPollError] = useState<unknown>(null);
  const pollTimerRef = useRef<number | null>(null);

  const questionQuery = useQuery({
    queryKey: ['student', 'question', questionId],
    queryFn: () => api.questions.get<StudentQuestionResponse>(questionId!),
    enabled: Boolean(questionId),
  });

  const wordCount = useMemo(() => countWords(answerText), [answerText]);

  useEffect(() => {
    if (!submissionId) return;

    let cancelled = false;
    let delayMs = 900;

    async function poll() {
      if (cancelled) return;
      try {
        const sub = await api.submissions.get(submissionId!);
        if (cancelled) return;
        setPolledSubmission(sub);
        setPollError(null);

        if (sub.status === 'DONE' || sub.status === 'FAILED') {
          queryClient.invalidateQueries({ queryKey: ['student', 'submissions'] });
          return;
        }

        delayMs = Math.min(4000, Math.round(delayMs * 1.5));
        pollTimerRef.current = window.setTimeout(poll, delayMs);
      } catch (err) {
        if (cancelled) return;
        setPollError(err);
        delayMs = Math.min(5000, Math.round(delayMs * 1.5));
        pollTimerRef.current = window.setTimeout(poll, delayMs);
      }
    }

    poll();

    return () => {
      cancelled = true;
      if (pollTimerRef.current !== null) {
        window.clearTimeout(pollTimerRef.current);
        pollTimerRef.current = null;
      }
    };
  }, [submissionId, queryClient]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!questionId || !answerText.trim()) return;
    setSubmitError(null);
    setSubmitting(true);
    try {
      const created = await api.submissions.create(
        {
          questionId,
          answerText: answerText.trim(),
        },
        idempotencyKey,
      );
      setSubmissionId(created.id);
      setPolledSubmission({
        id: created.id,
        questionId,
        answerText: answerText.trim(),
        status: created.status,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        evaluation: null,
      });
    } catch (err) {
      setSubmitError(err);
    } finally {
      setSubmitting(false);
    }
  }

  function handleAnswerChange(value: string) {
    setAnswerText(value);
    if (!submissionId) {
      setIdempotencyKey(generateIdempotencyKey());
    }
  }

  const currentStatus: SubmissionStatus | null = polledSubmission?.status ?? null;
  const activeStepIndex =
    currentStatus === 'PENDING'
      ? 0
      : currentStatus === 'PROCESSING'
        ? 1
        : currentStatus === 'DONE'
          ? 2
          : -1;

  return (
    <div className="mx-auto max-w-4xl px-6 py-8">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-rule pb-4">
        <div className="flex items-center gap-2 font-mono text-xs uppercase tracking-widest text-ink-muted">
          <Link to="/student/exams" className="underline underline-offset-4 hover:text-ink">
            Exams
          </Link>
          <span>/</span>
          <span>Answer Paper</span>
        </div>
        <Link
          to="/student/submissions"
          className="text-xs font-semibold text-ink-muted underline underline-offset-4 hover:text-ink"
        >
          My Submissions
        </Link>
      </div>

      {questionQuery.error ? (
        <div className="mt-6">
          <ErrorBanner error={questionQuery.error} />
        </div>
      ) : null}

      {questionQuery.isLoading ? (
        <div className="mt-8">
          <RuledSkeleton lines={4} label="Loading question" />
        </div>
      ) : questionQuery.data ? (
        <div className="mt-6 space-y-6">
          {/* Question Prompt */}
          <div className="border-b border-rule pb-6">
            <div className="flex items-center justify-between gap-4">
              <span className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                Prompt
              </span>
              <Chip tone="neutral">Max {formatScore(questionQuery.data.maxMarks)} marks</Chip>
            </div>
            <h1 className="mt-3 max-w-[68ch] font-serif text-2xl font-semibold leading-snug text-ink">
              {questionQuery.data.text}
            </h1>
          </div>

          {submitError ? (
            <ErrorBanner error={submitError} onDismiss={() => setSubmitError(null)} />
          ) : null}

          {!submissionId ? (
            <form onSubmit={handleSubmit} className="space-y-4">
              <RuledTextarea
                id="student-answer-textarea"
                label="Your Answer"
                ruled
                required
                maxLength={20000}
                rows={11}
                value={answerText}
                onChange={(e) => handleAnswerChange(e.target.value)}
                placeholder="Write your response clearly using technical reasoning and concrete examples..."
                rightMeta={
                  <span className="font-mono text-xs tabular-nums text-ink-muted">
                    {wordCount} {wordCount === 1 ? 'word' : 'words'} · {answerText.length} / 20000
                  </span>
                }
              />

              <div className="flex flex-wrap items-center justify-between gap-4 pt-2">
                <p className="font-mono text-xs text-ink-muted">
                  Idempotency key: {idempotencyKey.slice(0, 8)}…
                </p>
                <Button
                  type="submit"
                  variant="primary"
                  disabled={submitting || !answerText.trim()}
                >
                  {submitting ? 'Submitting…' : 'Submit answer'}
                </Button>
              </div>
            </form>
          ) : (
            <div className="space-y-6 rounded-xs border border-rule bg-paper-sheet p-6">
              <div className="flex flex-wrap items-center justify-between gap-4">
                <div>
                  <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                    Submission Status
                  </p>
                  <p className="mt-1 font-mono text-xs text-ink-muted">ID: {submissionId}</p>
                </div>
                {currentStatus === 'DONE' ? (
                  <ButtonLink to={`/student/submissions/${submissionId}`} variant="primary" size="sm">
                    Open marked paper →
                  </ButtonLink>
                ) : null}
              </div>

              {pollError ? <ErrorBanner error={pollError} /> : null}

              {currentStatus === 'FAILED' ? (
                <div
                  role="alert"
                  className="rounded-xs border border-red-pen/50 bg-red-pen/5 px-4 py-3 text-sm text-red-pen"
                >
                  <p className="font-semibold">Evaluation failed</p>
                  <p className="mt-1 text-ink">
                    This submission could not be evaluated automatically after retries. Review your
                    answer and submit again or contact your instructor.
                  </p>
                </div>
              ) : (
                <ol className="grid gap-4 border-t border-rule pt-6 sm:grid-cols-3">
                  {STEPS.map((step, idx) => {
                    const reached = activeStepIndex >= idx;
                    const isCurrent = activeStepIndex === idx && currentStatus !== 'DONE';
                    return (
                      <li
                        key={step.key}
                        className={`border-t-2 pt-3 transition-colors duration-200 ease-out ${
                          reached
                            ? currentStatus === 'DONE' && idx === 2
                              ? 'border-approved'
                              : 'border-red-pen'
                            : 'border-rule'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span
                            className={`text-sm font-semibold ${
                              reached ? 'text-ink' : 'text-ink-muted'
                            }`}
                          >
                            {step.label}
                          </span>
                          <span className="font-mono text-[11px] uppercase tracking-wider text-ochre-ink">
                            {isCurrent ? 'In progress' : reached ? 'Done' : 'Waiting'}
                          </span>
                        </div>
                        <p className="mt-1 text-xs text-ink-muted">{step.caption}</p>
                      </li>
                    );
                  })}
                </ol>
              )}

              {currentStatus === 'DONE' && polledSubmission?.evaluation ? (
                <div className="border-t border-rule pt-4">
                  {polledSubmission.evaluation.status === 'NEEDS_REVIEW' ? (
                    <p className="font-serif text-base text-ochre-ink">
                      Your answer is awaiting teacher review; marks will appear once verified.
                    </p>
                  ) : (
                    <p className="font-serif text-base text-approved">
                      Evaluation complete — score{' '}
                      <span className="font-mono font-semibold tabular-nums text-red-pen">
                        {formatScore(polledSubmission.evaluation.totalFinalScore ?? 0)} /{' '}
                        {formatScore(polledSubmission.evaluation.maxMarks ?? 0)}
                      </span>
                      .
                    </p>
                  )}
                </div>
              ) : null}
            </div>
          )}
        </div>
      ) : null}
    </div>
  );
}

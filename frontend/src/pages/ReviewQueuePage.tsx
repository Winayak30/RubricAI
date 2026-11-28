import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { FlagReason, ReviewQueueItem } from '../api/types';
import { ButtonLink } from '../components/Button';
import { Chip } from '../components/Chip';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginMark';
import { RuledSkeleton } from '../components/RuledSkeleton';

const REASON_META: Record<FlagReason, { label: string; tone: 'flag' | 'warning' | 'neutral' }> = {
  INJECTION_SUSPECTED: { label: 'Injection suspected', tone: 'flag' },
  LARGE_GAP: { label: 'Large gap', tone: 'warning' },
  LOW_CONFIDENCE: { label: 'Low confidence', tone: 'neutral' },
};

export function ReviewQueuePage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const examId = searchParams.get('examId') || '';

  const examsQuery = useQuery({
    queryKey: ['teacher', 'exams'],
    queryFn: () => api.exams.listTeacher(0, 50),
  });

  const reviewsQuery = useQuery({
    queryKey: ['teacher', 'reviews', examId],
    queryFn: () => api.reviews.list({ examId: examId || undefined, page: 0, size: 50 }),
  });

  const items: ReviewQueueItem[] = reviewsQuery.data?.content ?? [];
  const exams = examsQuery.data?.content ?? [];

  function handleExamFilterChange(nextExamId: string) {
    if (nextExamId) {
      setSearchParams({ examId: nextExamId });
    } else {
      setSearchParams({});
    }
  }

  return (
    <div className="mx-auto max-w-6xl px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-6">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
            Examiner Desk · Lowest Confidence First
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">Review Queue</h1>
        </div>

        <div className="flex items-center gap-3">
          <label
            htmlFor="review-exam-filter"
            className="font-mono text-xs uppercase tracking-wider text-ink-muted"
          >
            Exam
          </label>
          <select
            id="review-exam-filter"
            value={examId}
            onChange={(e) => handleExamFilterChange(e.target.value)}
            className="rounded-xs border border-rule bg-paper-sheet px-3 py-2 text-sm text-ink transition-colors duration-150 ease-out focus:border-ink focus:outline-none"
          >
            <option value="">All exams</option>
            {exams.map((ex) => (
              <option key={ex.id} value={ex.id}>
                {ex.title}
              </option>
            ))}
          </select>
        </div>
      </div>

      {reviewsQuery.error ? (
        <div className="mt-6">
          <ErrorBanner error={reviewsQuery.error} />
        </div>
      ) : null}

      {reviewsQuery.isLoading ? (
        <div className="mt-8">
          <RuledSkeleton lines={5} label="Loading flagged evaluations" />
        </div>
      ) : items.length === 0 ? (
        <div className="mt-8 rounded-xs border border-rule bg-paper-sheet p-12 text-center">
          <Chip tone="approved">Queue clear</Chip>
          <p className="mt-4 font-serif text-xl text-ink">
            All flagged answers have been reviewed — return to your exams ledger when students submit again.
          </p>
          <div className="mt-6">
            <ButtonLink to="/teacher/exams" variant="secondary">
              Return to exams
            </ButtonLink>
          </div>
        </div>
      ) : (
        <div className="mt-6 divide-y divide-rule border-y border-rule">
          {items.map((item) => (
            <Link
              key={item.evaluationId}
              to={`/teacher/reviews/${item.evaluationId}`}
              className="block py-6 transition-colors duration-150 ease-out hover:bg-paper-dark/45"
            >
              <div className="flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
                <div className="min-w-0 flex-1 space-y-2">
                  <div className="flex flex-wrap items-center gap-2 font-mono text-xs text-ink-muted">
                    <span className="font-semibold text-ink">{item.studentEmail}</span>
                    <span>·</span>
                    <span>{item.examTitle}</span>
                    <span>·</span>
                    <span className="tabular-nums">
                      {new Date(item.createdAt).toLocaleString()}
                    </span>
                  </div>

                  <p className="font-serif text-lg font-semibold leading-snug text-ink">
                    {item.questionText}
                  </p>

                  <div className="flex flex-wrap items-center gap-2 pt-1">
                    {item.reasons.map((reason) => {
                      const meta = REASON_META[reason] ?? {
                        label: reason,
                        tone: 'neutral' as const,
                      };
                      return (
                        <Chip key={reason} tone={meta.tone}>
                          {meta.label}
                        </Chip>
                      );
                    })}
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-6 lg:shrink-0 lg:justify-end">
                  <div className="text-left lg:text-right">
                    <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                      Confidence
                    </p>
                    <p className="font-mono text-base font-semibold tabular-nums text-red-pen">
                      {Math.round(Number(item.confidence) * 100)}%
                    </p>
                  </div>
                  <div className="text-left lg:text-right">
                    <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                      Gap
                    </p>
                    <p className="font-mono text-base tabular-nums text-ink">
                      {Math.round(Number(item.gap) * 100)}%
                    </p>
                  </div>
                  <div className="text-left lg:text-right">
                    <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                      AI score
                    </p>
                    <p className="font-mono text-base font-semibold tabular-nums text-ink">
                      {formatScore(item.totalAiScore)} / {formatScore(item.maxMarks)}
                    </p>
                  </div>
                  <span className="rounded-xs border border-ink/70 px-3 py-1.5 font-sans text-xs font-semibold text-ink">
                    Mark paper →
                  </span>
                </div>
              </div>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}

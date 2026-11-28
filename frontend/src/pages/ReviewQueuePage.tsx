import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { FlagReason, ReviewQueueItem } from '../api/types';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginScore';
import { RuledSkeleton } from '../components/RuledSkeleton';

const REASON_META: Record<FlagReason, { label: string; className: string }> = {
  INJECTION_SUSPECTED: {
    label: 'Injection suspected',
    className: 'border-red-pen bg-red-pen/10 text-red-pen',
  },
  LARGE_GAP: {
    label: 'Large gap',
    className: 'border-ochre/70 bg-ochre/10 text-ochre',
  },
  LOW_CONFIDENCE: {
    label: 'Low confidence',
    className: 'border-ink/40 bg-paper-dark text-ink',
  },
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
    <div className="mx-auto max-w-6xl px-6 py-10">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-5">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
            Examiner Desk · Lowest Confidence First
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">Review Queue</h1>
        </div>

        <div className="flex items-center gap-3">
          <label htmlFor="review-exam-filter" className="font-mono text-xs uppercase tracking-wider text-ink-muted">
            Exam
          </label>
          <select
            id="review-exam-filter"
            value={examId}
            onChange={(e) => handleExamFilterChange(e.target.value)}
            className="border border-rule bg-paper px-3 py-2 text-sm text-ink focus:border-ink focus:outline-none"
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
        <div className="mt-10 border border-rule bg-paper-dark/30 p-12 text-center">
          <p className="font-mono text-xs uppercase tracking-widest text-approved">Queue clear</p>
          <h2 className="mt-2 font-serif text-2xl text-ink">
            No answers await review right now
          </h2>
          <p className="mt-2 text-sm text-ink-muted">
            Submissions with low confidence, large signal divergence, or suspected prompt injection
            appear here ordered by lowest confidence first.
          </p>
          <div className="mt-6">
            <Link
              to="/teacher/exams"
              className="border border-ink px-4 py-2 text-sm font-medium text-ink hover:bg-ink hover:text-paper"
            >
              Return to Exam Ledger
            </Link>
          </div>
        </div>
      ) : (
        <div className="mt-8 divide-y divide-rule border-y border-rule">
          {items.map((item) => (
            <Link
              key={item.evaluationId}
              to={`/teacher/reviews/${item.evaluationId}`}
              className="block py-5 transition-colors hover:bg-paper-dark/45"
            >
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div className="min-w-0 flex-1 space-y-2">
                  <div className="flex flex-wrap items-center gap-2 text-xs text-ink-muted">
                    <span className="font-mono font-medium text-ink">{item.studentEmail}</span>
                    <span>·</span>
                    <span>{item.examTitle}</span>
                    <span>·</span>
                    <span className="font-mono">
                      {new Date(item.createdAt).toLocaleString()}
                    </span>
                  </div>

                  <p className="font-serif text-lg font-medium text-ink">
                    {item.questionText}
                  </p>

                  <div className="flex flex-wrap items-center gap-2 pt-1">
                    {item.reasons.map((reason) => {
                      const meta = REASON_META[reason] ?? {
                        label: reason,
                        className: 'border-rule bg-paper-dark text-ink',
                      };
                      return (
                        <span
                          key={reason}
                          className={`border px-2 py-0.5 font-mono text-[11px] font-medium ${meta.className}`}
                        >
                          {meta.label}
                        </span>
                      );
                    })}
                  </div>
                </div>

                <div className="flex shrink-0 items-center gap-6 text-right">
                  <div>
                    <p className="font-mono text-[10px] uppercase tracking-widest text-ink-muted">
                      Confidence
                    </p>
                    <p className="font-mono text-base font-semibold tabular-nums text-red-pen">
                      {Math.round(Number(item.confidence) * 100)}%
                    </p>
                  </div>
                  <div>
                    <p className="font-mono text-[10px] uppercase tracking-widest text-ink-muted">
                      Signal gap
                    </p>
                    <p className="font-mono text-base tabular-nums text-ink">
                      {Math.round(Number(item.gap) * 100)}%
                    </p>
                  </div>
                  <div>
                    <p className="font-mono text-[10px] uppercase tracking-widest text-ink-muted">
                      AI score
                    </p>
                    <p className="font-mono text-base font-semibold tabular-nums text-ink">
                      {formatScore(item.totalAiScore)} / {formatScore(item.maxMarks)}
                    </p>
                  </div>
                  <span className="border border-ink px-3 py-1.5 text-xs font-medium text-ink">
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

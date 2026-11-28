import { Link } from 'react-router-dom';
import { useQueries, useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StudentQuestionResponse, SubmissionResponse } from '../api/types';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginScore';
import { RuledSkeleton } from '../components/RuledSkeleton';

function mapSubmissionLabel(sub: SubmissionResponse): { text: string; tone: string } {
  switch (sub.status) {
    case 'PENDING':
      return { text: 'Received', tone: 'text-ink-muted' };
    case 'PROCESSING':
      return { text: 'Being evaluated', tone: 'text-ochre' };
    case 'FAILED':
      return { text: 'Evaluation failed', tone: 'text-red-pen' };
    case 'DONE':
      if (!sub.evaluation || sub.evaluation.status === 'NEEDS_REVIEW') {
        return { text: 'Awaiting teacher review', tone: 'text-ochre' };
      }
      if (sub.evaluation.status === 'REVIEWED') {
        return { text: 'Evaluated · Reviewed', tone: 'text-approved' };
      }
      return { text: 'Evaluated · Auto-approved', tone: 'text-approved' };
  }
}

export function StudentSubmissionsPage() {
  const submissionsQuery = useQuery({
    queryKey: ['student', 'submissions'],
    queryFn: () => api.submissions.list(0, 50),
  });

  const submissions = submissionsQuery.data?.content ?? [];
  const uniqueQuestionIds = Array.from(new Set(submissions.map((s) => s.questionId)));

  const questionQueries = useQueries({
    queries: uniqueQuestionIds.map((qId) => ({
      queryKey: ['student', 'question', qId],
      queryFn: () => api.questions.get<StudentQuestionResponse>(qId),
    })),
  });

  const questionMap = new Map<string, StudentQuestionResponse>();
  questionQueries.forEach((q) => {
    if (q.data) {
      questionMap.set(q.data.id, q.data);
    }
  });

  return (
    <div className="mx-auto max-w-6xl px-6 py-10">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-5">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
            Student Workspace
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">My Submissions</h1>
        </div>
        <Link
          to="/student/exams"
          className="border border-ink bg-ink px-4 py-2 text-sm font-medium text-paper hover:border-red-pen hover:bg-red-pen"
        >
          Browse exams
        </Link>
      </div>

      {submissionsQuery.error ? (
        <div className="mt-6">
          <ErrorBanner error={submissionsQuery.error} />
        </div>
      ) : null}

      {submissionsQuery.isLoading ? (
        <div className="mt-8">
          <RuledSkeleton lines={5} label="Loading submissions" />
        </div>
      ) : submissions.length === 0 ? (
        <div className="mt-10 border border-rule bg-paper-dark/30 p-10 text-center">
          <h2 className="font-serif text-2xl text-ink">No submissions yet</h2>
          <p className="mt-2 text-sm text-ink-muted">
            Choose an exam to write and submit your first descriptive answer.
          </p>
        </div>
      ) : (
        <div className="mt-8 overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-ink/30 font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                <th className="py-3 pr-4 font-normal">Question &amp; Excerpt</th>
                <th className="px-4 py-3 font-normal">Status</th>
                <th className="px-4 py-3 text-right font-normal">Score</th>
                <th className="px-4 py-3 font-normal">Submitted</th>
                <th className="py-3 pl-4 text-right font-normal">Paper</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule border-b border-rule">
              {submissions.map((sub) => {
                const question = questionMap.get(sub.questionId);
                const statusInfo = mapSubmissionLabel(sub);
                const canShowScore =
                  sub.status === 'DONE' &&
                  sub.evaluation !== null &&
                  sub.evaluation.status !== 'NEEDS_REVIEW' &&
                  sub.evaluation.totalFinalScore !== null &&
                  sub.evaluation.maxMarks !== null;

                return (
                  <tr key={sub.id} className="transition-colors hover:bg-paper-dark/40">
                    <td className="max-w-md py-4 pr-4">
                      <p className="font-serif text-base font-medium text-ink">
                        {question?.text || 'Loading question…'}
                      </p>
                      <p className="mt-1 line-clamp-1 text-xs text-ink-muted">{sub.answerText}</p>
                    </td>
                    <td className="px-4 py-4">
                      <span className={`font-mono text-xs font-medium ${statusInfo.tone}`}>
                        {statusInfo.text}
                      </span>
                    </td>
                    <td className="px-4 py-4 text-right font-mono text-sm tabular-nums">
                      {canShowScore ? (
                        <span className="font-semibold text-red-pen">
                          {formatScore(sub.evaluation!.totalFinalScore!)} /{' '}
                          {formatScore(sub.evaluation!.maxMarks!)}
                        </span>
                      ) : (
                        <span className="text-ink-muted">—</span>
                      )}
                    </td>
                    <td className="px-4 py-4 font-mono text-xs text-ink-muted">
                      {new Date(sub.createdAt).toLocaleString()}
                    </td>
                    <td className="py-4 pl-4 text-right">
                      <Link
                        to={`/student/submissions/${sub.id}`}
                        className="border border-rule px-3 py-1 text-xs font-medium text-ink hover:border-ink"
                      >
                        Open
                      </Link>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

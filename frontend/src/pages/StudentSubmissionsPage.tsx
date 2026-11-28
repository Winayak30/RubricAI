import { useQueries, useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StudentQuestionResponse, SubmissionResponse } from '../api/types';
import { ButtonLink } from '../components/Button';
import { ErrorBanner } from '../components/ErrorBanner';
import { LedgerTable } from '../components/LedgerTable';
import { formatScore } from '../components/MarginMark';
import { RuledSkeleton } from '../components/RuledSkeleton';

function mapSubmissionLabel(sub: SubmissionResponse): { text: string; tone: string } {
  switch (sub.status) {
    case 'PENDING':
      return { text: 'Received', tone: 'text-ink-muted' };
    case 'PROCESSING':
      return { text: 'Being evaluated', tone: 'text-ochre-ink' };
    case 'FAILED':
      return { text: 'Evaluation failed', tone: 'text-red-pen' };
    case 'DONE':
      if (!sub.evaluation || sub.evaluation.status === 'NEEDS_REVIEW') {
        return { text: 'Awaiting teacher review', tone: 'text-ochre-ink' };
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
    <div className="mx-auto max-w-6xl px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-6">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
            Student Workspace
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">My Submissions</h1>
        </div>
        <ButtonLink to="/student/exams" variant="primary">
          Open exams
        </ButtonLink>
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
        <div className="mt-8 rounded-xs border border-rule bg-paper-sheet p-12 text-center">
          <p className="font-serif text-xl text-ink">
            Select an exam above to write and submit your first descriptive answer.
          </p>
        </div>
      ) : (
        <div className="mt-8">
          <LedgerTable
            columns={[
              { label: 'Question & Excerpt' },
              { label: 'Status' },
              { label: 'Score', align: 'right' },
              { label: 'Submitted' },
              { label: 'Paper', align: 'right' },
            ]}
          >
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
                <tr
                  key={sub.id}
                  className="transition-colors duration-150 ease-out hover:bg-paper-dark/40"
                >
                  <td className="max-w-md py-4 pr-4">
                    <p className="font-serif text-base font-semibold text-ink">
                      {question?.text || 'Loading question…'}
                    </p>
                    <p className="mt-1 line-clamp-1 text-xs text-ink-muted">{sub.answerText}</p>
                  </td>
                  <td className="px-4 py-4">
                    <span className={`font-mono text-xs font-semibold ${statusInfo.tone}`}>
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
                  <td className="px-4 py-4 font-mono text-xs tabular-nums text-ink-muted">
                    {new Date(sub.createdAt).toLocaleString()}
                  </td>
                  <td className="py-4 pl-4 text-right">
                    <ButtonLink to={`/student/submissions/${sub.id}`} variant="secondary" size="sm">
                      Open
                    </ButtonLink>
                  </td>
                </tr>
              );
            })}
          </LedgerTable>
        </div>
      )}
    </div>
  );
}

import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { TeacherExamResponse } from '../api/types';
import { Button, ButtonLink } from '../components/Button';
import { ErrorBanner } from '../components/ErrorBanner';
import { LedgerTable } from '../components/LedgerTable';
import { RuledInput } from '../components/RuledInput';
import { RuledSkeleton } from '../components/RuledSkeleton';

export function TeacherExamsPage() {
  const queryClient = useQueryClient();
  const [creating, setCreating] = useState(false);
  const [title, setTitle] = useState('');
  const [formError, setFormError] = useState<unknown>(null);

  const examsQuery = useQuery({
    queryKey: ['teacher', 'exams'],
    queryFn: () => api.exams.listTeacher(0, 50),
  });

  const exams: TeacherExamResponse[] = examsQuery.data?.content ?? [];

  const metaQueries = useQueries({
    queries: exams.map((exam) => ({
      queryKey: ['teacher', 'exam-meta', exam.id],
      queryFn: async () => {
        const [questionsPage, reviewsPage] = await Promise.all([
          api.questions.listTeacher(exam.id, 0, 1),
          api.reviews.list({ examId: exam.id, page: 0, size: 1 }),
        ]);
        return {
          examId: exam.id,
          questionCount: questionsPage.totalElements,
          awaitingReviewCount: reviewsPage.totalElements,
        };
      },
      enabled: exams.length > 0,
    })),
  });

  const metaByExam = new Map<string, { questionCount: number; awaitingReviewCount: number }>();
  metaQueries.forEach((q) => {
    if (q.data) {
      metaByExam.set(q.data.examId, {
        questionCount: q.data.questionCount,
        awaitingReviewCount: q.data.awaitingReviewCount,
      });
    }
  });

  const createMutation = useMutation({
    mutationFn: (newTitle: string) => api.exams.create({ title: newTitle }),
    onSuccess: () => {
      setTitle('');
      setCreating(false);
      setFormError(null);
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exams'] });
    },
    onError: (err) => setFormError(err),
  });

  const deleteMutation = useMutation({
    mutationFn: (examId: string) => api.exams.remove(examId),
    onSuccess: () => {
      setFormError(null);
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exams'] });
    },
    onError: (err) => setFormError(err),
  });

  function handleCreate(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = title.trim();
    if (!trimmed) return;
    createMutation.mutate(trimmed);
  }

  return (
    <div className="mx-auto max-w-6xl px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-6">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
            Teacher Workspace
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">Exam Ledger</h1>
        </div>
        <div className="flex flex-wrap items-center gap-4">
          <ButtonLink to="/teacher/reviews" variant="secondary">
            Review Queue
          </ButtonLink>
          <Button
            variant={creating ? 'secondary' : 'primary'}
            onClick={() => {
              setCreating((prev) => !prev);
              setFormError(null);
            }}
          >
            {creating ? 'Cancel' : 'New exam'}
          </Button>
        </div>
      </div>

      {creating ? (
        <form
          onSubmit={handleCreate}
          className="mt-6 flex flex-wrap items-end gap-4 rounded-xs border border-rule bg-paper-sheet p-6"
        >
          <div className="min-w-[260px] flex-1">
            <RuledInput
              id="new-exam-title"
              label="Exam title"
              type="text"
              required
              maxLength={200}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Computer Networks: Final Assessment"
            />
          </div>
          <Button type="submit" variant="primary" disabled={createMutation.isPending}>
            {createMutation.isPending ? 'Creating…' : 'Create exam'}
          </Button>
        </form>
      ) : null}

      {formError ? (
        <div className="mt-6">
          <ErrorBanner error={formError} onDismiss={() => setFormError(null)} />
        </div>
      ) : null}

      {examsQuery.error ? (
        <div className="mt-6">
          <ErrorBanner error={examsQuery.error} />
        </div>
      ) : null}

      {examsQuery.isLoading ? (
        <div className="mt-8">
          <RuledSkeleton lines={4} label="Loading exams" />
        </div>
      ) : exams.length === 0 ? (
        <div className="mt-8 rounded-xs border border-rule bg-paper-sheet p-12 text-center">
          <p className="font-serif text-xl text-ink">
            Select &ldquo;New exam&rdquo; above to draft your first exam paper and rubric criteria.
          </p>
        </div>
      ) : (
        <div className="mt-8">
          <LedgerTable
            columns={[
              { label: 'Title' },
              { label: 'Questions', align: 'right' },
              { label: 'Submissions', align: 'right' },
              { label: 'Awaiting review', align: 'right' },
              { label: 'Actions', align: 'right' },
            ]}
          >
            {exams.map((exam) => {
              const meta = metaByExam.get(exam.id);
              const awaiting = meta?.awaitingReviewCount ?? 0;
              return (
                <tr
                  key={exam.id}
                  className="transition-colors duration-150 ease-out hover:bg-paper-dark/40"
                >
                  <td className="py-4 pr-4">
                    <Link
                      to={`/teacher/exams/${exam.id}`}
                      className="font-serif text-lg font-semibold text-ink transition-colors duration-150 ease-out hover:text-red-pen"
                    >
                      {exam.title}
                    </Link>
                    <p className="mt-1 font-mono text-xs tabular-nums text-ink-muted">
                      Updated {new Date(exam.updatedAt).toLocaleDateString()}
                    </p>
                  </td>
                  <td className="px-4 py-4 text-right font-mono text-sm tabular-nums text-ink">
                    {meta ? meta.questionCount : '—'}
                  </td>
                  <td className="px-4 py-4 text-right font-mono text-sm tabular-nums text-ink">
                    {exam.submissionCount}
                  </td>
                  <td className="px-4 py-4 text-right font-mono text-sm tabular-nums">
                    {meta ? (
                      awaiting > 0 ? (
                        <Link
                          to={`/teacher/reviews?examId=${exam.id}`}
                          className="font-semibold text-red-pen underline decoration-red-pen/50 underline-offset-4"
                        >
                          {awaiting}
                        </Link>
                      ) : (
                        <span className="text-approved">0</span>
                      )
                    ) : (
                      <span className="text-ink-muted">—</span>
                    )}
                  </td>
                  <td className="py-4 pl-4 text-right">
                    <div className="inline-flex items-center gap-4">
                      <ButtonLink to={`/teacher/exams/${exam.id}`} variant="secondary" size="sm">
                        Edit rubric
                      </ButtonLink>
                      <button
                        type="button"
                        disabled={deleteMutation.isPending || exam.submissionCount > 0}
                        title={
                          exam.submissionCount > 0
                            ? 'Exams with submissions cannot be deleted'
                            : 'Delete exam'
                        }
                        onClick={() => {
                          if (window.confirm(`Delete "${exam.title}"?`)) {
                            deleteMutation.mutate(exam.id);
                          }
                        }}
                        className="text-xs text-ink-muted underline underline-offset-4 hover:text-red-pen disabled:cursor-not-allowed disabled:opacity-40"
                      >
                        Delete
                      </button>
                    </div>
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

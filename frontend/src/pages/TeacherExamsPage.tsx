import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { TeacherExamResponse } from '../api/types';
import { ErrorBanner } from '../components/ErrorBanner';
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
    <div className="mx-auto max-w-6xl px-6 py-10">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-5">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
            Teacher Workspace
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">Exam Ledger</h1>
        </div>
        <div className="flex items-center gap-3">
          <Link
            to="/teacher/reviews"
            className="border border-rule px-4 py-2 text-sm font-medium text-ink transition-colors hover:border-ink"
          >
            Open Review Queue
          </Link>
          <button
            type="button"
            onClick={() => {
              setCreating((prev) => !prev);
              setFormError(null);
            }}
            className="border border-ink bg-ink px-4 py-2 text-sm font-medium text-paper transition-colors hover:border-red-pen hover:bg-red-pen"
          >
            {creating ? 'Cancel' : 'New exam'}
          </button>
        </div>
      </div>

      {creating ? (
        <form
          onSubmit={handleCreate}
          className="mt-6 flex flex-wrap items-end gap-4 border border-rule bg-paper-dark/40 p-5"
        >
          <div className="min-w-[260px] flex-1">
            <label
              htmlFor="new-exam-title"
              className="block text-xs font-medium uppercase tracking-wider text-ink-muted"
            >
              Exam title
            </label>
            <input
              id="new-exam-title"
              type="text"
              required
              maxLength={200}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Computer Networks: Final Assessment"
              className="mt-1.5 w-full border border-rule bg-paper px-3 py-2 text-sm text-ink focus:border-ink focus:outline-none"
            />
          </div>
          <button
            type="submit"
            disabled={createMutation.isPending}
            className="border border-ink bg-ink px-5 py-2 text-sm font-medium text-paper hover:bg-red-pen hover:border-red-pen disabled:opacity-60"
          >
            {createMutation.isPending ? 'Creating…' : 'Create exam'}
          </button>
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
        <div className="mt-10 border border-rule bg-paper-dark/30 p-10 text-center">
          <h2 className="font-serif text-2xl text-ink">No exams on your desk yet</h2>
          <p className="mt-2 text-sm text-ink-muted">
            Create an exam, write questions with model answers, and add rubric criteria before
            students begin submitting.
          </p>
        </div>
      ) : (
        <div className="mt-8 overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-ink/30 font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                <th className="py-3 pr-4 font-normal">Title</th>
                <th className="px-4 py-3 text-right font-normal">Questions</th>
                <th className="px-4 py-3 text-right font-normal">Submissions</th>
                <th className="px-4 py-3 text-right font-normal">Awaiting review</th>
                <th className="py-3 pl-4 text-right font-normal">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule border-b border-rule">
              {exams.map((exam) => {
                const meta = metaByExam.get(exam.id);
                const awaiting = meta?.awaitingReviewCount ?? 0;
                return (
                  <tr key={exam.id} className="transition-colors hover:bg-paper-dark/40">
                    <td className="py-4 pr-4">
                      <Link
                        to={`/teacher/exams/${exam.id}`}
                        className="font-serif text-lg font-medium text-ink hover:text-red-pen"
                      >
                        {exam.title}
                      </Link>
                      <p className="mt-0.5 font-mono text-[11px] text-ink-muted">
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
                            className="font-semibold text-red-pen underline decoration-red-pen/40 underline-offset-4"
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
                      <div className="inline-flex items-center gap-3">
                        <Link
                          to={`/teacher/exams/${exam.id}`}
                          className="border border-rule px-3 py-1 text-xs font-medium text-ink hover:border-ink"
                        >
                          Edit rubric
                        </Link>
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
                          className="text-xs text-ink-muted underline hover:text-red-pen disabled:cursor-not-allowed disabled:opacity-40"
                        >
                          Delete
                        </button>
                      </div>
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

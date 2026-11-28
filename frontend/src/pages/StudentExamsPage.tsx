import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StudentExamResponse, StudentQuestionResponse } from '../api/types';
import { ButtonLink } from '../components/Button';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginMark';
import { RuledSkeleton } from '../components/RuledSkeleton';

export function StudentExamsPage() {
  const [selectedExamId, setSelectedExamId] = useState<string | null>(null);

  const examsQuery = useQuery({
    queryKey: ['student', 'exams'],
    queryFn: () => api.exams.listStudent(0, 50),
  });

  const exams: StudentExamResponse[] = examsQuery.data?.content ?? [];
  const activeExamId = selectedExamId ?? exams[0]?.id ?? null;

  const questionsQuery = useQuery({
    queryKey: ['student', 'exam-questions', activeExamId],
    queryFn: () => api.questions.listStudent(activeExamId!, 0, 50),
    enabled: Boolean(activeExamId),
  });

  const questions: StudentQuestionResponse[] = questionsQuery.data?.content ?? [];
  const activeExam = exams.find((e) => e.id === activeExamId) ?? null;

  return (
    <div className="mx-auto max-w-6xl px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-rule pb-6">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-ink-muted">
            Student Workspace
          </p>
          <h1 className="mt-1 font-serif text-3xl font-semibold text-ink">Available Exams</h1>
        </div>
        <ButtonLink to="/student/submissions" variant="secondary">
          My Submissions
        </ButtonLink>
      </div>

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
            Wait for your instructor to post an exam here before answering questions.
          </p>
        </div>
      ) : (
        <div className="mt-8 grid gap-8 lg:grid-cols-[260px_1fr]">
          <aside className="border-b border-rule pb-6 lg:border-b-0 lg:border-r lg:pb-0 lg:pr-6">
            <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
              Exams ({exams.length})
            </p>
            <ul className="mt-4 divide-y divide-rule border-y border-rule">
              {exams.map((exam) => {
                const selected = exam.id === activeExamId;
                return (
                  <li key={exam.id}>
                    <button
                      type="button"
                      onClick={() => setSelectedExamId(exam.id)}
                      className={`w-full px-3 py-4 text-left font-serif text-base transition-colors duration-150 ease-out ${
                        selected
                          ? 'bg-paper-dark/80 font-semibold text-ink'
                          : 'text-ink-muted hover:bg-paper-dark/40 hover:text-ink'
                      }`}
                    >
                      {exam.title}
                    </button>
                  </li>
                );
              })}
            </ul>
          </aside>

          <div>
            {activeExam ? (
              <div>
                <div className="border-b border-rule pb-4">
                  <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                    Questions in paper
                  </p>
                  <h2 className="mt-1 font-serif text-2xl font-semibold text-ink">
                    {activeExam.title}
                  </h2>
                </div>

                {questionsQuery.error ? (
                  <div className="mt-4">
                    <ErrorBanner error={questionsQuery.error} />
                  </div>
                ) : null}

                {questionsQuery.isLoading ? (
                  <div className="mt-6">
                    <RuledSkeleton lines={3} label="Loading questions" />
                  </div>
                ) : questions.length === 0 ? (
                  <p className="mt-6 font-serif text-base italic text-ink-muted">
                    Select another exam on the left once questions have been added.
                  </p>
                ) : (
                  <div className="mt-4 divide-y divide-rule border-b border-rule">
                    {questions.map((q, idx) => (
                      <div
                        key={q.id}
                        className="flex flex-wrap items-center justify-between gap-4 py-6"
                      >
                        <div className="max-w-2xl">
                          <div className="flex items-center gap-4">
                            <span className="font-mono text-xs tabular-nums text-ink-muted">
                              Question {idx + 1}
                            </span>
                            <span className="font-mono text-xs tabular-nums text-ink-muted">
                              {formatScore(q.maxMarks)} marks
                            </span>
                          </div>
                          <p className="mt-2 font-serif text-lg leading-snug text-ink">{q.text}</p>
                        </div>

                        <ButtonLink to={`/student/submit/${q.id}`} variant="primary" size="sm">
                          Write answer →
                        </ButtonLink>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            ) : null}
          </div>
        </div>
      )}
    </div>
  );
}

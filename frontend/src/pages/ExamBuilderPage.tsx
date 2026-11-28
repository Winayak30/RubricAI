import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type {
  CriterionResponse,
  TeacherExamResponse,
  TeacherQuestionResponse,
} from '../api/types';
import { Button } from '../components/Button';
import { Chip } from '../components/Chip';
import { ErrorBanner } from '../components/ErrorBanner';
import { formatScore } from '../components/MarginMark';
import { RuledInput } from '../components/RuledInput';
import { RuledSkeleton } from '../components/RuledSkeleton';
import { RuledTextarea } from '../components/RuledTextarea';

export function ExamBuilderPage() {
  const { examId } = useParams<{ examId: string }>();
  const queryClient = useQueryClient();

  const [selectedQuestionId, setSelectedQuestionId] = useState<string | null>(null);
  const [creatingQuestion, setCreatingQuestion] = useState(false);
  const [editingTitle, setEditingTitle] = useState(false);
  const [examTitleInput, setExamTitleInput] = useState('');
  const [pageError, setPageError] = useState<unknown>(null);

  const examQuery = useQuery({
    queryKey: ['teacher', 'exam', examId],
    queryFn: () => api.exams.get<TeacherExamResponse>(examId!),
    enabled: Boolean(examId),
  });

  const questionsQuery = useQuery({
    queryKey: ['teacher', 'exam-questions', examId],
    queryFn: () => api.questions.listTeacher(examId!, 0, 100),
    enabled: Boolean(examId),
  });

  const questions = questionsQuery.data?.content ?? [];

  useEffect(() => {
    if (examQuery.data) {
      setExamTitleInput(examQuery.data.title);
    }
  }, [examQuery.data]);

  useEffect(() => {
    if (!creatingQuestion && questions.length > 0) {
      const stillExists = questions.some((q) => q.id === selectedQuestionId);
      if (!selectedQuestionId || !stillExists) {
        setSelectedQuestionId(questions[0].id);
      }
    }
  }, [questions, selectedQuestionId, creatingQuestion]);

  const updateExamMutation = useMutation({
    mutationFn: (title: string) => api.exams.update(examId!, { title }),
    onSuccess: () => {
      setEditingTitle(false);
      setPageError(null);
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam', examId] });
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exams'] });
    },
    onError: (err) => setPageError(err),
  });

  const activeQuestion =
    !creatingQuestion && selectedQuestionId
      ? questions.find((q) => q.id === selectedQuestionId) ?? null
      : null;

  return (
    <div className="mx-auto max-w-6xl px-6 py-8">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-rule pb-6">
        <div>
          <div className="flex items-center gap-2 font-mono text-xs uppercase tracking-widest text-ink-muted">
            <Link to="/teacher/exams" className="underline underline-offset-4 hover:text-ink">
              Exams
            </Link>
            <span>/</span>
            <span>Question &amp; Rubric Builder</span>
          </div>

          {editingTitle && examQuery.data ? (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                if (examTitleInput.trim()) updateExamMutation.mutate(examTitleInput.trim());
              }}
              className="mt-2 flex flex-wrap items-center gap-2"
            >
              <input
                type="text"
                required
                aria-label="Exam title"
                value={examTitleInput}
                onChange={(e) => setExamTitleInput(e.target.value)}
                className="min-w-[260px] rounded-xs border border-ink bg-paper-sheet px-3 py-1 font-serif text-2xl text-ink focus:outline-none"
              />
              <Button type="submit" variant="secondary" size="sm" disabled={updateExamMutation.isPending}>
                Save title
              </Button>
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  setEditingTitle(false);
                  setExamTitleInput(examQuery.data.title);
                }}
              >
                Cancel
              </Button>
            </form>
          ) : (
            <div className="mt-2 flex flex-wrap items-baseline gap-4">
              <h1 className="font-serif text-3xl font-semibold text-ink">
                {examQuery.data?.title || 'Loading exam…'}
              </h1>
              {examQuery.data ? (
                <button
                  type="button"
                  onClick={() => setEditingTitle(true)}
                  className="text-xs text-ink-muted underline underline-offset-4 hover:text-ink"
                >
                  Rename
                </button>
              ) : null}
            </div>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-4">
          {examQuery.data ? (
            <Chip tone="neutral">
              {examQuery.data.submissionCount} submission
              {examQuery.data.submissionCount === 1 ? '' : 's'}
            </Chip>
          ) : null}
          <Button
            variant="secondary"
            onClick={() => {
              setCreatingQuestion(true);
              setSelectedQuestionId(null);
              setPageError(null);
            }}
          >
            Add question
          </Button>
        </div>
      </div>

      {pageError || examQuery.error || questionsQuery.error ? (
        <div className="mt-6">
          <ErrorBanner
            error={pageError || examQuery.error || questionsQuery.error}
            onDismiss={() => setPageError(null)}
          />
        </div>
      ) : null}

      {questionsQuery.isLoading ? (
        <div className="mt-8">
          <RuledSkeleton lines={5} label="Loading questions" />
        </div>
      ) : (
        <div className="mt-8 grid gap-8 lg:grid-cols-[280px_1fr]">
          {/* Sidebar list of questions */}
          <aside className="space-y-4 border-b border-rule pb-6 lg:border-b-0 lg:border-r lg:pb-0 lg:pr-6">
            <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
              Questions ({questions.length})
            </p>
            {questions.length === 0 ? (
              <p className="py-4 font-serif text-base italic text-ink-muted">
                Write your first prompt on the right to start the paper.
              </p>
            ) : (
              <ul className="divide-y divide-rule border-y border-rule">
                {questions.map((q, idx) => {
                  const active = !creatingQuestion && q.id === selectedQuestionId;
                  return (
                    <li key={q.id}>
                      <button
                        type="button"
                        onClick={() => {
                          setCreatingQuestion(false);
                          setSelectedQuestionId(q.id);
                          setPageError(null);
                        }}
                        className={`w-full px-3 py-4 text-left transition-colors duration-150 ease-out ${
                          active ? 'bg-paper-dark/80 font-semibold' : 'hover:bg-paper-dark/40'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-mono text-xs tabular-nums text-ink-muted">
                            Q{idx + 1}
                          </span>
                          <span
                            className={`font-mono text-xs tabular-nums ${
                              q.rubricComplete ? 'text-approved' : 'text-red-pen'
                            }`}
                          >
                            {formatScore(q.rubricMarksTotal)} / {formatScore(q.maxMarks)}
                          </span>
                        </div>
                        <p className="mt-1 line-clamp-2 text-sm text-ink">{q.text}</p>
                        {!q.rubricComplete ? (
                          <p className="mt-2 font-mono text-[10px] uppercase tracking-wider text-red-pen">
                            Rubric incomplete
                          </p>
                        ) : null}
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </aside>

          {/* Main Editor */}
          <div>
            {creatingQuestion || questions.length === 0 ? (
              <QuestionForm
                examId={examId!}
                mode="create"
                onCreated={(created) => {
                  setCreatingQuestion(false);
                  setSelectedQuestionId(created.id);
                }}
                onCancel={
                  questions.length > 0
                    ? () => {
                        setCreatingQuestion(false);
                        setSelectedQuestionId(questions[0].id);
                      }
                    : undefined
                }
              />
            ) : activeQuestion ? (
              <div className="space-y-8">
                <QuestionForm
                  key={activeQuestion.id}
                  examId={examId!}
                  mode="edit"
                  question={activeQuestion}
                  hasExamSubmissions={(examQuery.data?.submissionCount ?? 0) > 0}
                  onDeleted={() => {
                    setSelectedQuestionId(null);
                  }}
                />
                <RubricCriteriaEditor question={activeQuestion} />
              </div>
            ) : null}
          </div>
        </div>
      )}
    </div>
  );
}

interface QuestionFormProps {
  examId: string;
  mode: 'create' | 'edit';
  question?: TeacherQuestionResponse;
  hasExamSubmissions?: boolean;
  onCreated?: (created: TeacherQuestionResponse) => void;
  onDeleted?: () => void;
  onCancel?: () => void;
}

function QuestionForm({
  examId,
  mode,
  question,
  hasExamSubmissions = false,
  onCreated,
  onDeleted,
  onCancel,
}: QuestionFormProps) {
  const queryClient = useQueryClient();
  const [text, setText] = useState(question?.text ?? '');
  const [modelAnswer, setModelAnswer] = useState(question?.modelAnswer ?? '');
  const [keywordsText, setKeywordsText] = useState((question?.keywords ?? []).join(', '));
  const [maxMarks, setMaxMarks] = useState(question ? String(question.maxMarks) : '10');
  const [error, setError] = useState<unknown>(null);
  const [savedNotice, setSavedNotice] = useState(false);

  useEffect(() => {
    setText(question?.text ?? '');
    setModelAnswer(question?.modelAnswer ?? '');
    setKeywordsText((question?.keywords ?? []).join(', '));
    setMaxMarks(question ? String(question.maxMarks) : '10');
    setError(null);
    setSavedNotice(false);
  }, [question]);

  const saveMutation = useMutation({
    mutationFn: async () => {
      const keywords = keywordsText
        .split(',')
        .map((k) => k.trim())
        .filter(Boolean);
      const numericMarks = Number.parseFloat(maxMarks);
      const payload = {
        text: text.trim(),
        modelAnswer: modelAnswer.trim(),
        keywords,
        maxMarks: Number.isFinite(numericMarks) ? numericMarks : 0,
      };
      if (mode === 'create') {
        return api.questions.create(examId, payload);
      }
      return api.questions.update(question!.id, payload);
    },
    onSuccess: (saved) => {
      setError(null);
      setSavedNotice(true);
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-questions', examId] });
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-meta', examId] });
      if (mode === 'create' && onCreated) {
        onCreated(saved);
      }
    },
    onError: (err) => {
      setSavedNotice(false);
      setError(err);
    },
  });

  const deleteMutation = useMutation({
    mutationFn: () => api.questions.remove(question!.id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-questions', examId] });
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-meta', examId] });
      onDeleted?.();
    },
    onError: (err) => setError(err),
  });

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        saveMutation.mutate();
      }}
      className="space-y-6 rounded-xs border border-rule bg-paper-sheet p-6"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-rule pb-3">
        <h2 className="font-serif text-xl font-semibold text-ink">
          {mode === 'create' ? 'New Question' : 'Question & Model Answer'}
        </h2>
        {hasExamSubmissions && mode === 'edit' ? (
          <Chip tone="warning">Locked once submitted</Chip>
        ) : null}
      </div>

      {error ? <ErrorBanner error={error} onDismiss={() => setError(null)} /> : null}
      {savedNotice ? (
        <p
          role="status"
          className="rounded-xs border border-approved/40 bg-approved/10 px-4 py-2 text-xs font-semibold text-approved"
        >
          Question saved.
        </p>
      ) : null}

      <div className="grid gap-6 sm:grid-cols-[1fr_144px]">
        <RuledTextarea
          id="question-text"
          label="Question prompt"
          required
          rows={3}
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="Explain virtual memory paging and how the TLB reduces effective memory access time."
        />

        <RuledInput
          id="question-max-marks"
          label="Max marks"
          type="number"
          required
          step="0.5"
          min="0.5"
          value={maxMarks}
          onChange={(e) => setMaxMarks(e.target.value)}
          className="font-mono tabular-nums"
        />
      </div>

      {/* Teacher-only block */}
      <div className="space-y-4 rounded-xs border border-rule bg-paper p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="font-mono text-[11px] uppercase tracking-widest text-ink">
            Reference Grading Material
          </span>
          <Chip tone="neutral">Hidden from students</Chip>
        </div>

        <RuledTextarea
          id="question-model-answer"
          label="Model answer (semantic similarity reference)"
          required
          rows={4}
          value={modelAnswer}
          onChange={(e) => setModelAnswer(e.target.value)}
          placeholder="Ideal reference answer..."
        />

        <RuledInput
          id="question-keywords"
          label="Expected keywords (comma-separated, optional)"
          type="text"
          value={keywordsText}
          onChange={(e) => setKeywordsText(e.target.value)}
          placeholder="page table, TLB, page fault, hit ratio"
          className="font-mono text-xs"
        />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-4 pt-2">
        <div className="flex items-center gap-3">
          <Button type="submit" variant="primary" disabled={saveMutation.isPending}>
            {saveMutation.isPending
              ? 'Saving…'
              : mode === 'create'
                ? 'Create question'
                : 'Save question'}
          </Button>
          {onCancel ? (
            <Button variant="secondary" onClick={onCancel}>
              Cancel
            </Button>
          ) : null}
        </div>

        {mode === 'edit' && question ? (
          <button
            type="button"
            disabled={deleteMutation.isPending}
            onClick={() => {
              if (window.confirm('Delete this question and its rubric criteria?')) {
                deleteMutation.mutate();
              }
            }}
            className="text-xs text-ink-muted underline underline-offset-4 hover:text-red-pen"
          >
            Delete question
          </button>
        ) : null}
      </div>
    </form>
  );
}

function RubricCriteriaEditor({ question }: { question: TeacherQuestionResponse }) {
  const queryClient = useQueryClient();
  const [newDescription, setNewDescription] = useState('');
  const [newMarks, setNewMarks] = useState('2');
  const [error, setError] = useState<unknown>(null);

  const criteriaQuery = useQuery({
    queryKey: ['teacher', 'criteria', question.id],
    queryFn: () => api.criteria.list(question.id),
  });

  const criteria = criteriaQuery.data?.content ?? [];
  const runningTotal = criteria.reduce((sum, item) => sum + Number(item.maxMarks), 0);
  const delta = Math.round((runningTotal - Number(question.maxMarks)) * 10) / 10;
  const mismatch = Math.abs(delta) > 0.001;

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['teacher', 'criteria', question.id] });
    queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-questions', question.examId] });
  };

  const addMutation = useMutation({
    mutationFn: () =>
      api.criteria.create(question.id, {
        description: newDescription.trim(),
        maxMarks: Number.parseFloat(newMarks),
      }),
    onSuccess: () => {
      setNewDescription('');
      setNewMarks('2');
      setError(null);
      invalidate();
    },
    onError: (err) => setError(err),
  });

  const updateMutation = useMutation({
    mutationFn: (vars: { id: string; description: string; maxMarks: number }) =>
      api.criteria.update(question.id, vars.id, {
        description: vars.description,
        maxMarks: vars.maxMarks,
      }),
    onSuccess: () => {
      setError(null);
      invalidate();
    },
    onError: (err) => setError(err),
  });

  const deleteMutation = useMutation({
    mutationFn: (criterionId: string) => api.criteria.remove(question.id, criterionId),
    onSuccess: () => {
      setError(null);
      invalidate();
    },
    onError: (err) => setError(err),
  });

  return (
    <section className="rounded-xs border border-rule bg-paper-sheet p-6">
      <div className="flex flex-wrap items-baseline justify-between gap-4 border-b border-rule pb-3">
        <div>
          <h3 className="font-serif text-xl font-semibold text-ink">Rubric Criteria</h3>
          <p className="mt-1 text-xs text-ink-muted">
            Criteria totals must equal the question&apos;s max marks before students can submit.
          </p>
        </div>

        <div
          className={`font-mono text-sm font-semibold tabular-nums ${
            mismatch ? 'text-red-pen' : 'text-approved'
          }`}
        >
          Total: {formatScore(runningTotal)} / {formatScore(question.maxMarks)}
        </div>
      </div>

      {mismatch ? (
        <div
          role="status"
          className="mt-4 rounded-xs border border-red-pen/40 bg-red-pen/5 px-4 py-2 text-xs font-semibold text-red-pen"
        >
          {delta < 0
            ? `${formatScore(Math.abs(delta))} marks remaining to reach ${formatScore(question.maxMarks)}.`
            : `Criteria exceed max marks by ${formatScore(delta)}. Adjust criterion marks or question max marks.`}
        </div>
      ) : null}

      {error || criteriaQuery.error ? (
        <div className="mt-4">
          <ErrorBanner error={error || criteriaQuery.error} onDismiss={() => setError(null)} />
        </div>
      ) : null}

      {criteriaQuery.isLoading ? (
        <div className="mt-4">
          <RuledSkeleton lines={3} />
        </div>
      ) : (
        <div className="mt-4 divide-y divide-rule border-y border-rule">
          {criteria.length === 0 ? (
            <p className="py-4 font-serif text-base italic text-ink-muted">
              Add your first criterion below to complete the rubric.
            </p>
          ) : (
            criteria.map((c, idx) => (
              <CriterionRow
                key={c.id}
                index={idx}
                criterion={c}
                busy={updateMutation.isPending || deleteMutation.isPending}
                onSave={(desc, marks) =>
                  updateMutation.mutate({ id: c.id, description: desc, maxMarks: marks })
                }
                onDelete={() => deleteMutation.mutate(c.id)}
              />
            ))
          )}
        </div>
      )}

      {/* Add new criterion row */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          if (newDescription.trim()) addMutation.mutate();
        }}
        className="mt-6 flex flex-wrap items-end gap-4"
      >
        <div className="min-w-[240px] flex-1">
          <RuledInput
            id="new-criterion-desc"
            label="New criterion"
            type="text"
            required
            value={newDescription}
            onChange={(e) => setNewDescription(e.target.value)}
            placeholder="e.g. Explains TLB hit/miss effect on memory access latency"
          />
        </div>
        <div className="w-28">
          <RuledInput
            id="new-criterion-marks"
            label="Marks"
            type="number"
            required
            step="0.5"
            min="0.5"
            value={newMarks}
            onChange={(e) => setNewMarks(e.target.value)}
            className="font-mono tabular-nums"
          />
        </div>
        <Button type="submit" variant="secondary" disabled={addMutation.isPending}>
          {addMutation.isPending ? 'Adding…' : 'Add criterion'}
        </Button>
      </form>
    </section>
  );
}

function CriterionRow({
  index,
  criterion,
  busy,
  onSave,
  onDelete,
}: {
  index: number;
  criterion: CriterionResponse;
  busy: boolean;
  onSave: (description: string, maxMarks: number) => void;
  onDelete: () => void;
}) {
  const [description, setDescription] = useState(criterion.description);
  const [maxMarks, setMaxMarks] = useState(String(criterion.maxMarks));

  useEffect(() => {
    setDescription(criterion.description);
    setMaxMarks(String(criterion.maxMarks));
  }, [criterion.description, criterion.maxMarks]);

  const dirty =
    description.trim() !== criterion.description ||
    Math.abs(Number.parseFloat(maxMarks) - Number(criterion.maxMarks)) > 0.001;

  return (
    <div className="flex flex-wrap items-center gap-4 py-3">
      <span className="w-6 font-mono text-xs tabular-nums text-ink-muted">{index + 1}.</span>
      <input
        type="text"
        aria-label={`Criterion ${index + 1} description`}
        value={description}
        onChange={(e) => setDescription(e.target.value)}
        className="min-w-[200px] flex-1 rounded-xs border border-transparent bg-transparent px-2 py-1 text-sm text-ink transition-colors duration-150 ease-out focus:border-rule focus:bg-paper focus:outline-none"
      />
      <div className="flex items-center gap-2">
        <input
          type="number"
          step="0.5"
          min="0.5"
          aria-label={`Criterion ${index + 1} marks`}
          value={maxMarks}
          onChange={(e) => setMaxMarks(e.target.value)}
          className="w-20 rounded-xs border border-rule bg-paper px-2 py-1 text-right font-mono text-sm tabular-nums text-ink focus:border-ink focus:outline-none"
        />
        <span className="font-mono text-xs text-ink-muted">pts</span>
      </div>
      {dirty ? (
        <Button
          variant="secondary"
          size="sm"
          disabled={busy || !description.trim()}
          onClick={() => onSave(description.trim(), Number.parseFloat(maxMarks))}
        >
          Save
        </Button>
      ) : null}
      <button
        type="button"
        disabled={busy}
        onClick={onDelete}
        className="text-xs text-ink-muted underline underline-offset-4 hover:text-red-pen disabled:opacity-40"
      >
        Remove
      </button>
    </div>
  );
}

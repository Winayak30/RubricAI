import React, { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '../api/client';
import type {
  CriterionOverrideItem,
  EvaluationDetailResponse,
  FlagReason,
} from '../api/types';
import { Button } from '../components/Button';
import { Chip } from '../components/Chip';
import { ErrorBanner } from '../components/ErrorBanner';
import { HighlightedText } from '../components/HighlightedText';
import { formatScore, MarginMark } from '../components/MarginMark';
import { RuledInput } from '../components/RuledInput';
import { RuledSkeleton } from '../components/RuledSkeleton';
import { SignalScale } from '../components/SignalScale';

interface CriterionDraft {
  finalScore: string;
  reason: string;
}

const REASON_LABELS: Record<FlagReason, string> = {
  INJECTION_SUSPECTED: 'Injection suspected',
  LARGE_GAP: 'Large gap',
  LOW_CONFIDENCE: 'Low confidence',
};

function roundHalf(value: number): number {
  return Math.round(value * 2) / 2;
}

export function ReviewDetailPage() {
  const { id } = useParams<{ id: string }>();
  const queryClient = useQueryClient();

  const [drafts, setDrafts] = useState<Record<string, CriterionDraft>>({});
  const [comment, setComment] = useState('');
  const [activeEvidence, setActiveEvidence] = useState<string | null>(null);
  const [showModelAnswer, setShowModelAnswer] = useState(false);
  const [actionError, setActionError] = useState<unknown>(null);
  const [conflictNotice, setConflictNotice] = useState(false);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);
  const [validationError, setValidationError] = useState<string | null>(null);

  const detailQuery = useQuery<EvaluationDetailResponse>({
    queryKey: ['teacher', 'evaluation', id],
    queryFn: () => api.reviews.getEvaluation(id!),
    enabled: Boolean(id),
  });

  const detail = detailQuery.data;

  useEffect(() => {
    if (!detail) return;
    const nextDrafts: Record<string, CriterionDraft> = {};
    for (const c of detail.criteria) {
      nextDrafts[c.criterionId] = {
        finalScore: formatScore(c.finalScore),
        reason: '',
      };
    }
    setDrafts(nextDrafts);
    setComment(detail.reviewComment ?? '');
    setConflictNotice(false);
    setActionError(null);
    setValidationError(null);
  }, [detail]);

  const overrideMutation = useMutation({
    mutationFn: (payload: { comment?: string; criteria?: CriterionOverrideItem[] }) =>
      api.reviews.override(detail!.id, {
        version: detail!.version,
        comment: payload.comment,
        criteria: payload.criteria,
      }),
    onSuccess: (updated, variables) => {
      setConflictNotice(false);
      setActionError(null);
      setValidationError(null);
      setSavedNotice(
        variables.criteria && variables.criteria.length > 0
          ? 'Score overrides saved to audit ledger.'
          : 'Marks confirmed as-is.',
      );
      queryClient.setQueryData(['teacher', 'evaluation', id], updated);
      queryClient.invalidateQueries({ queryKey: ['teacher', 'reviews'] });
      queryClient.invalidateQueries({ queryKey: ['teacher', 'exam-meta'] });
    },
    onError: (err) => {
      setSavedNotice(null);
      if (err instanceof ApiError && err.status === 409) {
        setConflictNotice(true);
        setActionError(null);
      } else {
        setActionError(err);
      }
    },
  });

  const changedCriteria = useMemo(() => {
    if (!detail) return [];
    return detail.criteria.filter((c) => {
      const draft = drafts[c.criterionId];
      if (!draft) return false;
      const numeric = Number.parseFloat(draft.finalScore);
      if (!Number.isFinite(numeric)) return false;
      return Math.abs(numeric - Number(c.finalScore)) > 0.001;
    });
  }, [detail, drafts]);

  const liveTotal = useMemo(() => {
    if (!detail) return 0;
    return detail.criteria.reduce((sum, c) => {
      const draft = drafts[c.criterionId];
      const numeric = draft ? Number.parseFloat(draft.finalScore) : Number(c.finalScore);
      return sum + (Number.isFinite(numeric) ? numeric : Number(c.finalScore));
    }, 0);
  }, [detail, drafts]);

  function handleSaveOverrides(e: React.FormEvent) {
    e.preventDefault();
    if (!detail) return;
    setValidationError(null);
    setSavedNotice(null);

    if (changedCriteria.length === 0) {
      setValidationError('No criterion scores changed. Use "Confirm marks" to approve without edits.');
      return;
    }

    const items: CriterionOverrideItem[] = [];
    for (const c of changedCriteria) {
      const draft = drafts[c.criterionId];
      const numeric = Number.parseFloat(draft.finalScore);
      if (!Number.isFinite(numeric) || numeric < 0 || numeric > Number(c.maxMarks)) {
        setValidationError(
          `Score for "${c.description}" must be between 0 and ${formatScore(c.maxMarks)}.`,
        );
        return;
      }
      if (Math.abs(roundHalf(numeric) - numeric) > 0.001) {
        setValidationError(`Score for "${c.description}" must be in 0.5-mark steps.`);
        return;
      }
      if (!draft.reason.trim()) {
        setValidationError(
          `Please enter an override reason for "${c.description}".`,
        );
        return;
      }
      items.push({
        criterionId: c.criterionId,
        finalScore: numeric,
        reason: draft.reason.trim(),
      });
    }

    overrideMutation.mutate({
      comment: comment.trim() || undefined,
      criteria: items,
    });
  }

  function handleConfirmAsIs() {
    if (!detail) return;
    setValidationError(null);
    setSavedNotice(null);
    overrideMutation.mutate({
      comment: comment.trim() || undefined,
    });
  }

  if (detailQuery.isLoading) {
    return (
      <div className="mx-auto max-w-6xl px-6 py-10">
        <RuledSkeleton lines={6} label="Opening examination paper" />
      </div>
    );
  }

  if (detailQuery.error || !detail) {
    return (
      <div className="mx-auto max-w-4xl px-6 py-10">
        <ErrorBanner error={detailQuery.error || new Error('Evaluation not found.')} />
        <div className="mt-4">
          <Link to="/teacher/reviews" className="text-sm underline underline-offset-4">
            ← Back to Review Queue
          </Link>
        </div>
      </div>
    );
  }

  const evidenceSpans = detail.criteria.map((c) => ({
    quote: c.evidence,
    criterionLabel: c.description,
  }));

  const confPct = Math.round(Number(detail.signals.confidence) * 100);
  const statusTone =
    detail.status === 'NEEDS_REVIEW'
      ? 'flag'
      : detail.status === 'REVIEWED'
        ? 'ink'
        : 'approved';

  return (
    <div className="mx-auto max-w-6xl px-6 py-8">
      {/* Breadcrumb */}
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-rule pb-4">
        <div className="flex flex-wrap items-center gap-2 font-mono text-xs uppercase tracking-widest text-ink-muted">
          <Link to="/teacher/reviews" className="underline underline-offset-4 hover:text-ink">
            Review Queue
          </Link>
          <span>/</span>
          <span>{detail.examTitle}</span>
        </div>

        <div className="flex flex-wrap items-center gap-4 font-mono text-xs text-ink-muted">
          <span>Student: {detail.studentEmail}</span>
          <span className="tabular-nums">Rev v{detail.version}</span>
        </div>
      </div>

      {/* LEVEL 1: VERDICT (Status + Confidence + Proposed vs Final + Quick Confirm) */}
      <section
        aria-label="Evaluation verdict"
        className="mt-6 rounded-xs border border-rule bg-paper-sheet p-6"
      >
        <div className="flex flex-wrap items-center justify-between gap-6">
          <div className="space-y-2">
            <div className="flex flex-wrap items-center gap-2">
              <Chip tone={statusTone}>{detail.status.replace('_', ' ')}</Chip>
              <span className="font-mono text-xs font-semibold tabular-nums text-ink">
                Confidence {confPct}%
              </span>
              {detail.reasons.map((r) => (
                <Chip key={r} tone={r === 'INJECTION_SUSPECTED' ? 'flag' : 'warning'}>
                  {REASON_LABELS[r] || r}
                </Chip>
              ))}
            </div>
            <h1 className="max-w-3xl font-serif text-2xl font-semibold leading-snug text-ink">
              {detail.questionText}
            </h1>
          </div>

          <div className="flex flex-wrap items-center gap-6">
            <div className="text-right">
              <span className="block font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                AI proposed
              </span>
              <span className="font-mono text-xl font-semibold tabular-nums text-ink">
                {formatScore(detail.totalAiScore)} / {formatScore(detail.maxMarks)}
              </span>
            </div>

            <MarginMark
              score={liveTotal}
              maxMarks={detail.maxMarks}
              animate={false}
              label={changedCriteria.length > 0 ? 'Pending mark' : 'Final mark'}
            />

            <Button
              variant="secondary"
              disabled={overrideMutation.isPending}
              onClick={handleConfirmAsIs}
            >
              {overrideMutation.isPending ? 'Saving…' : 'Confirm marks'}
            </Button>
          </div>
        </div>
      </section>

      {/* Conflict 409 banner */}
      {conflictNotice ? (
        <div
          role="alert"
          className="mt-6 flex flex-wrap items-center justify-between gap-4 rounded-xs border border-red-pen bg-red-pen/10 px-6 py-4"
        >
          <div>
            <p className="font-semibold text-red-pen">Someone else changed this. Reload.</p>
            <p className="mt-1 text-xs text-ink">
              Another update incremented the evaluation version before your edit was saved.
            </p>
          </div>
          <Button variant="primary" size="sm" onClick={() => detailQuery.refetch()}>
            Reload paper
          </Button>
        </div>
      ) : null}

      {/* Injection banner (explicit text + chip, not color alone) */}
      {detail.injectionFlag ? (
        <div
          role="alert"
          className="mt-6 rounded-xs border border-red-pen/60 border-l-4 border-l-red-pen bg-red-pen/5 px-6 py-4"
        >
          <div className="flex flex-wrap items-center gap-2">
            <Chip tone="flag">Prompt-Injection Alert</Chip>
            <span className="font-mono text-xs font-semibold text-red-pen">
              Untrusted instruction phrasing detected
            </span>
          </div>
          <p className="mt-2 text-sm text-ink">
            The student&apos;s answer contains wording resembling grading instructions or role
            overrides. It was isolated as untrusted text during grading and held for manual review.
          </p>
        </div>
      ) : null}

      {actionError ? (
        <div className="mt-6">
          <ErrorBanner error={actionError} onDismiss={() => setActionError(null)} />
        </div>
      ) : null}

      {savedNotice ? (
        <div
          role="status"
          className="mt-6 rounded-xs border border-approved/50 bg-approved/10 px-4 py-3 text-sm font-semibold text-approved"
        >
          {savedNotice}
        </div>
      ) : null}

      {/* LEVEL 2: ANSWER PAPER + CRITERION SCORING */}
      <div className="mt-8 grid gap-8 lg:grid-cols-[1.05fr_0.95fr]">
        {/* Left: Answer prose (18px / 1.7 / max 68ch) + Teacher model answer */}
        <div className="space-y-6">
          <section>
            <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
              <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                Student Answer
              </h2>
              <span className="font-mono text-[11px] text-ochre-ink">
                Ochre marks = cited evidence
              </span>
            </div>
            <div className="rounded-xs border border-rule bg-paper-sheet p-6">
              <HighlightedText
                text={detail.answerText}
                spans={evidenceSpans}
                activeQuote={activeEvidence}
              />
            </div>
          </section>

          <section className="rounded-xs border border-rule bg-paper-sheet p-6">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div>
                <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                  Teacher Reference · Hidden from students
                </p>
                <h3 className="mt-1 font-serif text-lg font-semibold text-ink">Model Answer</h3>
              </div>
              <Button
                variant="secondary"
                size="sm"
                onClick={() => setShowModelAnswer((prev) => !prev)}
              >
                {showModelAnswer ? 'Hide answer' : 'Show model answer'}
              </Button>
            </div>
            {showModelAnswer ? (
              <p className="answer-prose mt-4 whitespace-pre-wrap border-t border-rule pt-4 text-base text-ink">
                {detail.modelAnswer}
              </p>
            ) : null}
          </section>
        </div>

        {/* Right: Aligned Criterion Rows */}
        <div>
          <form
            onSubmit={handleSaveOverrides}
            className="rounded-xs border border-rule bg-paper-sheet p-6"
          >
            <div className="grid grid-cols-[1fr_56px_88px] items-baseline gap-4 border-b border-rule pb-3">
              <h2 className="font-serif text-xl font-semibold text-ink">Criterion Marks</h2>
              <span className="text-right font-mono text-[11px] uppercase tracking-wider text-ink-muted">
                AI
              </span>
              <span className="text-right font-mono text-[11px] uppercase tracking-wider text-red-pen">
                Final
              </span>
            </div>

            {validationError ? (
              <div
                role="alert"
                className="mt-4 rounded-xs border border-red-pen/50 bg-red-pen/5 px-4 py-3 text-xs font-semibold text-red-pen"
              >
                {validationError}
              </div>
            ) : null}

            <div className="divide-y divide-rule border-b border-rule">
              {detail.criteria.map((c) => {
                const draft = drafts[c.criterionId] ?? {
                  finalScore: formatScore(c.finalScore),
                  reason: '',
                };
                const numericFinal = Number.parseFloat(draft.finalScore);
                const isChanged =
                  Number.isFinite(numericFinal) &&
                  Math.abs(numericFinal - Number(c.finalScore)) > 0.001;

                return (
                  <div
                    key={c.criterionId}
                    onMouseEnter={() => setActiveEvidence(c.evidence)}
                    onMouseLeave={() => setActiveEvidence(null)}
                    className={`py-4 transition-colors duration-150 ease-out ${
                      isChanged ? 'border-l-2 border-l-red-pen pl-4' : ''
                    }`}
                  >
                    <div className="grid grid-cols-[1fr_56px_88px] items-start gap-4">
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-2">
                          <p className="text-sm font-semibold text-ink">{c.description}</p>
                          {isChanged ? <Chip tone="flag">Modified</Chip> : null}
                        </div>
                        <p className="mt-1 text-xs leading-relaxed text-ink-muted">
                          {c.justification}
                        </p>
                      </div>

                      <div className="pt-1 text-right font-mono text-sm tabular-nums text-ink-muted">
                        {formatScore(c.aiScore)}
                      </div>

                      <div className="text-right">
                        <input
                          id={`score-${c.criterionId}`}
                          aria-label={`Final score for ${c.description} out of ${formatScore(c.maxMarks)}`}
                          type="number"
                          step="0.5"
                          min="0"
                          max={c.maxMarks}
                          value={draft.finalScore}
                          onChange={(e) =>
                            setDrafts((prev) => ({
                              ...prev,
                              [c.criterionId]: {
                                ...draft,
                                finalScore: e.target.value,
                              },
                            }))
                          }
                          className="w-full rounded-xs border border-rule bg-paper px-2 py-1 text-right font-mono text-sm font-semibold tabular-nums text-red-pen transition-colors duration-150 ease-out focus:border-red-pen focus:outline-none"
                        />
                        <span className="mt-1 block font-mono text-[10px] tabular-nums text-ink-muted">
                          / {formatScore(c.maxMarks)}
                        </span>
                      </div>
                    </div>

                    {c.evidence ? (
                      <button
                        type="button"
                        onClick={() =>
                          setActiveEvidence((prev) => (prev === c.evidence ? null : c.evidence))
                        }
                        className="mt-2 block text-left font-mono text-xs text-ink-muted underline decoration-ochre/70 underline-offset-4 transition-colors duration-150 ease-out hover:text-ink"
                      >
                        Quoted evidence: &ldquo;{c.evidence}&rdquo;
                      </button>
                    ) : (
                      <p className="mt-2 font-mono text-xs text-ochre-ink">
                        No verbatim quote verified
                      </p>
                    )}

                    {isChanged ? (
                      <div className="mt-3">
                        <RuledInput
                          id={`reason-${c.criterionId}`}
                          label="Override reason (required)"
                          type="text"
                          required
                          value={draft.reason}
                          onChange={(e) =>
                            setDrafts((prev) => ({
                              ...prev,
                              [c.criterionId]: {
                                ...draft,
                                reason: e.target.value,
                              },
                            }))
                          }
                          placeholder="State why this criterion score changed..."
                          className="border-red-pen/50 text-xs"
                        />
                      </div>
                    ) : null}
                  </div>
                );
              })}
            </div>

            <div className="mt-6 space-y-4">
              <RuledInput
                id="review-comment"
                label="Examiner note (optional)"
                type="text"
                value={comment}
                onChange={(e) => setComment(e.target.value)}
                placeholder="Optional note saved with this decision"
              />

              <Button
                type="submit"
                variant="primary"
                disabled={overrideMutation.isPending || changedCriteria.length === 0}
                className="w-full"
              >
                {overrideMutation.isPending ? 'Saving override…' : 'Save override'}
              </Button>
            </div>
          </form>
        </div>
      </div>

      {/* LEVEL 3: SIGNAL SCALE + VERTICAL HAIRLINE AUDIT TIMELINE */}
      <div className="mt-8 grid gap-8 lg:grid-cols-2">
        <SignalScale signals={detail.signals} />

        <section className="rounded-xs border border-rule bg-paper-sheet p-6">
          <h2 className="border-b border-rule pb-3 font-mono text-[11px] font-semibold uppercase tracking-widest text-ink-muted">
            Audit Trail ({detail.auditHistory.length})
          </h2>

          {detail.auditHistory.length === 0 ? (
            <p className="mt-4 font-serif text-base italic text-ink-muted">
              Confirm marks or save a score override above to record the first examiner entry.
            </p>
          ) : (
            <ol className="mt-4 space-y-4 border-l border-rule pl-4">
              {detail.auditHistory.map((entry) => (
                <li key={entry.id} className="relative">
                  <span
                    aria-hidden="true"
                    className={`absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full border ${
                      entry.action === 'OVERRIDE'
                        ? 'border-red-pen bg-red-pen'
                        : 'border-approved bg-approved'
                    }`}
                  />
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <span className="font-mono text-xs font-semibold tabular-nums text-ink">
                      {entry.action}
                      {entry.oldFinalScore !== null && entry.newFinalScore !== null
                        ? ` · ${formatScore(entry.oldFinalScore)} -> ${formatScore(entry.newFinalScore)}`
                        : ''}
                    </span>
                    <span className="font-mono text-[11px] tabular-nums text-ink-muted">
                      {new Date(entry.createdAt).toLocaleString()}
                    </span>
                  </div>
                  {entry.reason ? (
                    <p className="mt-1 text-sm text-ink-muted">&ldquo;{entry.reason}&rdquo;</p>
                  ) : null}
                </li>
              ))}
            </ol>
          )}
        </section>
      </div>
    </div>
  );
}

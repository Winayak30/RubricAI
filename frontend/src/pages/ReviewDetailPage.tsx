import React, { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '../api/client';
import type {
  CriterionOverrideItem,
  EvaluationDetailResponse,
  EvaluationSignals,
  FlagReason,
} from '../api/types';
import { ErrorBanner } from '../components/ErrorBanner';
import { EvidenceHighlighter } from '../components/EvidenceHighlighter';
import { formatScore, MarginScore } from '../components/MarginScore';
import { RuledSkeleton } from '../components/RuledSkeleton';

interface CriterionDraft {
  finalScore: string;
  reason: string;
}

const REASON_LABELS: Record<FlagReason, string> = {
  INJECTION_SUSPECTED: 'Injection suspected',
  LARGE_GAP: 'Large gap between LLM & signals',
  LOW_CONFIDENCE: 'Confidence below threshold',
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
          : 'Evaluation confirmed as-is.',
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
      setValidationError('No criterion scores changed. Use "Approve as is" to confirm without edits.');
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
        setValidationError(`Score for "${c.description}" must be in 0.5-mark increments.`);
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
          <Link to="/teacher/reviews" className="text-sm underline">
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

  return (
    <div className="mx-auto max-w-6xl px-6 py-10">
      {/* Breadcrumb + Top Meta */}
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-rule pb-4">
        <div className="flex items-center gap-2 font-mono text-xs uppercase tracking-widest text-ink-muted">
          <Link to="/teacher/reviews" className="underline hover:text-ink">
            Review Queue
          </Link>
          <span>/</span>
          <span>{detail.examTitle}</span>
        </div>

        <div className="flex flex-wrap items-center gap-3 font-mono text-xs">
          <span className="text-ink-muted">Student: {detail.studentEmail}</span>
          <span
            className={`border px-2.5 py-0.5 uppercase tracking-wider ${
              detail.status === 'NEEDS_REVIEW'
                ? 'border-red-pen bg-red-pen/10 text-red-pen'
                : detail.status === 'REVIEWED'
                  ? 'border-ink bg-paper-dark text-ink'
                  : 'border-approved bg-approved/10 text-approved'
            }`}
          >
            {detail.status}
          </span>
          <span className="text-ink-muted">v{detail.version}</span>
        </div>
      </div>

      {/* Conflict 409 banner */}
      {conflictNotice ? (
        <div
          role="alert"
          className="mt-6 flex flex-wrap items-center justify-between gap-4 border border-red-pen bg-red-pen/10 px-5 py-4"
        >
          <div>
            <p className="font-medium text-red-pen">Someone else changed this. Reload.</p>
            <p className="mt-0.5 text-xs text-ink">
              The evaluation version changed before your update was applied. Reload to inspect the
              latest marks and audit trail.
            </p>
          </div>
          <button
            type="button"
            onClick={() => detailQuery.refetch()}
            className="border border-red-pen bg-red-pen px-4 py-1.5 text-xs font-medium text-paper hover:bg-ink hover:border-ink"
          >
            Reload paper
          </button>
        </div>
      ) : null}

      {/* Injection banner */}
      {detail.injectionFlag ? (
        <div
          role="alert"
          className="mt-6 border-l-4 border-red-pen bg-red-pen/5 px-5 py-4"
        >
          <p className="font-mono text-xs font-semibold uppercase tracking-widest text-red-pen">
            Prompt-Injection Warning
          </p>
          <p className="mt-1 text-sm text-ink">
            Suspicious instruction-like phrasing was detected inside this student&apos;s answer.
            The answer was treated strictly as untrusted data during AI grading and held for manual
            verification.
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
          className="mt-6 border border-approved/50 bg-approved/10 px-4 py-3 text-sm font-medium text-approved"
        >
          {savedNotice}
        </div>
      ) : null}

      {/* Question Prompt */}
      <div className="mt-6 border-b border-rule pb-5">
        <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">Question</p>
        <h1 className="mt-2 font-serif text-2xl font-medium leading-snug text-ink">
          {detail.questionText}
        </h1>
      </div>

      {/* Main Split Examiner View */}
      <div className="mt-8 grid gap-10 lg:grid-cols-[1.05fr_0.95fr]">
        {/* Left: Student Paper + Evidence Highlights + Teacher Model Answer */}
        <div className="space-y-6">
          <section>
            <div className="mb-3 flex items-center justify-between">
              <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                Student Answer
              </h2>
              <span className="font-mono text-[11px] text-ink-muted">
                Ochre marks = LLM-cited evidence
              </span>
            </div>
            <div className="border border-rule bg-paper-dark/25 p-6">
              <EvidenceHighlighter
                text={detail.answerText}
                spans={evidenceSpans}
                activeQuote={activeEvidence}
              />
            </div>
          </section>

          <section className="border border-rule bg-paper p-5">
            <div className="flex items-center justify-between gap-2">
              <div>
                <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                  Teacher Reference · Hidden from students
                </p>
                <h3 className="mt-0.5 font-serif text-lg font-medium text-ink">Model Answer</h3>
              </div>
              <button
                type="button"
                onClick={() => setShowModelAnswer((prev) => !prev)}
                className="border border-rule px-3 py-1 text-xs font-medium text-ink hover:border-ink"
              >
                {showModelAnswer ? 'Hide' : 'Show model answer'}
              </button>
            </div>
            {showModelAnswer ? (
              <p className="mt-4 whitespace-pre-wrap border-t border-rule pt-4 text-sm leading-relaxed text-ink">
                {detail.modelAnswer}
              </p>
            ) : null}
          </section>

          {/* Audit Trail Timeline */}
          <section className="border border-rule bg-paper p-5">
            <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
              Audit Trail ({detail.auditHistory.length})
            </h2>
            {detail.auditHistory.length === 0 ? (
              <p className="mt-3 font-serif text-sm italic text-ink-muted">
                No teacher decisions recorded yet. Confirm or override on the right.
              </p>
            ) : (
              <ol className="mt-4 space-y-4 border-l border-rule pl-4">
                {detail.auditHistory.map((entry) => (
                  <li key={entry.id} className="relative">
                    <span
                      className={`absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full border ${
                        entry.action === 'OVERRIDE'
                          ? 'border-red-pen bg-red-pen'
                          : 'border-approved bg-approved'
                      }`}
                    />
                    <div className="flex flex-wrap items-baseline justify-between gap-2">
                      <span className="font-mono text-xs font-semibold text-ink">
                        {entry.action}
                        {entry.oldFinalScore !== null && entry.newFinalScore !== null
                          ? ` · ${formatScore(entry.oldFinalScore)} → ${formatScore(entry.newFinalScore)}`
                          : ''}
                      </span>
                      <span className="font-mono text-[11px] text-ink-muted">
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

        {/* Right: Signals Scale + Per-Criterion AI vs Editable Final Score */}
        <div className="space-y-6">
          {/* Score Header & Approve As Is */}
          <div className="border border-rule bg-paper-dark/30 p-6">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <MarginScore
                score={liveTotal}
                maxMarks={detail.maxMarks}
                animate={false}
                label={changedCriteria.length > 0 ? 'Pending final mark' : 'Current final mark'}
              />
              <div className="text-right">
                <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
                  AI Proposed (immutable)
                </p>
                <p className="mt-1 font-mono text-xl font-semibold tabular-nums text-ink">
                  {formatScore(detail.totalAiScore)} / {formatScore(detail.maxMarks)}
                </p>
              </div>
            </div>

            <div className="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-rule pt-4">
              <div className="flex flex-wrap gap-1.5">
                {detail.reasons.map((r) => (
                  <span
                    key={r}
                    className="border border-red-pen/40 bg-red-pen/5 px-2 py-0.5 font-mono text-[10px] uppercase tracking-wider text-red-pen"
                  >
                    {REASON_LABELS[r] || r}
                  </span>
                ))}
              </div>
              <button
                type="button"
                disabled={overrideMutation.isPending}
                onClick={handleConfirmAsIs}
                className="border border-approved bg-approved px-4 py-2 text-xs font-medium text-paper transition-colors hover:bg-ink hover:border-ink disabled:opacity-60"
              >
                {overrideMutation.isPending ? 'Saving…' : 'Approve as is'}
              </button>
            </div>
          </div>

          {/* Signals Panel: "Why this was flagged" */}
          <SignalsScalePanel signals={detail.signals} />

          {/* Per-Criterion Grading Form */}
          <form onSubmit={handleSaveOverrides} className="border border-rule bg-paper p-6">
            <div className="flex items-baseline justify-between border-b border-rule pb-3">
              <h2 className="font-serif text-xl font-semibold text-ink">Rubric Marks</h2>
              <span className="font-mono text-[11px] text-ink-muted">0.5-mark steps</span>
            </div>

            {validationError ? (
              <div
                role="alert"
                className="mt-4 border border-red-pen/50 bg-red-pen/5 px-3.5 py-2 text-xs font-medium text-red-pen"
              >
                {validationError}
              </div>
            ) : null}

            <div className="mt-4 divide-y divide-rule border-b border-rule">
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
                    className="space-y-3 py-4"
                  >
                    <div className="flex flex-wrap items-start justify-between gap-4">
                      <div className="min-w-0 flex-1">
                        <p className="text-sm font-medium text-ink">{c.description}</p>
                        <p className="mt-1 text-xs leading-relaxed text-ink-muted">
                          {c.justification}
                        </p>
                      </div>

                      <div className="flex shrink-0 items-center gap-4">
                        <div className="text-right">
                          <span className="block font-mono text-[10px] uppercase tracking-wider text-ink-muted">
                            AI
                          </span>
                          <span className="font-mono text-sm tabular-nums text-ink-muted">
                            {formatScore(c.aiScore)}
                          </span>
                        </div>

                        <div>
                          <label
                            htmlFor={`score-${c.criterionId}`}
                            className="block font-mono text-[10px] uppercase tracking-wider text-red-pen"
                          >
                            Final / {formatScore(c.maxMarks)}
                          </label>
                          <input
                            id={`score-${c.criterionId}`}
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
                            className="mt-0.5 w-20 border border-rule bg-paper px-2 py-1 text-right font-mono text-sm font-semibold tabular-nums text-red-pen focus:border-red-pen focus:outline-none"
                          />
                        </div>
                      </div>
                    </div>

                    {c.evidence ? (
                      <button
                        type="button"
                        onClick={() =>
                          setActiveEvidence((prev) => (prev === c.evidence ? null : c.evidence))
                        }
                        className="block text-left font-mono text-[11px] text-ink-muted underline decoration-ochre/70 underline-offset-4 hover:text-ink"
                      >
                        Quoted evidence: &ldquo;{c.evidence}&rdquo;
                      </button>
                    ) : (
                      <p className="font-mono text-[11px] text-ochre">No evidence snippet quoted</p>
                    )}

                    {isChanged ? (
                      <div>
                        <label
                          htmlFor={`reason-${c.criterionId}`}
                          className="block font-mono text-[10px] uppercase tracking-wider text-red-pen"
                        >
                          Override reason (required)
                        </label>
                        <input
                          id={`reason-${c.criterionId}`}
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
                          placeholder="Explain why you adjusted this mark..."
                          className="mt-1 w-full border border-red-pen/50 bg-paper px-3 py-1.5 text-xs text-ink focus:border-red-pen focus:outline-none"
                        />
                      </div>
                    ) : null}
                  </div>
                );
              })}
            </div>

            <div className="mt-5 space-y-4">
              <div>
                <label
                  htmlFor="review-comment"
                  className="block font-mono text-[11px] uppercase tracking-wider text-ink-muted"
                >
                  Examiner note (optional)
                </label>
                <input
                  id="review-comment"
                  type="text"
                  value={comment}
                  onChange={(e) => setComment(e.target.value)}
                  placeholder="Optional overall note saved with this review"
                  className="mt-1 w-full border border-rule bg-paper px-3 py-2 text-sm text-ink focus:border-ink focus:outline-none"
                />
              </div>

              <button
                type="submit"
                disabled={overrideMutation.isPending || changedCriteria.length === 0}
                className="w-full border border-ink bg-ink px-4 py-2.5 text-sm font-medium text-paper transition-colors hover:border-red-pen hover:bg-red-pen disabled:cursor-not-allowed disabled:opacity-45"
              >
                {overrideMutation.isPending
                  ? 'Recording overrides…'
                  : changedCriteria.length > 0
                    ? `Save ${changedCriteria.length} score override${changedCriteria.length === 1 ? '' : 's'}`
                    : 'Adjust any criterion score above to override'}
              </button>
            </div>
          </form>
        </div>
      </div>
    </div>
  );
}

function SignalsScalePanel({ signals }: { signals: EvaluationSignals }) {
  const llmPct = Math.round(Number(signals.llmRatio) * 100);
  const expPct = Math.round(Number(signals.expectedRatio) * 100);
  const gapPct = Math.round(Number(signals.gap) * 100);
  const gapThreshPct = Math.round(Number(signals.gapThreshold) * 100);
  const confPct = Math.round(Number(signals.confidence) * 100);
  const confThreshPct = Math.round(Number(signals.confidenceThreshold) * 100);

  const leftPct = Math.min(llmPct, expPct);
  const spanWidth = Math.max(1, Math.abs(llmPct - expPct));

  return (
    <section className="border border-rule bg-paper p-5">
      <div className="flex items-baseline justify-between">
        <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
          Why This Was Flagged
        </h2>
        <span className="font-mono text-[11px] text-ink-muted">
          Gap {gapPct}% (limit {gapThreshPct}%)
        </span>
      </div>

      {/* Horizontal agreement scale: LLM ratio vs Expected ratio */}
      <div className="mt-4">
        <div className="flex justify-between font-mono text-[11px] text-ink-muted">
          <span>LLM ratio: {llmPct}%</span>
          <span>Independent expected: {expPct}%</span>
        </div>

        <div className="relative mt-2 h-6 border border-rule bg-paper-dark/40">
          {/* Gap bar */}
          <div
            style={{ left: `${leftPct}%`, width: `${spanWidth}%` }}
            className="absolute top-2 h-2 bg-red-pen/35"
            title={`Gap: ${gapPct}%`}
          />
          {/* Expected marker */}
          <div
            style={{ left: `${expPct}%` }}
            className="absolute top-0.5 h-5 w-0.5 -translate-x-1/2 bg-approved"
            title={`Expected ratio ${expPct}%`}
          />
          {/* LLM marker */}
          <div
            style={{ left: `${llmPct}%` }}
            className="absolute top-0.5 h-5 w-0.5 -translate-x-1/2 bg-red-pen"
            title={`LLM ratio ${llmPct}%`}
          />
        </div>

        <div className="mt-1 flex justify-between font-mono text-[10px] text-ink-muted">
          <span>0%</span>
          <span>50%</span>
          <span>100%</span>
        </div>
      </div>

      {/* Confidence vs threshold */}
      <div className="mt-5">
        <div className="flex justify-between font-mono text-[11px]">
          <span className="text-ink-muted">
            Confidence:{' '}
            <strong className={confPct < confThreshPct ? 'text-red-pen' : 'text-approved'}>
              {confPct}%
            </strong>
          </span>
          <span className="text-ink-muted">Threshold: {confThreshPct}%</span>
        </div>
        <div className="relative mt-1.5 h-3 border border-rule bg-paper-dark/40">
          <div
            style={{ width: `${Math.min(100, Math.max(0, confPct))}%` }}
            className={`h-full ${confPct < confThreshPct ? 'bg-red-pen/70' : 'bg-approved/70'}`}
          />
          <div
            style={{ left: `${confThreshPct}%` }}
            className="absolute -top-1 h-5 w-0.5 bg-ink"
            title={`Auto-approve threshold ${confThreshPct}%`}
          />
        </div>
      </div>

      {/* Raw Signal Figures */}
      <dl className="mt-5 grid grid-cols-3 gap-3 border-t border-rule pt-4 font-mono text-xs">
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">Semantic sim</dt>
          <dd className="mt-0.5 tabular-nums text-ink">
            {Number(signals.semanticSim).toFixed(3)}
          </dd>
        </div>
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">Keyword cov</dt>
          <dd className="mt-0.5 tabular-nums text-ink">
            {signals.keywordCov === null ? 'N/A' : Number(signals.keywordCov).toFixed(3)}
          </dd>
        </div>
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">LLM self-conf</dt>
          <dd className="mt-0.5 tabular-nums text-ink">
            {Number(signals.llmSelfConfidence).toFixed(3)}
          </dd>
        </div>
      </dl>
    </section>
  );
}

import type { EvaluationSignals } from '../api/types';

export function SignalScale({ signals }: { signals: EvaluationSignals }) {
  const llmPct = Math.round(Number(signals.llmRatio) * 100);
  const expPct = Math.round(Number(signals.expectedRatio) * 100);
  const gapPct = Math.round(Number(signals.gap) * 100);
  const gapThreshPct = Math.round(Number(signals.gapThreshold) * 100);
  const confPct = Math.round(Number(signals.confidence) * 100);
  const confThreshPct = Math.round(Number(signals.confidenceThreshold) * 100);

  const leftPct = Math.min(llmPct, expPct);
  const spanWidth = Math.max(1, Math.abs(llmPct - expPct));
  const gapExceeded = gapPct > gapThreshPct;
  const lowConf = confPct < confThreshPct;

  return (
    <section className="rounded-xs border border-rule bg-paper-sheet p-6">
      <div className="flex flex-wrap items-baseline justify-between gap-2 border-b border-rule pb-3">
        <h2 className="font-mono text-[11px] font-semibold uppercase tracking-widest text-ink-muted">
          Why This Was Flagged
        </h2>
        <span
          className={`font-mono text-xs tabular-nums ${
            gapExceeded ? 'font-semibold text-red-pen' : 'text-ink-muted'
          }`}
        >
          Gap: {gapPct}% (limit {gapThreshPct}%)
        </span>
      </div>

      {/* Horizontal agreement scale: LLM ratio vs Expected ratio + Red gap span */}
      <div className="mt-4">
        <div className="flex flex-wrap justify-between gap-2 font-mono text-xs tabular-nums">
          <span className="text-red-pen">LLM ratio: {llmPct}%</span>
          <span className="text-approved">Independent expected: {expPct}%</span>
        </div>

        <div
          className="relative mt-2 h-8 rounded-xs border border-rule bg-paper-dark/50"
          role="img"
          aria-label={`LLM ratio ${llmPct}% compared with independent expected ratio ${expPct}%, gap ${gapPct}%`}
        >
          {/* 50% subtle center tick */}
          <div className="absolute left-1/2 top-0 h-full w-px bg-rule" />

          {/* Red gap span */}
          <div
            style={{ left: `${leftPct}%`, width: `${spanWidth}%` }}
            className="absolute top-3 h-2 bg-red-pen/35"
          />

          {/* Independent expected tick */}
          <div
            style={{ left: `${expPct}%` }}
            className="absolute top-1 h-6 w-1 -translate-x-1/2 bg-approved"
          />

          {/* LLM score tick */}
          <div
            style={{ left: `${llmPct}%` }}
            className="absolute top-1 h-6 w-1 -translate-x-1/2 bg-red-pen"
          />
        </div>

        <div className="mt-1 flex justify-between font-mono text-[10px] tabular-nums text-ink-muted">
          <span>0%</span>
          <span>50%</span>
          <span>100%</span>
        </div>
      </div>

      {/* Confidence scale + labelled threshold tick */}
      <div className="mt-6">
        <div className="flex flex-wrap justify-between gap-2 font-mono text-xs tabular-nums">
          <span className={lowConf ? 'font-semibold text-red-pen' : 'font-semibold text-approved'}>
            Confidence: {confPct}%
          </span>
          <span className="text-ink-muted">Auto-approve tick: {confThreshPct}%</span>
        </div>

        <div className="relative mt-2 h-4 rounded-xs border border-rule bg-paper-dark/50">
          <div
            style={{ width: `${Math.min(100, Math.max(0, confPct))}%` }}
            className={`h-full transition-all duration-250 ease-out ${
              lowConf ? 'bg-red-pen/70' : 'bg-approved/70'
            }`}
          />
          <div
            style={{ left: `${confThreshPct}%` }}
            className="absolute -top-1 h-6 w-0.5 bg-ink"
          />
        </div>
      </div>

      {/* Signal figures */}
      <dl className="mt-6 grid grid-cols-3 gap-4 border-t border-rule pt-4 font-mono text-xs">
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">Semantic sim</dt>
          <dd className="mt-1 font-semibold tabular-nums text-ink">
            {Number(signals.semanticSim).toFixed(3)}
          </dd>
        </div>
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">Keyword cov</dt>
          <dd className="mt-1 font-semibold tabular-nums text-ink">
            {signals.keywordCov === null ? 'N/A' : Number(signals.keywordCov).toFixed(3)}
          </dd>
        </div>
        <div>
          <dt className="text-[10px] uppercase tracking-wider text-ink-muted">LLM self-conf</dt>
          <dd className="mt-1 font-semibold tabular-nums text-ink">
            {Number(signals.llmSelfConfidence).toFixed(3)}
          </dd>
        </div>
      </dl>
    </section>
  );
}

import { useEffect, useState } from 'react';

interface MarginScoreProps {
  score: number;
  maxMarks: number;
  animate?: boolean;
  label?: string;
  size?: 'md' | 'lg';
}

export function formatScore(value: number): string {
  const rounded = Math.round(value * 10) / 10;
  return Number.isInteger(rounded) ? `${rounded}` : rounded.toFixed(1);
}

export function MarginScore({
  score,
  maxMarks,
  animate = true,
  label,
  size = 'lg',
}: MarginScoreProps) {
  const [displayed, setDisplayed] = useState<number>(() => (animate ? 0 : score));

  useEffect(() => {
    if (!animate) {
      setDisplayed(score);
      return;
    }
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (reduced) {
      setDisplayed(score);
      return;
    }

    let frame = 0;
    const start = performance.now();
    const duration = 380;

    function tick(now: number) {
      const progress = Math.min(1, (now - start) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      setDisplayed(score * eased);
      if (progress < 1) {
        frame = requestAnimationFrame(tick);
      } else {
        setDisplayed(score);
      }
    }

    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [score, animate]);

  const textSize = size === 'lg' ? 'text-4xl' : 'text-2xl';

  return (
    <div className="inline-flex flex-col items-start">
      {label ? (
        <span className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">
          {label}
        </span>
      ) : null}
      <div className="relative inline-flex items-baseline gap-1 pb-1.5">
        <span className={`font-mono font-semibold tabular-nums text-red-pen ${textSize}`}>
          {formatScore(displayed)}
        </span>
        <span className="font-mono text-base tabular-nums text-ink-muted">
          / {formatScore(maxMarks)}
        </span>
        <svg
          aria-hidden="true"
          viewBox="0 0 120 8"
          preserveAspectRatio="none"
          className="absolute bottom-0 left-0 h-2 w-full overflow-visible"
        >
          <path
            d="M1 5.5 C 32 2.5, 78 6.8, 119 3.5"
            fill="none"
            stroke="#B3261E"
            strokeWidth="2"
            strokeLinecap="round"
          />
        </svg>
      </div>
    </div>
  );
}

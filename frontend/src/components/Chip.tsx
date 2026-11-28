import React from 'react';

type ChipTone = 'neutral' | 'flag' | 'warning' | 'approved' | 'ink';

const TONES: Record<ChipTone, string> = {
  neutral: 'border-rule bg-paper-dark/70 text-ink',
  flag: 'border-red-pen/60 bg-red-pen/10 text-red-pen',
  warning: 'border-ochre/60 bg-ochre/10 text-ochre-ink',
  approved: 'border-approved/50 bg-approved/10 text-approved',
  ink: 'border-ink/40 bg-paper-dark text-ink',
};

interface ChipProps {
  tone?: ChipTone;
  className?: string;
  children: React.ReactNode;
}

export function Chip({ tone = 'neutral', className = '', children }: ChipProps) {
  return (
    <span
      className={`inline-flex items-center rounded-xs border px-2 py-0.5 font-mono text-[11px] font-semibold uppercase tracking-wider ${TONES[tone]} ${className}`.trim()}
    >
      {children}
    </span>
  );
}

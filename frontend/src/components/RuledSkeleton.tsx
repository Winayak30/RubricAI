interface RuledSkeletonProps {
  lines?: number;
  label?: string;
}

export function RuledSkeleton({ lines = 5, label }: RuledSkeletonProps) {
  return (
    <div className="space-y-4 py-2" aria-busy="true" aria-label={label || 'Loading'}>
      {label ? (
        <p className="font-mono text-[11px] uppercase tracking-widest text-ink-muted">{label}</p>
      ) : null}
      <div className="divide-y divide-rule border-y border-rule">
        {Array.from({ length: lines }).map((_, idx) => (
          <div key={idx} className="flex items-center justify-between gap-6 py-4">
            <div
              className="h-3 rounded-xs animate-pulse bg-ink/10"
              style={{ width: `${55 + ((idx * 17) % 35)}%` }}
            />
            <div className="h-3 w-16 rounded-xs animate-pulse bg-ink/10" />
          </div>
        ))}
      </div>
    </div>
  );
}

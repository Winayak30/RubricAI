import React from 'react';

interface LedgerColumn {
  label: string;
  align?: 'left' | 'right';
}

interface LedgerTableProps {
  columns: LedgerColumn[];
  children: React.ReactNode;
}

export function LedgerTable({ columns, children }: LedgerTableProps) {
  return (
    <div className="w-full overflow-x-auto">
      <table className="w-full min-w-[640px] border-collapse text-left">
        <thead>
          <tr className="border-b border-ink/30 font-mono text-[11px] uppercase tracking-widest text-ink-muted">
            {columns.map((col) => (
              <th
                key={col.label}
                className={`py-3 font-normal ${
                  col.align === 'right' ? 'px-4 text-right' : 'pr-4 text-left'
                }`}
              >
                {col.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-rule border-b border-rule">{children}</tbody>
      </table>
    </div>
  );
}

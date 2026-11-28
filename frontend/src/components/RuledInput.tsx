import React from 'react';

interface RuledInputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  label?: string;
  id?: string;
  hint?: string;
}

export function RuledInput({
  label,
  id,
  hint,
  className = '',
  ...rest
}: RuledInputProps) {
  return (
    <div>
      {label ? (
        <label
          htmlFor={id}
          className="block font-mono text-[11px] uppercase tracking-wider text-ink-muted"
        >
          {label}
        </label>
      ) : null}
      <input
        id={id}
        className={`w-full rounded-xs border border-rule bg-paper-sheet px-3 py-2 text-sm text-ink placeholder:text-ink-muted/70 transition-colors duration-150 ease-out focus:border-ink focus:outline-none ${label ? 'mt-1.5' : ''} ${className}`.trim()}
        {...rest}
      />
      {hint ? <p className="mt-1 text-xs text-ink-muted">{hint}</p> : null}
    </div>
  );
}

import React from 'react';

interface RuledTextareaProps extends React.TextareaHTMLAttributes<HTMLTextAreaElement> {
  label?: string;
  id?: string;
  ruled?: boolean;
  rightMeta?: React.ReactNode;
}

export function RuledTextarea({
  label,
  id,
  ruled = false,
  rightMeta,
  className = '',
  ...rest
}: RuledTextareaProps) {
  return (
    <div>
      {label || rightMeta ? (
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          {label ? (
            <label
              htmlFor={id}
              className="font-mono text-[11px] uppercase tracking-wider text-ink-muted"
            >
              {label}
            </label>
          ) : (
            <span />
          )}
          {rightMeta ? <div>{rightMeta}</div> : null}
        </div>
      ) : null}
      <textarea
        id={id}
        className={`w-full rounded-xs border border-rule px-4 py-2 text-ink placeholder:text-ink-muted/70 transition-colors duration-150 ease-out focus:border-ink focus:outline-none ${
          ruled
            ? 'ruled-paper font-serif text-[18px] leading-[32px]'
            : 'bg-paper-sheet text-sm leading-relaxed'
        } ${label || rightMeta ? 'mt-2' : ''} ${className}`.trim()}
        {...rest}
      />
    </div>
  );
}

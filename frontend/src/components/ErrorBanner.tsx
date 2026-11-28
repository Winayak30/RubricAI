import { ApiError } from '../api/client';

interface ErrorBannerProps {
  error: unknown;
  title?: string;
  action?: {
    label: string;
    onClick: () => void;
  };
  onDismiss?: () => void;
}

export function getErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.fieldErrors.length > 0) {
      return `${error.message} (${error.fieldErrors.map((f) => `${f.field}: ${f.message}`).join('; ')})`;
    }
    return error.message;
  }
  if (error instanceof Error) {
    return error.message;
  }
  return 'An unexpected error occurred.';
}

export function ErrorBanner({ error, title, action, onDismiss }: ErrorBannerProps) {
  if (!error) return null;

  const isConflict = error instanceof ApiError && error.status === 409;
  const isRateLimit = error instanceof ApiError && error.status === 429;
  const heading =
    title ||
    (isConflict
      ? 'Conflict detected'
      : isRateLimit
        ? 'Rate limit reached'
        : 'Unable to complete request');

  return (
    <div
      role="alert"
      className="border border-red-pen/50 bg-red-pen/5 px-4 py-3 text-sm text-ink"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="font-medium text-red-pen">{heading}</p>
          <p className="mt-0.5 text-ink">{getErrorMessage(error)}</p>
          {error instanceof ApiError && error.retryAfterSeconds ? (
            <p className="mt-1 font-mono text-xs text-ink-muted">
              Retry after {error.retryAfterSeconds}s
            </p>
          ) : null}
        </div>
        <div className="flex items-center gap-2">
          {action ? (
            <button
              type="button"
              onClick={action.onClick}
              className="border border-red-pen px-3 py-1 text-xs font-medium text-red-pen hover:bg-red-pen hover:text-paper"
            >
              {action.label}
            </button>
          ) : null}
          {onDismiss ? (
            <button
              type="button"
              onClick={onDismiss}
              className="text-xs text-ink-muted underline hover:text-ink"
            >
              Dismiss
            </button>
          ) : null}
        </div>
      </div>
    </div>
  );
}

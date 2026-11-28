import React from 'react';

interface State {
  hasError: boolean;
  message: string;
}

export class RouteErrorBoundary extends React.Component<{ children: React.ReactNode }, State> {
  state: State = { hasError: false, message: '' };

  static getDerivedStateFromError(error: Error): State {
    return {
      hasError: true,
      message: error.message || 'An unexpected rendering error occurred.',
    };
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="mx-auto max-w-3xl px-6 py-16">
          <div className="border border-red-pen/40 bg-paper-dark/50 p-8">
            <p className="font-mono text-xs uppercase tracking-widest text-red-pen">Display error</p>
            <h1 className="mt-2 font-serif text-2xl font-semibold text-ink">
              Something went wrong on this page
            </h1>
            <p className="mt-2 text-sm text-ink-muted">{this.state.message}</p>
            <button
              type="button"
              onClick={() => {
                this.setState({ hasError: false, message: '' });
                window.location.reload();
              }}
              className="mt-6 border border-ink px-4 py-2 text-sm font-medium text-ink hover:bg-ink hover:text-paper"
            >
              Reload page
            </button>
          </div>
        </div>
      );
    }

    return this.props.children;
  }
}

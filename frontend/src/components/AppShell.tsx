import React from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export function AppShell({ children }: { children: React.ReactNode }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  function handleLogout() {
    logout();
    navigate('/login', { replace: true });
  }

  const navLinkClass = ({ isActive }: { isActive: boolean }) =>
    [
      'border-b-2 pb-1 text-sm font-medium transition-colors',
      isActive
        ? 'border-red-pen text-ink'
        : 'border-transparent text-ink-muted hover:text-ink',
    ].join(' ');

  return (
    <div className="flex min-h-screen flex-col">
      <header className="border-b border-rule bg-paper/95 backdrop-blur-sm">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-6 py-4">
          <div className="flex items-baseline gap-8">
            <Link
              to={
                user?.role === 'TEACHER'
                  ? '/teacher/exams'
                  : user?.role === 'STUDENT'
                    ? '/student/exams'
                    : '/login'
              }
              className="flex items-baseline gap-2.5"
            >
              <span className="font-serif text-xl font-semibold tracking-tight text-ink">
                RubricAI
              </span>
              <span className="hidden font-mono text-[11px] uppercase tracking-widest text-ink-muted sm:inline">
                The Marked Paper
              </span>
            </Link>

            {user?.role === 'TEACHER' ? (
              <nav className="flex items-center gap-6" aria-label="Teacher navigation">
                <NavLink to="/teacher/exams" className={navLinkClass}>
                  Exams
                </NavLink>
                <NavLink to="/teacher/reviews" className={navLinkClass}>
                  Review Queue
                </NavLink>
                <NavLink to="/how-scoring-works" className={navLinkClass}>
                  How scoring works
                </NavLink>
              </nav>
            ) : null}

            {user?.role === 'STUDENT' ? (
              <nav className="flex items-center gap-6" aria-label="Student navigation">
                <NavLink to="/student/exams" className={navLinkClass}>
                  Exams
                </NavLink>
                <NavLink to="/student/submissions" className={navLinkClass}>
                  My Submissions
                </NavLink>
                <NavLink to="/how-scoring-works" className={navLinkClass}>
                  How scoring works
                </NavLink>
              </nav>
            ) : null}
          </div>

          {user ? (
            <div className="flex items-center gap-4 text-sm">
              <div className="flex items-center gap-2">
                <span className="font-mono text-xs text-ink-muted">{user.email}</span>
                <span className="border border-rule bg-paper-dark px-2 py-0.5 font-mono text-[10px] uppercase tracking-widest text-ink">
                  {user.role}
                </span>
              </div>
              <button
                type="button"
                onClick={handleLogout}
                className="border border-rule px-3 py-1 text-xs font-medium text-ink transition-colors hover:border-ink hover:bg-ink hover:text-paper"
              >
                Sign out
              </button>
            </div>
          ) : (
            <div className="flex items-center gap-4 text-sm">
              <Link to="/how-scoring-works" className="text-ink-muted hover:text-ink">
                How scoring works
              </Link>
              <Link
                to="/login"
                className="border border-ink px-3 py-1 text-xs font-medium text-ink hover:bg-ink hover:text-paper"
              >
                Sign in
              </Link>
            </div>
          )}
        </div>
      </header>

      <main className="flex-1">{children}</main>

      <footer className="border-t border-rule bg-paper-dark/40">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-6 py-4 text-xs text-ink-muted">
          <span>
            RubricAI — AI proposes scores, independent signals verify them, teachers hold the final mark.
          </span>
          <Link to="/how-scoring-works" className="underline decoration-rule underline-offset-4 hover:text-ink">
            How hybrid scoring &amp; review thresholds work
          </Link>
        </div>
      </footer>
    </div>
  );
}

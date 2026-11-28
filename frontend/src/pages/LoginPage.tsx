import React, { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import type { UserRole } from '../api/types';
import { ApiError } from '../api/client';
import { useAuth } from '../auth/AuthContext';

const DEMO_ACCOUNTS: { label: string; email: string; password: string; role: UserRole; note: string }[] = [
  {
    label: 'Teacher — Examiner Desk',
    email: 'teacher@rubricai.demo',
    password: 'DemoPassword123!',
    role: 'TEACHER',
    note: 'Exams, rubrics, review queue & overrides',
  },
  {
    label: 'Student 1 — Candidate Paper',
    email: 'student1@rubricai.demo',
    password: 'DemoPassword123!',
    role: 'STUDENT',
    note: 'Submitted answers & review outcomes',
  },
  {
    label: 'Student 2 — Candidate Paper',
    email: 'student2@rubricai.demo',
    password: 'DemoPassword123!',
    role: 'STUDENT',
    note: 'Additional demo submissions',
  },
];

export function LoginPage() {
  const { user, login, register } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState<UserRole>('STUDENT');
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const from = (location.state as { from?: string } | null)?.from;

  useEffect(() => {
    if (user) {
      const fallback = user.role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
      navigate(from || fallback, { replace: true });
    }
  }, [user, from, navigate]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setErrorMessage(null);
    setNotice(null);
    setSubmitting(true);
    try {
      if (mode === 'register') {
        await register(email.trim(), password, role);
        const me = await login(email.trim(), password);
        const dest = me.role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
        navigate(dest, { replace: true });
      } else {
        const me = await login(email.trim(), password);
        const fallback = me.role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
        navigate(from || fallback, { replace: true });
      }
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors.length > 0) {
          setErrorMessage(err.fieldErrors.map((f) => `${f.field}: ${f.message}`).join(' · '));
        } else {
          setErrorMessage(err.message);
        }
      } else {
        setErrorMessage('Sign-in failed. Check your credentials and try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleDemoLogin(demoEmail: string, demoPassword: string) {
    setErrorMessage(null);
    setNotice(null);
    setEmail(demoEmail);
    setPassword(demoPassword);
    setMode('login');
    setSubmitting(true);
    try {
      const me = await login(demoEmail, demoPassword);
      const dest = me.role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
      navigate(dest, { replace: true });
    } catch (err) {
      setErrorMessage(
        err instanceof ApiError
          ? err.message
          : 'Demo sign-in failed. Confirm the backend is running with rubricai.demo.seed=true.',
      );
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="mx-auto max-w-5xl px-6 py-12">
      <div className="grid gap-12 lg:grid-cols-[1.15fr_0.85fr]">
        {/* Left: Editorial statement + Demo accounts */}
        <div className="flex flex-col justify-between border-b border-rule pb-8 lg:border-b-0 lg:border-r lg:pb-0 lg:pr-10">
          <div>
            <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
              Automated Descriptive Answer Evaluation
            </p>
            <h1 className="mt-3 font-serif text-4xl font-semibold leading-tight text-ink">
              The Marked Paper
            </h1>
            <p className="mt-4 max-w-lg text-base leading-relaxed text-ink-muted">
              An examiner&apos;s desk where AI proposes criterion-by-criterion marks, independent
              semantic and keyword signals verify the score, and teachers hold the final red pen
              with every decision recorded.
            </p>

            <div className="mt-8 border-t border-rule pt-6">
              <div className="flex items-center justify-between">
                <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                  Use demo account
                </h2>
                <span className="font-mono text-[11px] text-ink-muted">Seeded mock data</span>
              </div>

              <div className="mt-3 divide-y divide-rule border-y border-rule">
                {DEMO_ACCOUNTS.map((acct) => (
                  <button
                    key={acct.email}
                    type="button"
                    disabled={submitting}
                    onClick={() => handleDemoLogin(acct.email, acct.password)}
                    className="flex w-full items-center justify-between gap-4 py-3 text-left transition-colors hover:bg-paper-dark/60 disabled:opacity-60"
                  >
                    <div>
                      <p className="text-sm font-medium text-ink">{acct.label}</p>
                      <p className="font-mono text-xs text-ink-muted">
                        {acct.email} · {acct.note}
                      </p>
                    </div>
                    <span className="shrink-0 border border-ink px-2.5 py-1 font-mono text-[11px] uppercase tracking-wider text-ink">
                      Sign in
                    </span>
                  </button>
                ))}
              </div>
            </div>
          </div>

          <div className="mt-8 pt-4 text-xs text-ink-muted">
            <Link
              to="/how-scoring-works"
              className="underline decoration-rule underline-offset-4 hover:text-ink"
            >
              Read how hybrid scoring, confidence &amp; review escalation work →
            </Link>
          </div>
        </div>

        {/* Right: Sign-in / Register Form */}
        <div className="border border-rule bg-paper-dark/35 p-8">
          <div className="flex items-center gap-6 border-b border-rule pb-4">
            <button
              type="button"
              onClick={() => {
                setMode('login');
                setErrorMessage(null);
              }}
              className={`border-b-2 pb-1 text-sm font-medium transition-colors ${
                mode === 'login'
                  ? 'border-red-pen text-ink'
                  : 'border-transparent text-ink-muted hover:text-ink'
              }`}
            >
              Sign in
            </button>
            <button
              type="button"
              onClick={() => {
                setMode('register');
                setErrorMessage(null);
              }}
              className={`border-b-2 pb-1 text-sm font-medium transition-colors ${
                mode === 'register'
                  ? 'border-red-pen text-ink'
                  : 'border-transparent text-ink-muted hover:text-ink'
              }`}
            >
              Create account
            </button>
          </div>

          <form onSubmit={handleSubmit} className="mt-6 space-y-5">
            {errorMessage ? (
              <div
                role="alert"
                className="border border-red-pen/50 bg-red-pen/5 px-3.5 py-2.5 text-sm text-red-pen"
              >
                {errorMessage}
              </div>
            ) : null}

            {notice ? (
              <div className="border border-approved/40 bg-approved/5 px-3.5 py-2.5 text-sm text-approved">
                {notice}
              </div>
            ) : null}

            <div>
              <label htmlFor="auth-email" className="block text-xs font-medium uppercase tracking-wider text-ink-muted">
                Email address
              </label>
              <input
                id="auth-email"
                type="email"
                required
                autoComplete="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="examiner@university.edu"
                className="mt-1.5 w-full border border-rule bg-paper px-3 py-2 text-sm text-ink placeholder:text-ink-muted/60 focus:border-ink focus:outline-none"
              />
            </div>

            <div>
              <label htmlFor="auth-password" className="block text-xs font-medium uppercase tracking-wider text-ink-muted">
                Password
              </label>
              <input
                id="auth-password"
                type="password"
                required
                minLength={8}
                autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Minimum 8 characters"
                className="mt-1.5 w-full border border-rule bg-paper px-3 py-2 text-sm text-ink placeholder:text-ink-muted/60 focus:border-ink focus:outline-none"
              />
            </div>

            {mode === 'register' ? (
              <div>
                <span className="block text-xs font-medium uppercase tracking-wider text-ink-muted">
                  Role
                </span>
                <div className="mt-2 grid grid-cols-2 gap-3">
                  {(['STUDENT', 'TEACHER'] as const).map((option) => (
                    <button
                      key={option}
                      type="button"
                      onClick={() => setRole(option)}
                      className={`border px-3 py-2 text-left text-xs font-medium transition-colors ${
                        role === option
                          ? 'border-ink bg-ink text-paper'
                          : 'border-rule bg-paper text-ink hover:border-ink'
                      }`}
                    >
                      {option === 'STUDENT' ? 'Student' : 'Teacher'}
                    </button>
                  ))}
                </div>
              </div>
            ) : null}

            <button
              type="submit"
              disabled={submitting}
              className="w-full border border-ink bg-ink px-4 py-2.5 text-sm font-medium text-paper transition-colors hover:bg-red-pen hover:border-red-pen disabled:opacity-60"
            >
              {submitting
                ? mode === 'login'
                  ? 'Signing in…'
                  : 'Creating account…'
                : mode === 'login'
                  ? 'Open workspace'
                  : 'Create account & enter'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}

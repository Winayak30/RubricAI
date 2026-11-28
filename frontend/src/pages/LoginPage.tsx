import React, { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import type { UserRole } from '../api/types';
import { ApiError } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { Button } from '../components/Button';
import { RuledInput } from '../components/RuledInput';

const DEMO_ACCOUNTS: {
  label: string;
  email: string;
  password: string;
  role: UserRole;
  note: string;
}[] = [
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
      <div className="grid gap-10 lg:grid-cols-[1.15fr_0.85fr]">
        {/* Left: Editorial desk & Demo ledger */}
        <div className="flex flex-col justify-between border-b border-rule pb-8 lg:border-b-0 lg:border-r lg:pb-0 lg:pr-10">
          <div>
            <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
              Automated Descriptive Answer Evaluation
            </p>
            <h1 className="mt-2 font-serif text-4xl font-semibold leading-tight text-ink">
              The Marked Paper
            </h1>
            <p className="mt-4 max-w-lg text-base leading-relaxed text-ink-muted">
              An examiner&apos;s desk where AI proposes criterion-by-criterion marks, independent
              semantic and keyword signals verify the score, and teachers hold the final red pen
              with every change on record.
            </p>

            <div className="mt-8 border-t border-rule pt-6">
              <div className="flex items-center justify-between gap-4">
                <h2 className="font-mono text-xs uppercase tracking-widest text-ink-muted">
                  Use demo account
                </h2>
                <span className="font-mono text-[11px] text-ink-muted">Seeded mock data</span>
              </div>

              <div className="mt-4 divide-y divide-rule border-y border-rule">
                {DEMO_ACCOUNTS.map((acct) => (
                  <button
                    key={acct.email}
                    type="button"
                    disabled={submitting}
                    onClick={() => handleDemoLogin(acct.email, acct.password)}
                    className="flex w-full items-center justify-between gap-4 py-4 text-left transition-colors duration-150 ease-out hover:bg-paper-dark/50 disabled:opacity-50"
                  >
                    <div>
                      <p className="text-sm font-semibold text-ink">{acct.label}</p>
                      <p className="mt-1 font-mono text-xs text-ink-muted">
                        {acct.email} · {acct.note}
                      </p>
                    </div>
                    <span className="shrink-0 rounded-xs border border-ink/70 px-3 py-1 font-mono text-xs font-semibold text-ink">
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
              className="underline decoration-rule underline-offset-4 transition-colors duration-150 ease-out hover:text-ink"
            >
              Read how hybrid scoring, confidence &amp; review escalation work →
            </Link>
          </div>
        </div>

        {/* Right: Sign-in / Register Panel */}
        <div className="rounded-xs border border-rule bg-paper-sheet p-8">
          <div className="flex items-center gap-6 border-b border-rule pb-4">
            <button
              type="button"
              onClick={() => {
                setMode('login');
                setErrorMessage(null);
              }}
              className={`border-b-2 pb-1 text-sm transition-colors duration-150 ease-out ${
                mode === 'login'
                  ? 'border-red-pen font-semibold text-ink'
                  : 'border-transparent font-normal text-ink-muted hover:text-ink'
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
              className={`border-b-2 pb-1 text-sm transition-colors duration-150 ease-out ${
                mode === 'register'
                  ? 'border-red-pen font-semibold text-ink'
                  : 'border-transparent font-normal text-ink-muted hover:text-ink'
              }`}
            >
              Create account
            </button>
          </div>

          <form onSubmit={handleSubmit} className="mt-6 space-y-6">
            {errorMessage ? (
              <div
                role="alert"
                className="rounded-xs border border-red-pen/50 bg-red-pen/5 px-4 py-3 text-sm text-red-pen"
              >
                {errorMessage}
              </div>
            ) : null}

            {notice ? (
              <div className="rounded-xs border border-approved/40 bg-approved/10 px-4 py-3 text-sm text-approved">
                {notice}
              </div>
            ) : null}

            <RuledInput
              id="auth-email"
              label="Email address"
              type="email"
              required
              autoComplete="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="examiner@university.edu"
            />

            <RuledInput
              id="auth-password"
              label="Password"
              type="password"
              required
              minLength={8}
              autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Minimum 8 characters"
            />

            {mode === 'register' ? (
              <div>
                <span className="block font-mono text-[11px] uppercase tracking-wider text-ink-muted">
                  Role
                </span>
                <div className="mt-2 grid grid-cols-2 gap-3">
                  {(['STUDENT', 'TEACHER'] as const).map((option) => (
                    <button
                      key={option}
                      type="button"
                      onClick={() => setRole(option)}
                      className={`rounded-xs border px-3 py-2 text-left text-xs font-semibold transition-colors duration-150 ease-out ${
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

            <Button type="submit" variant="primary" disabled={submitting} className="w-full">
              {submitting
                ? mode === 'login'
                  ? 'Signing in…'
                  : 'Creating account…'
                : mode === 'login'
                  ? 'Sign in'
                  : 'Create account'}
            </Button>
          </form>
        </div>
      </div>
    </div>
  );
}

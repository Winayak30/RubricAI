import React from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import type { UserRole } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { ButtonLink } from '../components/Button';
import { RuledSkeleton } from '../components/RuledSkeleton';

interface ProtectedRouteProps {
  allowedRoles?: UserRole[];
  children: React.ReactNode;
}

export function ProtectedRoute({ allowedRoles, children }: ProtectedRouteProps) {
  const { user, token, isLoading } = useAuth();
  const location = useLocation();

  if (isLoading) {
    return (
      <div className="mx-auto max-w-4xl px-6 py-16">
        <RuledSkeleton lines={4} label="Checking credentials" />
      </div>
    );
  }

  if (!token || !user) {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }

  if (allowedRoles && !allowedRoles.includes(user.role)) {
    const homeHref = user.role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
    return (
      <div className="mx-auto max-w-3xl px-6 py-16">
        <div className="rounded-xs border border-red-pen/50 bg-paper-sheet p-8">
          <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
            403 — Access restricted
          </p>
          <h1 className="mt-2 font-serif text-2xl font-semibold text-ink">
            This desk belongs to {allowedRoles.includes('TEACHER') ? 'teachers' : 'students'}
          </h1>
          <p className="mt-2 text-sm text-ink-muted">
            You are signed in as <span className="font-mono text-ink">{user.email}</span> (
            {user.role.toLowerCase()}). You do not have permission to open this page.
          </p>
          <div className="mt-6">
            <ButtonLink to={homeHref} variant="primary">
              Return to workspace
            </ButtonLink>
          </div>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}

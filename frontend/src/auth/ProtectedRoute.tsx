import React from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import type { UserRole } from '../api/types';
import { useAuth } from './AuthContext';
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
    return (
      <div className="mx-auto max-w-3xl px-6 py-16">
        <div className="border border-red-pen/40 bg-paper-dark/60 p-8">
          <p className="font-mono text-xs uppercase tracking-widest text-red-pen">403 — Access restricted</p>
          <h1 className="mt-2 font-serif text-2xl font-semibold text-ink">
            This desk belongs to {allowedRoles.includes('TEACHER') ? 'teachers' : 'students'}
          </h1>
          <p className="mt-2 text-sm text-ink-muted">
            You are signed in as <span className="font-mono text-ink">{user.email}</span> ({user.role.toLowerCase()}).
            You do not have permission to view this page.
          </p>
          <div className="mt-6">
            <NavigateHomeLink role={user.role} />
          </div>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}

function NavigateHomeLink({ role }: { role: UserRole }) {
  const href = role === 'TEACHER' ? '/teacher/exams' : '/student/exams';
  return (
    <a
      href={href}
      className="inline-block border border-ink px-4 py-2 text-sm font-medium text-ink transition-colors hover:bg-ink hover:text-paper"
    >
      Return to your workspace
    </a>
  );
}

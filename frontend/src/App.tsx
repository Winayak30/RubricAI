import { Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './auth/AuthContext';
import { ProtectedRoute } from './auth/ProtectedRoute';
import { AppShell } from './components/AppShell';
import { RouteErrorBoundary } from './components/RouteErrorBoundary';
import { ExamBuilderPage } from './pages/ExamBuilderPage';
import { HowScoringWorksPage } from './pages/HowScoringWorksPage';
import { LoginPage } from './pages/LoginPage';
import { ReviewDetailPage } from './pages/ReviewDetailPage';
import { ReviewQueuePage } from './pages/ReviewQueuePage';
import { StudentExamsPage } from './pages/StudentExamsPage';
import { StudentSubmissionResultPage } from './pages/StudentSubmissionResultPage';
import { StudentSubmissionsPage } from './pages/StudentSubmissionsPage';
import { StudentSubmitPage } from './pages/StudentSubmitPage';
import { TeacherExamsPage } from './pages/TeacherExamsPage';

function HomeRedirect() {
  const { user, isLoading } = useAuth();
  if (isLoading) return null;
  if (!user) return <Navigate to="/login" replace />;
  return (
    <Navigate
      to={user.role === 'TEACHER' ? '/teacher/exams' : '/student/exams'}
      replace
    />
  );
}

export function App() {
  return (
    <RouteErrorBoundary>
      <AppShell>
        <Routes>
          <Route path="/" element={<HomeRedirect />} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/how-scoring-works" element={<HowScoringWorksPage />} />

          {/* Teacher routes */}
          <Route
            path="/teacher/exams"
            element={
              <ProtectedRoute allowedRoles={['TEACHER']}>
                <TeacherExamsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/teacher/exams/:examId"
            element={
              <ProtectedRoute allowedRoles={['TEACHER']}>
                <ExamBuilderPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/teacher/reviews"
            element={
              <ProtectedRoute allowedRoles={['TEACHER']}>
                <ReviewQueuePage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/teacher/reviews/:id"
            element={
              <ProtectedRoute allowedRoles={['TEACHER']}>
                <ReviewDetailPage />
              </ProtectedRoute>
            }
          />

          {/* Student routes */}
          <Route
            path="/student/exams"
            element={
              <ProtectedRoute allowedRoles={['STUDENT']}>
                <StudentExamsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/student/submit/:questionId"
            element={
              <ProtectedRoute allowedRoles={['STUDENT']}>
                <StudentSubmitPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/student/submissions"
            element={
              <ProtectedRoute allowedRoles={['STUDENT']}>
                <StudentSubmissionsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/student/submissions/:id"
            element={
              <ProtectedRoute allowedRoles={['STUDENT']}>
                <StudentSubmissionResultPage />
              </ProtectedRoute>
            }
          />

          <Route
            path="*"
            element={
              <div className="mx-auto max-w-3xl px-6 py-16">
                <p className="font-mono text-xs uppercase tracking-widest text-red-pen">404</p>
                <h1 className="mt-2 font-serif text-3xl text-ink">Page not found</h1>
                <p className="mt-2 text-sm text-ink-muted">
                  That desk address does not exist.
                </p>
              </div>
            }
          />
        </Routes>
      </AppShell>
    </RouteErrorBoundary>
  );
}

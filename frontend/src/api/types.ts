export type UserRole = 'TEACHER' | 'STUDENT';

export interface FieldErrorItem {
  field: string;
  message: string;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  traceId: string;
  fieldErrors: FieldErrorItem[];
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

// Auth
export interface RegisterRequest {
  email: string;
  password: string;
  role: UserRole;
}

export interface RegisterResponse {
  id: string;
  email: string;
  role: UserRole;
  createdAt: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresAt: string;
  role: UserRole;
}

export interface AuthMeResponse {
  id: string;
  email: string;
  role: UserRole;
}

// Exams
export interface TeacherExamResponse {
  id: string;
  title: string;
  submissionCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface StudentExamResponse {
  id: string;
  title: string;
}

export type ExamResponse = TeacherExamResponse | StudentExamResponse;

export function isTeacherExam(exam: ExamResponse): exam is TeacherExamResponse {
  return 'submissionCount' in exam;
}

export interface ExamRequest {
  title: string;
}

// Questions
export interface TeacherQuestionResponse {
  id: string;
  examId: string;
  text: string;
  modelAnswer: string;
  keywords: string[];
  maxMarks: number;
  rubricMarksTotal: number;
  rubricComplete: boolean;
  position: number;
  createdAt: string;
  updatedAt: string;
}

export interface StudentQuestionResponse {
  id: string;
  text: string;
  maxMarks: number;
}

export type QuestionResponse = TeacherQuestionResponse | StudentQuestionResponse;

export function isTeacherQuestion(q: QuestionResponse): q is TeacherQuestionResponse {
  return 'modelAnswer' in q;
}

export interface QuestionRequest {
  text: string;
  modelAnswer: string;
  keywords?: string[];
  maxMarks: number;
}

// Rubric Criteria
export interface CriterionResponse {
  id: string;
  questionId: string;
  description: string;
  maxMarks: number;
  position: number;
  createdAt: string;
  updatedAt: string;
}

export interface CriterionRequest {
  description: string;
  maxMarks: number;
}

// Submissions (STUDENT)
export type SubmissionStatus = 'PENDING' | 'PROCESSING' | 'DONE' | 'FAILED';
export type EvaluationStatus = 'AUTO_APPROVED' | 'NEEDS_REVIEW' | 'REVIEWED';

export interface CreateSubmissionRequest {
  questionId: string;
  answerText: string;
}

export interface CreateSubmissionResponse {
  id: string;
  status: SubmissionStatus;
}

export interface StudentCriterionSummary {
  criterionId: string;
  description: string;
  maxMarks: number;
  finalScore: number;
  justification: string;
  evidence: string;
}

export interface SubmissionEvaluationView {
  status: EvaluationStatus;
  totalFinalScore: number | null;
  maxMarks: number | null;
  criteria: StudentCriterionSummary[] | null;
}

export interface SubmissionResponse {
  id: string;
  questionId: string;
  answerText: string;
  status: SubmissionStatus;
  createdAt: string;
  updatedAt: string;
  evaluation: SubmissionEvaluationView | null;
}

// Review & Evaluations (TEACHER)
export type FlagReason = 'LOW_CONFIDENCE' | 'LARGE_GAP' | 'INJECTION_SUSPECTED';

export interface ReviewQueueItem {
  evaluationId: string;
  submissionId: string;
  examId: string;
  examTitle: string;
  questionId: string;
  questionText: string;
  studentEmail: string;
  totalAiScore: number;
  totalFinalScore: number;
  maxMarks: number;
  confidence: number;
  gap: number;
  injectionFlag: boolean;
  reasons: FlagReason[];
  createdAt: string;
}

export interface EvaluationSignals {
  semanticSim: number;
  keywordCov: number | null;
  llmRatio: number;
  expectedRatio: number;
  gap: number;
  llmSelfConfidence: number;
  confidence: number;
  confidenceThreshold: number;
  gapThreshold: number;
}

export interface TeacherCriterionScore {
  criterionId: string;
  description: string;
  maxMarks: number;
  aiScore: number;
  finalScore: number;
  justification: string;
  evidence: string;
}

export type AuditAction = 'OVERRIDE' | 'CONFIRM';

export interface EvaluationAuditEntry {
  id: string;
  criterionId: string | null;
  teacherId: string;
  action: AuditAction;
  oldFinalScore: number | null;
  newFinalScore: number | null;
  reason: string | null;
  createdAt: string;
}

export interface EvaluationDetailResponse {
  id: string;
  submissionId: string;
  examId: string;
  examTitle: string;
  questionId: string;
  questionText: string;
  modelAnswer: string;
  studentEmail: string;
  answerText: string;
  status: EvaluationStatus;
  injectionFlag: boolean;
  version: number;
  totalAiScore: number;
  totalFinalScore: number;
  maxMarks: number;
  signals: EvaluationSignals;
  reasons: FlagReason[];
  criteria: TeacherCriterionScore[];
  auditHistory: EvaluationAuditEntry[];
  reviewedBy: string | null;
  reviewedAt: string | null;
  reviewComment: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CriterionOverrideItem {
  criterionId: string;
  finalScore: number;
  reason?: string;
}

export interface OverrideRequest {
  version: number;
  comment?: string;
  criteria?: CriterionOverrideItem[];
}

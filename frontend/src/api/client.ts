import type {
  ApiErrorBody,
  AuthMeResponse,
  CreateSubmissionRequest,
  CreateSubmissionResponse,
  CriterionRequest,
  CriterionResponse,
  EvaluationDetailResponse,
  ExamRequest,
  ExamResponse,
  LoginRequest,
  LoginResponse,
  OverrideRequest,
  PageResponse,
  QuestionRequest,
  QuestionResponse,
  RegisterRequest,
  RegisterResponse,
  ReviewQueueItem,
  StudentExamResponse,
  StudentQuestionResponse,
  SubmissionResponse,
  TeacherExamResponse,
  TeacherQuestionResponse,
} from './types';

export const API_BASE_URL =
  (import.meta.env.VITE_API_URL as string | undefined)?.replace(/\/+$/, '') ||
  'http://localhost:8080';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly traceId: string | null;
  readonly fieldErrors: { field: string; message: string }[];
  readonly retryAfterSeconds: number | null;

  constructor(
    status: number,
    code: string,
    message: string,
    traceId: string | null = null,
    fieldErrors: { field: string; message: string }[] = [],
    retryAfterSeconds: number | null = null,
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.traceId = traceId;
    this.fieldErrors = fieldErrors;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

let inMemoryToken: string | null = null;
let onUnauthorizedCallback: (() => void) | null = null;

export function setAuthToken(token: string | null): void {
  inMemoryToken = token;
}

export function getAuthToken(): string | null {
  return inMemoryToken;
}

export function setOnUnauthorized(cb: (() => void) | null): void {
  onUnauthorizedCallback = cb;
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  skipAuth?: boolean;
  skipUnauthorizedRedirect?: boolean;
}

async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const {
    method = 'GET',
    body,
    headers = {},
    skipAuth = false,
    skipUnauthorizedRedirect = false,
  } = options;

  const finalHeaders: Record<string, string> = {
    ...headers,
  };

  if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json';
  }

  if (!skipAuth && inMemoryToken) {
    finalHeaders['Authorization'] = `Bearer ${inMemoryToken}`;
  }

  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      method,
      headers: finalHeaders,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(
      0,
      'NETWORK_ERROR',
      'Unable to reach the RubricAI server. Check that the backend is running.',
    );
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const retryHeader = response.headers.get('Retry-After');
  const retryAfterSeconds = retryHeader ? Number.parseInt(retryHeader, 10) : null;
  const headerTraceId = response.headers.get('X-Trace-Id');

  const text = await response.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = null;
    }
  }

  if (!response.ok) {
    const errBody = parsed as Partial<ApiErrorBody> | null;
    const apiErr = new ApiError(
      response.status,
      errBody?.code || `HTTP_${response.status}`,
      errBody?.message || defaultStatusMessage(response.status),
      errBody?.traceId || headerTraceId,
      Array.isArray(errBody?.fieldErrors) ? errBody.fieldErrors : [],
      Number.isFinite(retryAfterSeconds) ? retryAfterSeconds : null,
    );

    if (response.status === 401 && !skipUnauthorizedRedirect && onUnauthorizedCallback) {
      onUnauthorizedCallback();
    }

    throw apiErr;
  }

  return parsed as T;
}

function defaultStatusMessage(status: number): string {
  switch (status) {
    case 401:
      return 'Your session has expired. Please sign in again.';
    case 403:
      return 'You do not have permission to view or change this resource.';
    case 404:
      return 'The requested record could not be found.';
    case 409:
      return 'This record changed before your update could be saved.';
    case 422:
      return 'This action cannot be completed because validation requirements are not met.';
    case 429:
      return 'Too many requests. Please wait a moment and try again.';
    default:
      return 'An unexpected error occurred while talking to the server.';
  }
}

export const api = {
  auth: {
    register(data: RegisterRequest): Promise<RegisterResponse> {
      return request<RegisterResponse>('/api/auth/register', {
        method: 'POST',
        body: data,
        skipAuth: true,
        skipUnauthorizedRedirect: true,
      });
    },
    login(data: LoginRequest): Promise<LoginResponse> {
      return request<LoginResponse>('/api/auth/login', {
        method: 'POST',
        body: data,
        skipAuth: true,
        skipUnauthorizedRedirect: true,
      });
    },
    me(): Promise<AuthMeResponse> {
      return request<AuthMeResponse>('/api/auth/me', {
        skipUnauthorizedRedirect: true,
      });
    },
  },

  exams: {
    list<T extends ExamResponse = ExamResponse>(page = 0, size = 50): Promise<PageResponse<T>> {
      return request<PageResponse<T>>(`/api/exams?page=${page}&size=${size}`);
    },
    listTeacher(page = 0, size = 50): Promise<PageResponse<TeacherExamResponse>> {
      return request<PageResponse<TeacherExamResponse>>(`/api/exams?page=${page}&size=${size}`);
    },
    listStudent(page = 0, size = 50): Promise<PageResponse<StudentExamResponse>> {
      return request<PageResponse<StudentExamResponse>>(`/api/exams?page=${page}&size=${size}`);
    },
    get<T extends ExamResponse = ExamResponse>(id: string): Promise<T> {
      return request<T>(`/api/exams/${id}`);
    },
    create(data: ExamRequest): Promise<TeacherExamResponse> {
      return request<TeacherExamResponse>('/api/exams', {
        method: 'POST',
        body: data,
      });
    },
    update(id: string, data: ExamRequest): Promise<TeacherExamResponse> {
      return request<TeacherExamResponse>(`/api/exams/${id}`, {
        method: 'PUT',
        body: data,
      });
    },
    remove(id: string): Promise<void> {
      return request<void>(`/api/exams/${id}`, {
        method: 'DELETE',
      });
    },
  },

  questions: {
    listByExam<T extends QuestionResponse = QuestionResponse>(
      examId: string,
      page = 0,
      size = 50,
    ): Promise<PageResponse<T>> {
      return request<PageResponse<T>>(`/api/exams/${examId}/questions?page=${page}&size=${size}`);
    },
    listTeacher(examId: string, page = 0, size = 50): Promise<PageResponse<TeacherQuestionResponse>> {
      return request<PageResponse<TeacherQuestionResponse>>(
        `/api/exams/${examId}/questions?page=${page}&size=${size}`,
      );
    },
    listStudent(examId: string, page = 0, size = 50): Promise<PageResponse<StudentQuestionResponse>> {
      return request<PageResponse<StudentQuestionResponse>>(
        `/api/exams/${examId}/questions?page=${page}&size=${size}`,
      );
    },
    get<T extends QuestionResponse = QuestionResponse>(id: string): Promise<T> {
      return request<T>(`/api/questions/${id}`);
    },
    create(examId: string, data: QuestionRequest): Promise<TeacherQuestionResponse> {
      return request<TeacherQuestionResponse>(`/api/exams/${examId}/questions`, {
        method: 'POST',
        body: data,
      });
    },
    update(id: string, data: QuestionRequest): Promise<TeacherQuestionResponse> {
      return request<TeacherQuestionResponse>(`/api/questions/${id}`, {
        method: 'PUT',
        body: data,
      });
    },
    remove(id: string): Promise<void> {
      return request<void>(`/api/questions/${id}`, {
        method: 'DELETE',
      });
    },
  },

  criteria: {
    list(questionId: string, page = 0, size = 100): Promise<PageResponse<CriterionResponse>> {
      return request<PageResponse<CriterionResponse>>(
        `/api/questions/${questionId}/criteria?page=${page}&size=${size}`,
      );
    },
    create(questionId: string, data: CriterionRequest): Promise<CriterionResponse> {
      return request<CriterionResponse>(`/api/questions/${questionId}/criteria`, {
        method: 'POST',
        body: data,
      });
    },
    update(
      questionId: string,
      criterionId: string,
      data: CriterionRequest,
    ): Promise<CriterionResponse> {
      return request<CriterionResponse>(`/api/questions/${questionId}/criteria/${criterionId}`, {
        method: 'PUT',
        body: data,
      });
    },
    remove(questionId: string, criterionId: string): Promise<void> {
      return request<void>(`/api/questions/${questionId}/criteria/${criterionId}`, {
        method: 'DELETE',
      });
    },
  },

  submissions: {
    create(
      data: CreateSubmissionRequest,
      idempotencyKey: string,
    ): Promise<CreateSubmissionResponse> {
      return request<CreateSubmissionResponse>('/api/submissions', {
        method: 'POST',
        body: data,
        headers: {
          'Idempotency-Key': idempotencyKey,
        },
      });
    },
    list(page = 0, size = 50): Promise<PageResponse<SubmissionResponse>> {
      return request<PageResponse<SubmissionResponse>>(
        `/api/submissions?page=${page}&size=${size}`,
      );
    },
    get(id: string): Promise<SubmissionResponse> {
      return request<SubmissionResponse>(`/api/submissions/${id}`);
    },
  },

  reviews: {
    list(params: { examId?: string; page?: number; size?: number } = {}): Promise<
      PageResponse<ReviewQueueItem>
    > {
      const search = new URLSearchParams();
      if (params.examId) search.set('examId', params.examId);
      search.set('page', String(params.page ?? 0));
      search.set('size', String(params.size ?? 50));
      return request<PageResponse<ReviewQueueItem>>(`/api/reviews?${search.toString()}`);
    },
    getEvaluation(id: string): Promise<EvaluationDetailResponse> {
      return request<EvaluationDetailResponse>(`/api/evaluations/${id}`);
    },
    override(id: string, body: OverrideRequest): Promise<EvaluationDetailResponse> {
      return request<EvaluationDetailResponse>(`/api/evaluations/${id}/override`, {
        method: 'PUT',
        body,
      });
    },
  },
};

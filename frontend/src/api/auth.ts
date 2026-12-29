export interface UserResponse {
  id: string;
  name: string;
  email: string;
  createdAt: string;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  user: UserResponse;
}

export type FieldErrors = Record<string, string>;

interface ErrorResponseBody {
  error?: string;
  details?: FieldErrors;
}

export class ApiError extends Error {
  readonly status: number;
  readonly fieldErrors: FieldErrors;

  constructor(status: number, message: string, fieldErrors: FieldErrors = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

const utf8Encoder = new TextEncoder();

export function getUtf8ByteLength(value: string): number {
  return utf8Encoder.encode(value).length;
}

export function isValidEmail(email: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

async function parseErrorResponse(response: Response): Promise<ApiError> {
  let body: ErrorResponseBody | null = null;
  const contentType = response.headers.get('content-type') ?? '';

  if (contentType.includes('application/json')) {
    try {
      body = (await response.json()) as ErrorResponseBody;
    } catch {
      body = null;
    }
  }

  const fieldErrors = body?.details ?? {};

  if (response.status === 404) {
    return new ApiError(
      404,
      body?.error || 'The requested resource was not found.',
    );
  }

  if (response.status === 409) {
    return new ApiError(409, body?.error || 'Email is already registered.');
  }

  if (response.status === 401) {
    return new ApiError(401, body?.error || 'Invalid email or password.');
  }

  if (response.status === 400) {
    const fallbackMessage =
      Object.keys(fieldErrors).length > 0
        ? 'Please fix the highlighted fields and try again.'
        : 'Invalid input. Please check your details and try again.';
    return new ApiError(400, body?.error || fallbackMessage, fieldErrors);
  }

  if (response.status >= 500) {
    return new ApiError(
      response.status,
      'Could not reach the backend server. Please make sure it is running and try again.',
    );
  }

  return new ApiError(
    response.status,
    body?.error || 'Something went wrong. Please try again.',
  );
}

export async function requestJson<T>(url: string, options: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(url, options);
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      throw err;
    }
    throw new ApiError(
      0,
      'Network error. Please make sure the backend server is running.',
    );
  }

  if (!response.ok) {
    throw await parseErrorResponse(response);
  }

  return (await response.json()) as T;
}

export function registerUser(
  name: string,
  email: string,
  password: string,
): Promise<UserResponse> {
  return requestJson<UserResponse>('/api/auth/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, email, password }),
  });
}

export function loginUser(
  email: string,
  password: string,
): Promise<LoginResponse> {
  return requestJson<LoginResponse>('/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
  });
}

export function getCurrentUser(
  accessToken: string,
  signal?: AbortSignal,
): Promise<UserResponse> {
  return requestJson<UserResponse>('/api/auth/me', {
    method: 'GET',
    headers: {
      Authorization: `Bearer ${accessToken}`,
    },
    signal,
  });
}

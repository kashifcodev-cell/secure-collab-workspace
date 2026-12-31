export interface UserResponse {
  id: string;
  name: string;
  email: string;
  twoFactorEnabled: boolean;
  createdAt: string;
}

export interface LoginResponse {
  accessToken: string | null;
  tokenType: string | null;
  expiresIn: number;
  user: UserResponse | null;
  requiresTwoFactor: boolean;
  challengeToken: string | null;
}

export interface TotpSetupResponse {
  manualKey: string;
  otpauthUri: string;
  qrCodeDataUrl: string;
}

export interface TotpEnableResponse {
  recoveryCodes: string[];
}

export interface MessageResponse {
  message: string;
}

export type FieldErrors = Record<string, string>;

interface ErrorResponseBody {
  error?: string;
  code?: string;
  details?: FieldErrors;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;
  readonly fieldErrors: FieldErrors;

  constructor(
    status: number,
    message: string,
    fieldErrors: FieldErrors = {},
    code?: string,
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }
}

const CSRF_COOKIE_NAME = 'XSRF-TOKEN';
const CSRF_HEADER_NAME = 'X-XSRF-TOKEN';

const utf8Encoder = new TextEncoder();

export function getUtf8ByteLength(value: string): number {
  return utf8Encoder.encode(value).length;
}

export function isValidEmail(email: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`;
  const parts = document.cookie.split(';');
  for (const part of parts) {
    const trimmed = part.trim();
    if (trimmed.startsWith(prefix)) {
      return decodeURIComponent(trimmed.slice(prefix.length));
    }
  }
  return null;
}

async function fetchCsrfCookie(): Promise<string | null> {
  const response = await fetch('/api/auth/csrf', {
    method: 'GET',
    credentials: 'same-origin',
  });
  if (!response.ok) {
    throw await parseErrorResponse(response);
  }
  return readCookie(CSRF_COOKIE_NAME);
}

export async function ensureCsrfToken(forceRefresh = false): Promise<string | null> {
  if (!forceRefresh) {
    const existing = readCookie(CSRF_COOKIE_NAME);
    if (existing) {
      return existing;
    }
  }
  return fetchCsrfCookie();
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

  if (response.status === 403) {
    return new ApiError(
      403,
      body?.error || 'Request blocked for security reasons. Please try again.',
      fieldErrors,
      body?.code,
    );
  }

  if (response.status === 400) {
    const fallbackMessage =
      Object.keys(fieldErrors).length > 0
        ? 'Please fix the highlighted fields and try again.'
        : 'Invalid input. Please check your details and try again.';
    return new ApiError(400, body?.error || fallbackMessage, fieldErrors);
  }

  if (response.status === 429) {
    return new ApiError(
      429,
      body?.error || 'Too many failed attempts. Please try again later.',
    );
  }

  if (response.status >= 500) {
    return new ApiError(
      response.status,
      body?.error || 'Something went wrong on the server. Please try again.',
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
    response = await fetch(url, {
      credentials: 'same-origin',
      ...options,
    });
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

  if (response.status === 204) {
    return undefined as T;
  }

  return (await response.json()) as T;
}

async function fetchWithCsrf(url: string, method: 'POST'): Promise<Response> {
  const send = async (csrfToken: string | null) => {
    const headers: Record<string, string> = {};
    if (csrfToken) {
      headers[CSRF_HEADER_NAME] = csrfToken;
    }
    return fetch(url, {
      method,
      credentials: 'same-origin',
      headers,
    });
  };

  let csrfToken = await ensureCsrfToken();
  let response = await send(csrfToken);

  if (response.status === 403) {
    csrfToken = await ensureCsrfToken(true);
    response = await send(csrfToken);
  }

  return response;
}

let refreshInFlight: Promise<LoginResponse> | null = null;

/**
 * Uses a single-flight promise so concurrent callers (and React StrictMode double-mounts)
 * share one refresh request instead of sending the same token twice.
 */
export function refreshSession(): Promise<LoginResponse> {
  if (!refreshInFlight) {
    refreshInFlight = (async () => {
      let response: Response;
      try {
        response = await fetchWithCsrf('/api/auth/refresh', 'POST');
      } catch {
        throw new ApiError(
          0,
          'Network error. Please make sure the backend server is running.',
        );
      }

      if (!response.ok) {
        throw await parseErrorResponse(response);
      }

      return (await response.json()) as LoginResponse;
    })().finally(() => {
      refreshInFlight = null;
    });
  }

  return refreshInFlight;
}

export async function logoutSession(): Promise<void> {
  let response: Response;
  try {
    response = await fetchWithCsrf('/api/auth/logout', 'POST');
  } catch {
    throw new ApiError(
      0,
      'Network error. Please make sure the backend server is running.',
    );
  }

  if (!response.ok) {
    throw await parseErrorResponse(response);
  }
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

const verifyInFlight = new Map<string, Promise<MessageResponse>>();

/**
 * Deduplicates verification calls per token so React StrictMode double-mounts
 * do not submit the same single-use token twice.
 */
export function verifyEmail(token: string): Promise<MessageResponse> {
  const existing = verifyInFlight.get(token);
  if (existing) {
    return existing;
  }

  const request = requestJson<MessageResponse>('/api/auth/verify-email', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ token }),
  }).finally(() => {
    verifyInFlight.delete(token);
  });

  verifyInFlight.set(token, request);
  return request;
}

export function resendVerificationEmail(email: string): Promise<MessageResponse> {
  return requestJson<MessageResponse>('/api/auth/resend-verification', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email }),
  });
}

export function requestPasswordReset(email: string): Promise<MessageResponse> {
  return requestJson<MessageResponse>('/api/auth/forgot-password', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email }),
  });
}

export function resetPassword(
  token: string,
  password: string,
): Promise<MessageResponse> {
  return requestJson<MessageResponse>('/api/auth/reset-password', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ token, password }),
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

export function completeTwoFactorLogin(
  challengeToken: string,
  code: string,
): Promise<LoginResponse> {
  return requestJson<LoginResponse>('/api/auth/login/2fa', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ challengeToken, code }),
  });
}

export function setupTwoFactor(
  accessToken: string,
  password: string,
): Promise<TotpSetupResponse> {
  return requestJson<TotpSetupResponse>('/api/auth/2fa/setup', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ password }),
  });
}

export function enableTwoFactor(
  accessToken: string,
  code: string,
): Promise<TotpEnableResponse> {
  return requestJson<TotpEnableResponse>('/api/auth/2fa/enable', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ code }),
  });
}

export function disableTwoFactor(
  accessToken: string,
  password: string,
  code: string,
): Promise<void> {
  return requestJson<void>('/api/auth/2fa/disable', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ password, code }),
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

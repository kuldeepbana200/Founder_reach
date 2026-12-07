const safeMethods = new Set(['GET', 'HEAD', 'OPTIONS', 'TRACE']);

export type ApiFieldErrors = Record<string, string>;

type ApiErrorPayload = {
  code?: unknown;
  message?: unknown;
  detail?: unknown;
  fieldErrors?: unknown;
  errors?: unknown;
};

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code: string,
    readonly fieldErrors: ApiFieldErrors = {},
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`;
  const cookie = document.cookie
    .split(';')
    .map((value) => value.trim())
    .find((value) => value.startsWith(prefix));
  return cookie ? decodeURIComponent(cookie.slice(prefix.length)) : null;
}

function stringValue(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() ? value.trim() : undefined;
}

function fieldErrorsFrom(payload: ApiErrorPayload | null): ApiFieldErrors {
  const fields: ApiFieldErrors = {};
  const source = payload?.fieldErrors ?? payload?.errors;
  if (source && typeof source === 'object' && !Array.isArray(source)) {
    for (const [field, message] of Object.entries(source)) {
      const text = stringValue(message);
      if (text) fields[field] = text;
    }
  } else if (Array.isArray(source)) {
    for (const item of source) {
      if (!item || typeof item !== 'object') continue;
      const entry = item as Record<string, unknown>;
      const field = stringValue(entry.field) ?? stringValue(entry.name);
      const message = stringValue(entry.defaultMessage) ?? stringValue(entry.message);
      if (field && message) fields[field] = message;
    }
  }
  return fields;
}

function safeMessage(status: number, code: string | undefined, payload: ApiErrorPayload | null): string {
  switch (code) {
    case 'INVALID_CREDENTIALS':
      return 'Email or password is incorrect.';
    case 'TEST_EMAIL_CONFIGURATION_MISSING':
      return 'Test email service is not configured. Please contact the application administrator.';
    case 'TEST_EMAIL_SUBMISSION_FAILED':
      return 'The test email could not be submitted. No delivery is confirmed.';
    case 'EMAIL_CONFIGURATION_MISSING':
      return 'Email service is not configured. Please contact the application administrator.';
    case 'OUTREACH_TEST_RECIPIENT_MISSING':
      return 'OUTREACH_TEST_RECIPIENT is not configured. Sending is blocked.';
    case 'OUTREACH_TEST_RECIPIENT_INVALID':
      return 'OUTREACH_TEST_RECIPIENT is invalid. Sending is blocked.';
    case 'RESUME_FILE_TOO_LARGE':
      return 'The resume exceeds the 10 MB limit. Choose a smaller PDF or DOCX file.';
    default:
      break;
  }

  if (status === 401) return 'Your session has expired. Please log in again.';
  if (status === 403) return "You don't have permission to perform this action.";
  if (status === 400) return 'Some information is missing or invalid. Please check the highlighted fields.';
  if (status === 404) return 'This record could not be found. It may have been removed.';
  if (status === 409) return 'This action conflicts with the current record state. Refresh and try again.';
  if (status === 422) {
    return stringValue(payload?.message) ?? stringValue(payload?.detail)
      ?? 'The request could not be completed. Review the information and try again.';
  }
  if (status === 413) return 'The uploaded file is too large. Choose a smaller file and try again.';
  if (status === 429) return 'Too many requests. Please wait and try again.';
  if (status === 500 || status === 502 || status === 503 || status >= 500) {
    return 'The server could not complete this request. Please try again later.';
  }
  return 'The request could not be completed. Please try again.';
}

async function responseError(response: Response): Promise<ApiError> {
  let payload: ApiErrorPayload | null = null;
  try {
    const text = await response.text();
    if (text.trim()) {
      const parsed: unknown = JSON.parse(text);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        payload = parsed as ApiErrorPayload;
      }
    }
  } catch {
    payload = null;
  }
  const code = stringValue(payload?.code) ?? `HTTP_${response.status}`;
  return new ApiError(
    safeMessage(response.status, stringValue(payload?.code), payload),
    response.status,
    code,
    fieldErrorsFrom(payload),
  );
}

function networkError(): ApiError {
  return new ApiError(
    'The server could not be reached. Check your connection or whether the backend is running, then try again.',
    0,
    'NETWORK_ERROR',
  );
}

async function request(input: RequestInfo | URL, init: RequestInit): Promise<Response> {
  try {
    return await window.fetch(input, init);
  } catch {
    throw networkError();
  }
}

export async function apiFetch(input: RequestInfo | URL, init: RequestInit = {}): Promise<Response> {
  const method = (init.method ?? 'GET').toUpperCase();
  const credentials = init.credentials ?? 'include';
  const headers = new Headers(init.headers);

  if (!safeMethods.has(method)) {
    const csrfResponse = await request('/api/auth/csrf', {
      method: 'GET',
      credentials,
      cache: 'no-store',
    });
    if (!csrfResponse.ok) throw await responseError(csrfResponse);

    const csrfToken = readCookie('XSRF-TOKEN');
    if (!csrfToken) {
      throw new ApiError(
        'The security token could not be loaded. Refresh the page and try again.',
        0,
        'CSRF_TOKEN_MISSING',
      );
    }
    headers.set('X-XSRF-TOKEN', csrfToken);
  }

  return request(input, { ...init, credentials, headers });
}

export async function readJson<T>(response: Response): Promise<T> {
  if (!response.ok) throw await responseError(response);
  if (response.status === 204) return undefined as T;

  const text = await response.text();
  if (!text.trim()) return undefined as T;
  try {
    return JSON.parse(text) as T;
  } catch {
    throw new ApiError(
      'The server returned an invalid response. Please try again.',
      response.status,
      'INVALID_RESPONSE',
    );
  }
}

export function userErrorMessage(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.message : fallback;
}

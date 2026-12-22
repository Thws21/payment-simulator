let language = 'vi';
let csrf = null;
let csrfRequest = null;
let epoch = 0;
const expired = new Set();
export class ApiError extends Error {
  constructor(code, { status = 0, reasonCode, fieldErrors = [], message, requestId } = {}) {
    super(code);
    this.name = 'ApiError';
    this.code = code;
    this.status = status;
    this.reasonCode = reasonCode;
    this.fieldErrors = fieldErrors;
    this.serverMessage = message;
    this.language = language;
    this.requestId = requestId;
  }
}
export function setApiLanguage(value) {
  language = value === 'en' ? 'en' : 'vi';
}
export function resetApiSession() {
  epoch++;
  csrf = null;
  csrfRequest = null;
}
export function onSessionExpired(listener) {
  expired.add(listener);
  return () => expired.delete(listener);
}
async function request(path, options) {
  let response;
  try {
    response = await fetch('/api/v1' + path, {
      credentials: 'include',
      cache: 'no-store',
      redirect: 'error',
      ...options
    });
  } catch (error) {
    if (error.name === 'AbortError') throw error;
    throw new ApiError('NETWORK_ERROR');
  }
  let data;
  try {
    data = await response.json();
  } catch {
    throw new ApiError('PROTOCOL_ERROR');
  }
  if (!response.ok) {
    const error = new ApiError(data.code || 'INTERNAL_ERROR', { ...data, status: response.status });
    if (error.code === 'CSRF_INVALID') {
      csrf = null;
      csrfRequest = null;
    }
    if (response.status === 401 && error.code !== 'LOGIN_FAILED') {
      resetApiSession();
      expired.forEach((listener) => listener());
    }
    throw error;
  }
  return data;
}
async function token() {
  if (csrf) return csrf;
  if (!csrfRequest) {
    const started = epoch;
    csrfRequest = request('/auth/csrf', { method: 'GET', headers: { 'Accept-Language': language } })
      .then((result) => {
        if (started !== epoch) throw new ApiError('SESSION_CHANGED');
        if (!result.data?.token) throw new ApiError('PROTOCOL_ERROR');
        csrf = result.data.token;
        return csrf;
      })
      .finally(() => {
        if (started === epoch) csrfRequest = null;
      });
  }
  return csrfRequest;
}
async function execute(path, { method = 'GET', body, idempotencyKey, signal } = {}) {
  if (!path.startsWith('/') || path.startsWith('//') || path.includes('://'))
    throw new ApiError('INVALID_REQUEST');
  const started = epoch;
  const headers = { 'Accept-Language': language, Accept: 'application/json' };
  if (!['GET', 'HEAD'].includes(method)) headers['X-CSRF-TOKEN'] = await token();
  if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
  if (started !== epoch) throw new ApiError('SESSION_CHANGED');
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
  const result = await request(path, {
    method,
    headers,
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    signal
  });
  if (started !== epoch) throw new ApiError('SESSION_CHANGED');
  return result;
}
export async function apiRequest(path, options = {}) {
  const controller = new AbortController();
  const started = epoch;
  let timer;
  const aborted = () => controller.abort();
  if (options.signal?.aborted) controller.abort();
  options.signal?.addEventListener('abort', aborted, { once: true });
  try {
    return await Promise.race([
      execute(path, { ...options, signal: controller.signal }),
      new Promise((_, reject) => {
        timer = setTimeout(() => {
          controller.abort();
          if (started === epoch) csrfRequest = null;
          reject(new ApiError('REQUEST_TIMEOUT'));
        }, options.timeoutMs ?? 15000);
      })
    ]);
  } finally {
    clearTimeout(timer);
    options.signal?.removeEventListener('abort', aborted);
  }
}

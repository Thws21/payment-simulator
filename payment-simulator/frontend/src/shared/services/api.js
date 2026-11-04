export async function request(path, { token, method = "GET", body, key, signal } = {}) {
  const controller = new AbortController();
  const abort = () => controller.abort();
  signal?.addEventListener("abort", abort, { once: true });
  if (signal?.aborted) controller.abort();
  const timeout = setTimeout(abort, 15000);
  try {
    const headers = { Accept: "application/json" };
    if (token) headers.Authorization = `Bearer ${token}`;
    if (body !== undefined) headers["Content-Type"] = "application/json";
    if (key) headers["Idempotency-Key"] = key;
    const response = await fetch(`/api/v1${path}`, {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal,
    });
    const data = await response.json();
    if (!response.ok) {
      const error = new Error(data.message || "Yêu cầu không thành công.");
      error.status = response.status;
      error.code = data.errorCode;
      throw error;
    }
    return data;
  } finally {
    clearTimeout(timeout);
    signal?.removeEventListener("abort", abort);
  }
}

export function errorMessage(error) {
  return error.name === "AbortError"
    ? "Hết thời gian chờ. Giữ yêu cầu đã lưu và tra cứu; không tự gửi lại."
    : `${error.message}${error.code ? ` (${error.code})` : ""}`;
}

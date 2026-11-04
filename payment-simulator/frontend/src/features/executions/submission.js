// Một lần gọi là một ý định đã xác nhận. Khôi phục chỉ dùng GET, không gọi lại hàm này.
export async function submit(command, key, call, path = "/executions") {
  if (!key || !command || typeof call !== "function") throw new Error("Thiếu tham chiếu yêu cầu.");
  const result = await call(path, { method: "POST", key, body: command });
  if (typeof result?.executionId !== "string" || !result.executionId) throw new Error("Chưa xác định tham chiếu tiếp nhận. Hãy tra cứu cùng khóa.");
  return { executionId: result.executionId };
}

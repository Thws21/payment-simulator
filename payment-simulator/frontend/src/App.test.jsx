import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import App from "./App";
import { SessionProvider } from "./shared/auth/SessionContext";

let server;
const body = { environment: "MOCK", transactionType: "RETAIL", sourceProfileId: "profile",
  terminalId: "terminal", amountMinor: "500000", currency: "VND", sourceInputMethod: "MANUAL", note: null };
const storageKey = "acq-retail-pending:tester-id";
const reply = (data, status = 200) => ({ ok: status < 400, status, json: async () => data });

beforeEach(() => {
  localStorage.clear();
  server = { executions: [], creates: [], mode: "approved", resolveStatus: 404, role: "TESTER" };
  vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
    const input = options.body ? JSON.parse(options.body) : null;
    if (url.endsWith("/auth/login")) return reply({ accessToken: "test-only", user: { id: "tester-id", username: "tester", role: server.role } });
    if (url.includes("/master-data/profiles")) return reply([{ id: "profile", displayName: "Nguồn thử", maskedIdentifier: "****1111" }]);
    if (url.includes("/master-data/terminals")) return reply([{ id: "terminal", name: "POS thử", merchantName: "Cửa hàng thử" }]);
    if (url.endsWith("/executions/close-submission")) {
      server.resolveStatus = 410;
      return reply({ status: "CLOSED_WITHOUT_EXECUTION" });
    }
    if (url.endsWith("/executions/resolve")) return reply({
      errorCode: server.resolveStatus === 410 ? "SUBMISSION_CLOSED" : "SUBMISSION_NOT_FOUND_YET", message: "Kết quả tra cứu",
    }, server.resolveStatus);
    if (url.endsWith("/executions") && options.method === "POST") {
      server.creates.push({ key: options.headers["Idempotency-Key"], body: input });
      const execution = {
        executionId: `tx-${server.creates.length}`, deliveryStatus: server.mode === "waiting" ? "WAITING_RESPONSE" : "RESPONSE_RECEIVED",
        businessOutcome: server.mode === "waiting" ? "UNKNOWN" : "APPROVED", reviewStatus: "NONE", responseCode: "00",
        requestSnapshot: { amount: { minor: input.amountMinor }, configuration: { connector: "MOCK_JSON" } }, timeline: [],
      };
      server.executions.push(execution); return reply(execution, 202);
    }
    if (url.includes("/executions?")) return reply({ content: server.executions, totalPages: 1, totalElements: server.executions.length });
    const id = url.split("/").at(-1);
    const execution = server.executions.find((value) => value.executionId === id);
    if (execution) return reply(execution);
    throw new Error(`API ngoài kịch bản test: ${url}`);
  }));
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
async function open(path = "/pos/retail") {
  render(<MemoryRouter initialEntries={[path]}><SessionProvider><App /></SessionProvider></MemoryRouter>);
  const user = userEvent.setup();
  await user.type(screen.getByLabelText("Mật khẩu"), "UiTestOnly123!");
  await user.click(screen.getByRole("button", { name: "Đăng nhập", exact: true }));
  return user;
}
async function send(user, button = "Xem lại và xác nhận →") {
  const prepare = await screen.findByRole("button", { name: button, exact: true });
  await waitFor(() => expect(prepare.disabled).toBe(false));
  await user.click(prepare);
  await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
}
describe("Luồng một app với các module route", () => {
  it("tạo được hai giao dịch liên tiếp với hai khóa riêng", async () => {
    const user = await open();
    await send(user);
    await send(user, "Tạo giao dịch mới →");
    await waitFor(() => expect(server.creates).toHaveLength(2));
    expect(server.creates[0].key).not.toBe(server.creates[1].key);
    expect(server.creates[1].body).toEqual(body);
  });
  it("pending chưa có ID: 404 giữ khóa, khép backend rồi mới mở form", async () => {
    localStorage.setItem(storageKey, JSON.stringify({ key: "old-key", body, executionId: null, completed: false }));
    const user = await open();
    const close = await screen.findByRole("button", { name: "Khép yêu cầu và mở form" });
    expect(screen.getByRole("button", { name: "Xem lại và xác nhận →" }).disabled).toBe(true);
    expect(server.creates).toHaveLength(0);
    await user.click(close);
    await waitFor(() => expect(localStorage.getItem(storageKey)).toBeNull());
    await send(user);
    await waitFor(() => expect(server.creates).toHaveLength(1));
    expect(server.creates[0].key).not.toBe("old-key");
  });
  it("410 đã khép khóa tự giải phóng pending cũ", async () => {
    server.resolveStatus = 410;
    localStorage.setItem(storageKey, JSON.stringify({ key: "closed-key", body, executionId: null }));
    await open();
    await waitFor(() => expect(localStorage.getItem(storageKey)).toBeNull());
    await waitFor(() => expect(screen.getByRole("button", { name: "Xem lại và xác nhận →" }).disabled).toBe(false));
    expect(server.creates).toHaveLength(0);
  });
  it("đổi POS sang Mobile vẫn theo dõi cùng pending và không gửi thêm", async () => {
    server.mode = "waiting";
    const user = await open();
    await send(user);
    await waitFor(() => expect(server.creates).toHaveLength(1));
    const key = server.creates[0].key;
    await user.click(screen.getByRole("link", { name: "Mobile", exact: true }));
    await user.click(await screen.findByRole("link", { name: "Retail nhập tay →" }));
    await screen.findByText(key);
    expect(screen.getByRole("button", { name: "Xem lại và xác nhận →" }).disabled).toBe(true);
    expect(server.creates).toHaveLength(1);
  });
  it("TESTER không mở được trang Admin", async () => {
    await open("/admin");
    await screen.findByRole("heading", { name: "Không đủ quyền" });
    expect(server.creates).toHaveLength(0);
  });
});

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
// Mỗi lần decode HTTP tạo snapshot mới; tránh fixture server sửa ngầm bản đọc đã giao cho client.
const reply = (data, status = 200) => ({ ok: status < 400, status, json: async () => JSON.parse(JSON.stringify(data)) });

beforeEach(() => {
  localStorage.clear();
  server = { executions: [], creates: [], prepares: [], reversals: [], cashWrites: [], mode: "approved", resolveStatus: 404, role: "TESTER" };
  vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
    const input = options.body ? JSON.parse(options.body) : null;
    if (url.endsWith("/auth/login")) return reply({ accessToken: "test-only", user: { id: "tester-id", username: "tester", role: server.role } });
    if (url.includes("/catalog?")) return reply({ environment: "MOCK", mode: "TCP_LAB", notice: "Nguồn thử nội bộ", currencies: [{ code: "VND", minorUnits: 0 }],
      terminals: [{ id: "terminal", name: "POS thử", terminalType: "POS", merchantName: "Cửa hàng thử" }, { id: "atm-terminal", name: "ATM thử", terminalType: "ATM" }],
      cards: [{ id: "profile", displayName: "Nguồn thử", maskedIdentifier: "****0014" }],
      capabilities: ["RETAIL", "BALANCE_INQUIRY"].map(transactionType => ({ transactionType, terminalType: "POS", available: true,
        terminalIds: ["terminal", "atm-terminal"], cardIds: ["profile"], currency: "VND", sourceMode: "MAGSTRIPE_FIXTURE", securityMode: "NO_PIN_NO_MAC_LAB" })) });
    if (url.includes("/master-data/profiles")) return reply([{ id: "profile", displayName: "Nguồn thử", maskedIdentifier: "****1111" }]);
    if (url.includes("/master-data/terminals")) return reply([{ id: "terminal", name: "POS thử", terminalType: "POS", merchantName: "Cửa hàng thử" }, { id: "atm-terminal", name: "ATM thử", terminalType: "ATM" }]);
    if (url.includes("/master-data/card-options")) return reply({
      scenarioControl: "SIMULATOR_GO",
      captureModes: [
        { code: "MANUAL_PAN", label: "Nhập số thẻ bằng tay", allowed: false, reason: "TCP lab chỉ hỗ trợ thẻ từ fixture" },
        { code: "MAGSTRIPE_FIXTURE", label: "Mô phỏng quẹt thẻ từ", allowed: true },
        { code: "ICC_FIXTURE", label: "Mô phỏng cắm thẻ chip", allowed: false, reason: "Chưa có EMV fixture" }],
      pinModes: [{ code: "NO_PIN", label: "Không nhập PIN (mock)", allowed: true },
        { code: "ONLINE_PIN", label: "Online PIN", allowed: false, reason: "Chưa có khóa thử" }],
      profiles: [{ id: "profile", displayName: "Nguồn thử", maskedIdentifier: "****0014", captureModes: ["MAGSTRIPE_FIXTURE"] }],
      notice: "Chỉ mô phỏng nguồn thẻ; chưa xác minh PIN thật.",
    });
    if (url.endsWith("/card-inputs")) {
      server.prepares.push(input);
      return reply({ cardInputId: `card-${server.prepares.length}`, maskedPan: "************0014",
        captureMode: input.captureMode, pinMode: "NO_PIN", expiresAt: new Date(Date.now() + 600000).toISOString() }, 201);
    }
    if (url.endsWith("/executions/close-submission")) {
      server.resolveStatus = 410;
      return reply({ status: "CLOSED_WITHOUT_EXECUTION" });
    }
    if (url.endsWith("/executions/resolve")) return reply({
      errorCode: server.resolveStatus === 410 ? "SUBMISSION_CLOSED" : "SUBMISSION_NOT_FOUND_YET", message: "Kết quả tra cứu",
    }, server.resolveStatus);
    if (url.includes("/submissions/")) return reply({ errorCode: server.resolveStatus === 410 ? "SUBMISSION_CLOSED" : "SUBMISSION_NOT_FOUND_YET", message: "Kết quả tra cứu" }, server.resolveStatus);
    if (url.endsWith("/cash-outcome")) {
      server.cashWrites.push(input);
      const execution = server.executions.find((item) => url.includes(item.executionId));
      execution.cashOutcome = input.cashOutcome;
      execution.version++;
      execution.actions.recordCashOutcome.allowed = false;
      execution.actions.requestReversal.allowed = input.cashOutcome === "NOT_DISPENSED";
      return reply({ ...execution });
    }
    if (url.endsWith("/reversals")) {
      server.reversals.push({ key: options.headers["Idempotency-Key"], body: input });
      const original = server.executions.find((item) => url.includes(item.executionId));
      const execution = { executionId: "reversal-1", version: 1, transactionType: "REVERSAL", originalExecutionId: original.executionId,
        deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: null, reversalOutcome: "ACKNOWLEDGED", requestSnapshot: original.requestSnapshot, timeline: [] };
      server.executions.push(execution); original.reversalExecutionId = execution.executionId;
      return reply(execution, 202);
    }
    if (url.endsWith("/executions") && options.method === "POST") {
      server.creates.push({ key: options.headers["Idempotency-Key"], body: input });
      const execution = {
        transactionType: input.transactionType,
        version: 1,
        executionId: `tx-${server.creates.length}`, deliveryStatus: server.mode === "waiting" ? "WAITING_RESPONSE" : "RESPONSE_RECEIVED",
        businessOutcome: server.mode === "waiting" ? "UNKNOWN" : "APPROVED", reviewStatus: "NONE", responseCode: "00",
        requestSnapshot: { amount: { minor: input.amountMinor }, configuration: { connector: "ACQ_ISO8583_LAB_V1" } }, timeline: [],
        ...(input.transactionType === "RETAIL" ? { actions: { requestReversal: { allowed: true } } } : {}),
        ...(input.transactionType === "CASH" ? { cashOutcome: "NOT_ATTEMPTED", actions: {
          recordCashOutcome: { allowed: true }, requestReversal: { allowed: false, reason: "Cần ghi nhận không trả tiền" } } } : {}),
        ...(input.transactionType === "BALANCE_INQUIRY" ? { balanceDataStatus: server.malformedBalance ? "INVALID" : "VALID",
          balanceObservations: server.malformedBalance ? [] : [{ balanceType: "AVAILABLE", currency: "VND", amountMinor: "2500000", observedAt: new Date().toISOString() }] } : {}),
      };
      server.executions.push(execution);
      if (server.loseCreateResponse) return reply({ message: "Gateway không nhận được phản hồi" }, 504);
      return reply(execution, 202);
    }
    if (url.includes("/executions?")) return reply({ content: server.executions, totalPages: 1, totalElements: server.executions.length });
    const id = url.split("/").at(-1);
    const execution = server.executions.find((value) => value.executionId === id);
    if (execution && server.expireNextRead) { server.expireNextRead = false; return reply({ errorCode: "UNAUTHORIZED", message: "Phiên hết hạn" }, 401); }
    if (execution) return reply(execution);
    throw new Error(`API ngoài kịch bản test: ${url}`);
  }));
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
// Các ca hồi quy đi qua POS và ATM thực tế.
async function open(path = "/pos/retail") {
  render(<MemoryRouter initialEntries={[path]}><SessionProvider><App /></SessionProvider></MemoryRouter>);
  const user = userEvent.setup();
  await user.type(screen.getByLabelText("Mật khẩu"), "UiTestOnly123!");
  await user.click(screen.getByRole("button", { name: "Đăng nhập", exact: true }));
  return user;
}
async function send(user, button = "Xem lại và xác nhận →") {
  const action = await screen.findByRole("button", { name: name => name === "Chuyển sang POS" || name === button });
  if (action.textContent === "Chuyển sang POS") {
    const next = screen.queryByRole("button", { name: "Chuẩn bị yêu cầu mới", exact: true });
    if (next) await user.click(next);
    const handoff = action;
    await waitFor(() => expect(handoff.disabled).toBe(false));
    await user.type(screen.getByLabelText("Số tiền (VND)"), "500000"); await user.click(handoff);
    await user.click(screen.getByRole("button", { name: "Quẹt thẻ", exact: true }));
    await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true })); return;
  }
  const prepare = await screen.findByRole("button", { name: button, exact: true });
  await waitFor(() => expect(prepare.disabled).toBe(false));
  await user.click(prepare);
  await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
}
describe("Luồng một app với các module route", () => {
  it.each(["/mobile", "/mobile/retail", "/mobile/balance", "/mobile/cash"])("removed route %s has no transaction form", path => {
    render(<MemoryRouter initialEntries={[path]}><SessionProvider><App /></SessionProvider></MemoryRouter>);
    expect(screen.getByRole("heading", { name: "Không tìm thấy trang" })).toBeTruthy();
    expect(server.creates).toHaveLength(0);
  });
  it("legacy POS cash opens ATM and filters mixed terminal results", async () => {
    await open("/pos/cash"); const terminal = await screen.findByLabelText("Terminal ATM");
    await waitFor(() => expect(terminal.options).toHaveLength(1));
    expect(terminal.value).toBe("atm-terminal");
  });
  it("POS balance requests only POS history and exposes no cash operation", async () => {
    await open("/pos/balance"); const terminal = await screen.findByLabelText("Terminal POS");
    expect([...terminal.options].some(option => option.textContent.includes("ATM"))).toBe(false);
    await waitFor(() => expect(fetch.mock.calls.some(([url]) => url.includes("transactionType=BALANCE_INQUIRY&terminalType=POS"))).toBe(true));
    expect(screen.queryByRole("link", { name: "Rút tiền", exact: true })).toBeNull();
    expect(screen.queryByRole("link", { name: "Mini Statement", exact: true })).toBeNull();
  });
  it("ATM without an eligible terminal explains the block and cannot prepare or send", async () => {
    const originalFetch = fetch;
    vi.stubGlobal("fetch", vi.fn((url, options) => url.includes("/master-data/terminals")
      ? Promise.resolve(reply([{ id: "terminal", name: "POS thử", terminalType: "POS" }])) : originalFetch(url, options)));
    await open("/atm/cash");
    await screen.findByText("Không có terminal ATM phù hợp.");
    expect(screen.getByRole("button", { name: "Xem lại yêu cầu", exact: true }).disabled).toBe(true);
    expect(server.prepares).toHaveLength(0); expect(server.creates).toHaveLength(0);
  });
  it("POS Retail reversal uses the saved original and requires confirmation", async () => {
    const user = await open(); await send(user);
    const reversal = await screen.findByRole("button", { name: "Yêu cầu Reversal", exact: true });
    await waitFor(() => expect(reversal.disabled).toBe(false)); await user.click(reversal);
    expect(server.reversals).toHaveLength(0);
    await user.dblClick(screen.getByRole("button", { name: "Xác nhận thao tác", exact: true }));
    await waitFor(() => expect(server.reversals).toHaveLength(1));
    expect(server.reversals[0].body.reversalReason).toBe("USER_REQUEST");
    expect(server.executions[0].businessOutcome).toBe("APPROVED");
  });

  it("ATM has only ATM terminals and a disabled Mini Statement flow; Mobile is gone", async () => {
    const user = await open("/atm/balance");
    const terminal = await screen.findByLabelText("Terminal ATM");
    expect([...terminal.options].every(option => option.textContent.includes("ATM"))).toBe(true);
    expect(screen.queryByRole("link", { name: "Mobile", exact: true })).toBeNull();
    await user.click(screen.getByRole("link", { name: "Mini Statement", exact: true }));
    expect(await screen.findByText("Chưa triển khai")).toBeTruthy();
    expect(server.creates).toHaveLength(0);
  });
  it("explicit logout removes the actor browser reference", async () => {
    localStorage.setItem(storageKey, JSON.stringify({ key: "logout-key", executionId: null }));
    const user = await open(); await screen.findByText("logout-key"); await user.click(screen.getByRole("button", { name: "Đăng xuất", exact: true }));
    expect(localStorage.getItem(storageKey)).toBeNull();
  });
  it("session expiry retains the reference for login and read-only recovery", async () => {
    server.expireNextRead = true; const user = await open(); await send(user);
    await screen.findByRole("button", { name: "Đăng nhập", exact: true }); const pending = JSON.parse(localStorage.getItem(storageKey));
    expect(pending.executionId).toBe("tx-1"); await user.type(screen.getByLabelText("Mật khẩu"), "UiTestOnly123!");
    await user.click(screen.getByRole("button", { name: "Đăng nhập", exact: true })); await screen.findByText("tx-1");
    expect(server.creates).toHaveLength(1); expect(JSON.parse(localStorage.getItem(storageKey)).key).toBe(pending.key);
  });
  it("Cash TCP chuẩn bị fixture theo nghiệp vụ và không gửi mockScenario kể cả Reversal", async () => {

    const user=await open("/atm/cash");
    const prepare=await screen.findByRole("button",{name:"Xem lại yêu cầu"});
    await waitFor(()=>expect(prepare.disabled).toBe(false));
    expect(screen.queryByLabelText("Kịch bản mock")).toBeNull();
    await user.click(prepare);await user.click(await screen.findByRole("button",{name:"Xác nhận gửi",exact:true}));
    await user.click(await screen.findByRole("button",{name:"Không trả tiền",exact:true}));
    await user.click(screen.getByRole("button",{name:"Xác nhận thao tác",exact:true}));
    await waitFor(()=>expect(screen.getByRole("button",{name:"Yêu cầu Reversal"}).disabled).toBe(false));
    await user.click(screen.getByRole("button",{name:"Yêu cầu Reversal"}));
    expect(screen.queryByLabelText("Kịch bản Reversal")).toBeNull();
    await user.click(screen.getByRole("button",{name:"Xác nhận thao tác",exact:true}));
    await waitFor(()=>expect(server.reversals).toHaveLength(1));
    expect(server.prepares[0].transactionType).toBe("CASH");expect(server.prepares[0].captureMode).toBe("MAGSTRIPE_FIXTURE");
    expect(server.creates[0].body.cardInputId).toBe("card-1");expect(server.creates[0].body).not.toHaveProperty("mockScenario");
    expect(server.reversals[0].body).not.toHaveProperty("mockScenario");
  });
  it("Balance TCP không gửi số tiền và dùng nguồn thẻ BALANCE_INQUIRY", async () => {
    const user=await open("/atm/balance");
    const prepare=await screen.findByRole("button",{name:"Xem lại yêu cầu"});await waitFor(()=>expect(prepare.disabled).toBe(false));
    await user.click(prepare);await user.click(await screen.findByRole("button",{name:"Xác nhận gửi",exact:true}));
    await waitFor(()=>expect(server.creates).toHaveLength(1));
    expect(server.prepares[0].transactionType).toBe("BALANCE_INQUIRY");
    expect(server.creates[0].body).not.toHaveProperty("amountMinor");expect(server.creates[0].body).not.toHaveProperty("mockScenario");
  });
  it("Cash phải xác nhận kết quả thiết bị trước khi cho Reversal; ACK giữ liên kết gốc", async () => {
    const user = await open("/atm/cash");
    const prepare = await screen.findByRole("button", { name: "Xem lại yêu cầu" });
    await waitFor(() => expect(prepare.disabled).toBe(false));
    await user.click(prepare);
    expect(server.creates).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
    const notDispensed = await screen.findByRole("button", { name: "Không trả tiền", exact: true });
    expect(server.cashWrites).toHaveLength(0);
    expect(screen.getByRole("button", { name: "Yêu cầu Reversal" }).disabled).toBe(true);
    await user.click(notDispensed);
    expect(server.cashWrites).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Xác nhận thao tác", exact: true }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Yêu cầu Reversal" }).disabled).toBe(false));
    await user.click(screen.getByRole("button", { name: "Yêu cầu Reversal" }));
    expect(server.reversals).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Xác nhận thao tác", exact: true }));
    await screen.findByText("Bản tin Reversal được xác nhận.", { exact: true });
    expect(server.reversals[0].body.reversalReason).toBe("CASH_NOT_DISPENSED");
    expect(server.executions[0].businessOutcome).toBe("APPROVED");
    expect(server.executions[0].cashOutcome).toBe("NOT_DISPENSED");
    expect(JSON.parse(localStorage.getItem(storageKey)).executionId).toBe("reversal-1");
    expect(JSON.parse(localStorage.getItem(storageKey)).body).toBeUndefined();
  });
  it("Balance không nhập số tiền; dữ liệu hỏng không hiển thị như số dư 0", async () => {
    const user = await open("/atm/balance");
    expect(screen.queryByLabelText(/Số tiền \(VND\)/)).toBeNull();
    server.malformedBalance = true;
    expect(screen.queryByLabelText("Kịch bản mock")).toBeNull();
    const prepare = screen.getByRole("button", { name: "Xem lại yêu cầu" });
    await waitFor(() => expect(prepare.disabled).toBe(false));
    await user.click(prepare);await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
    await screen.findByText("Không đọc được số dư.");
    expect(server.creates[0].body.amountMinor).toBeUndefined();
    expect(server.creates[0].body.transactionType).toBe("BALANCE_INQUIRY");
    expect(screen.queryByText(/Khả dụng:/)).toBeNull();
  });
  it("chặn số tiền ngoài phạm vi trước khi chuẩn bị thẻ và hiển thị terminal khi xác nhận", async () => {
    const user = await open();
    const amount = await screen.findByLabelText(/Số tiền \(VND\)/);
    const prepare = await screen.findByRole("button", { name: "Chuyển sang POS", exact: true });
    await waitFor(() => expect(prepare.disabled).toBe(false));
    for (const value of ["0", "1.5", "-1"]) {
      await user.clear(amount); await user.type(amount, value); await user.click(prepare);
      expect(server.prepares).toHaveLength(0); expect(server.creates).toHaveLength(0);
    }
    await user.clear(amount); await user.type(amount, "9999999999"); await user.click(prepare);
    expect(await screen.findByRole("button", { name: "Quẹt thẻ", exact: true })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Quẹt thẻ", exact: true }));
    expect(screen.getByText(/Terminal:.*Môi trường: MOCK/)).toBeTruthy();
    expect(server.creates).toHaveLength(0);
    await user.dblClick(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
    await waitFor(() => expect(server.creates).toHaveLength(1));
  });
  it("TCP lab gửi thẻ từ bằng reference", async () => {
    const user = await open(); await send(user);
    expect(server.prepares[0].captureMode).toBe("MAGSTRIPE_FIXTURE");
    expect(server.creates[0].body.cardInputId).toBe("card-1");
    expect(JSON.stringify(server.creates)).not.toContain("track2");
    expect(localStorage.getItem(storageKey)).not.toContain("999999");
  });
  it("tạo được hai giao dịch liên tiếp với hai khóa riêng", async () => {
    const user = await open();
    await send(user);
    await send(user, "Tạo giao dịch mới →");
    await waitFor(() => expect(server.creates).toHaveLength(2));
    expect(server.creates[0].key).not.toBe(server.creates[1].key);
    expect(server.creates[1].body).toEqual({ environment: "MOCK", transactionType: "RETAIL", terminalId: "terminal",
      cardInputId: "card-2", amountMinor: "500000", currency: "VND", note: null });
  });
  it("pending chưa có ID: 404 giữ khóa, khép backend rồi mới mở form", async () => {
    localStorage.setItem(storageKey, JSON.stringify({ key: "old-key", body, executionId: null, completed: false }));
    const user = await open();
    const close = await screen.findByRole("button", { name: "Khép yêu cầu và mở form" });
    expect(screen.getByRole("button", { name: "Chuyển sang POS" }).disabled).toBe(true);
    expect(server.creates).toHaveLength(0);
    await user.click(close);
    await waitFor(() => expect(localStorage.getItem(storageKey)).toBeNull());
    await send(user);
    await waitFor(() => expect(server.creates).toHaveLength(1));
    expect(server.creates[0].key).not.toBe("old-key");
  });
  it("mất phản hồi của giao dịch mới không hiển thị kết quả APPROVED của lần trước", async () => {
    const user = await open();
    await send(user);
    await screen.findByText("tx-1");
    await screen.findByRole("button", { name: "Bắt đầu giao dịch mới" });
    server.loseCreateResponse = true;
    await send(user, "Tạo giao dịch mới →");
    await screen.findByText(/Chưa xác định tiếp nhận/);
    expect(screen.queryByText("tx-1")).toBeNull();
    expect(screen.queryByText("Giao dịch được chấp nhận.")).toBeNull();
    const pending = JSON.parse(localStorage.getItem(storageKey));
    expect(pending.key).toBe(server.creates[1].key);
    expect(pending.executionId).toBeNull();
    expect(screen.getByRole("button", { name: "Chuyển sang POS" }).disabled).toBe(true);
  });
  it("410 đã khép khóa tự giải phóng pending cũ", async () => {
    server.resolveStatus = 410;
    localStorage.setItem(storageKey, JSON.stringify({ key: "closed-key", body, executionId: null }));
    await open();
    await waitFor(() => expect(localStorage.getItem(storageKey)).toBeNull());
    await waitFor(() => expect(screen.getByRole("button", { name: "Chuyển sang POS" }).disabled).toBe(false));
    expect(server.creates).toHaveLength(0);
  });
  it("đổi POS sang ATM vẫn theo dõi cùng pending và không gửi thêm", async () => {
    server.mode = "waiting";
    const user = await open("/pos/retail");
    await send(user);
    await waitFor(() => expect(server.creates).toHaveLength(1));
    const key = server.creates[0].key;
    await user.click(screen.getByRole("link", { name: "ATM", exact: true }));
    await user.click(await screen.findByRole("link", { name: "Rút tiền", exact: true }));
    await screen.findByText(key);
    expect(screen.getByRole("button", { name: "Xem lại yêu cầu" }).disabled).toBe(true);
    expect(server.creates).toHaveLength(1);
  });
  it("TESTER không mở được trang Admin", async () => {
    await open("/admin");
    await screen.findByRole("heading", { name: "Không đủ quyền" });
    expect(server.creates).toHaveLength(0);
  });
  it("POS chỉ gửi reference thẻ từ, không lưu dữ liệu thẻ", async () => {
    const user = await open(); await send(user);
    await waitFor(() => expect(server.creates).toHaveLength(1));
    expect(server.prepares[0].captureMode).toBe("MAGSTRIPE_FIXTURE");
    expect(server.creates[0].body.cardInputId).toBe("card-1");
    expect(localStorage.getItem(storageKey)).not.toContain("expiryYymm");
    expect(screen.queryByLabelText("Số thẻ thử")).toBeNull();
  });
  it("làm sạch dữ liệu nhạy cảm trong pending cũ nhưng giữ khóa để resolve", async () => {
    localStorage.setItem(storageKey, JSON.stringify({ key: "keep-this-key", body: { ...body,
      pan: "9999990000000014", track2: "sensitive-track", note: "sensitive-note" }, encryptedPinBlock: "sensitive-pin" }));
    await open();
    await screen.findByText("keep-this-key");
    const saved = localStorage.getItem(storageKey);
    expect(saved).toContain("keep-this-key");
    expect(saved).not.toContain("9999990000000014");
    expect(saved).not.toContain("sensitive-");
    expect(server.creates).toHaveLength(0);
  });
});

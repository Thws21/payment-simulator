import { beforeEach, afterEach, it, expect, vi } from "vitest";
import { render, screen, cleanup, waitFor, within, fireEvent } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import App from "../../App";
import { SessionProvider } from "../../shared/auth/SessionContext";
import PosFlow from "./PosFlow";

let posts;
const reply = (data, status = 200) => ({ ok: status < 400, status, json: async () => data });
export const posCatalog = { environment: "MOCK", mode: "TCP_LAB", notice: "Chỉ dùng thẻ thử", currencies: [{ code: "VND", minorUnits: 0 }],
  terminals: [{ id: "pos-1", name: "Quầy 01", terminalType: "POS", communicationCode: "TERM0001", merchantName: "Cửa hàng thử", merchantCommunicationCode: "MERCHANT0000001" }],
  cards: [{ id: "card-source", displayName: "Thẻ thử 01", maskedIdentifier: "****0014" }],
  capabilities: ["RETAIL", "BALANCE_INQUIRY"].map(transactionType => ({ transactionType, terminalType: "POS", available: true,
    terminalIds: ["pos-1"], cardIds: ["card-source"], currency: "VND", sourceMode: "MAGSTRIPE_FIXTURE", securityMode: "NO_PIN_NO_MAC_LAB", amountRequired: transactionType === "RETAIL" })) };
beforeEach(() => {
  localStorage.clear(); posts = [];
  vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
    if (url.endsWith("/auth/login")) return reply({ accessToken: "synthetic", user: { id: "actor", username: "tester", role: "TESTER" } });
    if (url.includes("/catalog?")) return reply(posCatalog);
    if (url.includes("/master-data/card-options")) return reply({ captureModes: [{ code: "MAGSTRIPE_FIXTURE", allowed: true }], pinModes: [{ code: "NO_PIN", allowed: true }], profiles: [{ id: "card-source", displayName: "Thẻ thử 01", maskedIdentifier: "****0014", captureModes: ["MAGSTRIPE_FIXTURE"] }] });
    if (url.includes("/master-data/profiles")) return reply(posCatalog.cards);
    if (url.includes("/master-data/terminals")) return reply(posCatalog.terminals);
    if (url.endsWith("/card-inputs")) return reply({ cardInputId: "opaque-card", maskedPan: "****0014", expiresAt: "2030-01-01T00:00:00Z" }, 201);
    if (url.endsWith("/executions") && options.method === "POST") { posts.push(JSON.parse(options.body)); return reply({ executionId: "tx-1" }, 202); }
    if (url.includes("/executions?")) return reply({ content: [], totalPages: 0, totalElements: 0 });
    if (url.endsWith("/executions/tx-1")) return reply({ executionId: "tx-1", version: 1, deliveryStatus: "WAITING_RESPONSE", businessOutcome: "UNKNOWN", timeline: [] });
    throw new Error(`Unexpected endpoint ${url}`);
  }));
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
async function open() {
  render(<MemoryRouter initialEntries={["/pos/retail"]}><SessionProvider><App /></SessionProvider></MemoryRouter>);
  const user = userEvent.setup(); await user.type(screen.getByLabelText("Mật khẩu"), "SyntheticOnly123!");
  await user.click(screen.getByRole("button", { name: "Đăng nhập", exact: true })); return user;
}
it("handoffAndSwipeDoNotSubmit", async () => {
  const user = await open(); const handoff = await screen.findByRole("button", { name: "Chuyển sang POS", exact: true });
  await user.type(screen.getByLabelText("Số tiền (VND)"), "125000"); await user.click(handoff);
  expect(posts).toHaveLength(0); await user.click(await screen.findByRole("button", { name: "Quẹt thẻ", exact: true }));
  expect(posts).toHaveLength(0); expect(screen.getByRole("button", { name: "Xác nhận gửi", exact: true })).toBeTruthy();
});
it("finalConfirmCallsOnce", async () => {
  const user = await open(); const handoff = await screen.findByRole("button", { name: "Chuyển sang POS", exact: true });
  await user.type(screen.getByLabelText("Số tiền (VND)"), "125000"); await user.click(handoff);
  await user.click(screen.getByRole("button", { name: "Quẹt thẻ", exact: true }));
  await user.dblClick(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
  await waitFor(() => expect(posts).toHaveLength(1)); expect(posts[0].amountMinor).toBe("125000");
  expect(posts[0].cardInputId).toBe("opaque-card");
});
it.each(["RETAIL", "BALANCE_INQUIRY"])("blocks the retired TEST_PROFILE contract for %s", async type => {
  const originalFetch = fetch;
  const preparations = [];
  vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
    if (url.includes("/catalog?")) return reply({ ...posCatalog, capabilities: posCatalog.capabilities.map(c => ({ ...c, sourceMode: "TEST_PROFILE" })) });
    if (url.endsWith("/card-inputs")) preparations.push(JSON.parse(options.body));
    return originalFetch(url, options);
  }));
  const user = await open();
  await screen.findByRole("button", { name: "Chuyển sang POS", exact: true });
  if (type === "BALANCE_INQUIRY") await user.selectOptions(screen.getByLabelText("Nghiệp vụ POS"), type);
  else await user.type(screen.getByLabelText("Số tiền (VND)"), "125000");
  expect(screen.getByRole("button", { name: "Chuyển sang POS", exact: true }).disabled).toBe(true);
  expect(preparations).toHaveLength(0);
  expect(posts).toHaveLength(0);
});
it.each(["0", "-1", "1.5", "1e5", "100abc"])("rejects invalid amount %s without handing off", async amount => {
  const onConfirm = vi.fn(); render(<PosFlow catalog={posCatalog} onConfirm={onConfirm} />); const user = userEvent.setup();
  await user.type(screen.getByLabelText("Số tiền (VND)"), amount); await user.click(screen.getByRole("button", { name: "Chuyển sang POS" }));
  expect(screen.getByRole("alert")).toBeTruthy(); expect(screen.queryByRole("button", { name: "Quẹt thẻ", exact: true })).toBeNull(); expect(onConfirm).not.toHaveBeenCalled();
});
it("Balance clears Retail amount and never submits an amount", async () => {
  const onConfirm = vi.fn(); render(<PosFlow catalog={posCatalog} onConfirm={onConfirm} />); const user = userEvent.setup();
  await user.type(screen.getByLabelText("Số tiền (VND)"), "12345"); await user.selectOptions(screen.getByLabelText("Nghiệp vụ POS"), "BALANCE_INQUIRY");
  expect(screen.queryByLabelText("Số tiền (VND)")).toBeNull(); await user.click(screen.getByRole("button", { name: "Chuyển sang POS" }));
  await user.click(screen.getByRole("button", { name: "Quẹt thẻ", exact: true })); await user.click(screen.getByRole("button", { name: "Xác nhận gửi", exact: true }));
  expect(onConfirm.mock.calls[0][0]).toEqual({ environment: "MOCK", transactionType: "BALANCE_INQUIRY", terminalId: "pos-1", sourceProfileId: "card-source" });
});
it("a drag swipe has the same confirmation-only behavior as the button", async () => {
  const onConfirm = vi.fn(); const { container } = render(<PosFlow catalog={posCatalog} onConfirm={onConfirm} />); const user = userEvent.setup();
  await user.type(screen.getByLabelText("Số tiền (VND)"), "500"); await user.click(screen.getByRole("button", { name: "Chuyển sang POS" }));
  fireEvent.drop(container.querySelector(".swipe-slot"), { dataTransfer: { getData: () => "card-source" } });
  expect(screen.getByRole("button", { name: "Xác nhận gửi", exact: true })).toBeTruthy(); expect(onConfirm).not.toHaveBeenCalled();
  await user.click(screen.getByRole("button", { name: "Hủy trước khi gửi" })); expect(document.activeElement).toBe(screen.getByRole("button", { name: "Chuyển sang POS" }));
});
it("required PIN remains blocked without collecting a prototype PIN", () => {
  const catalog = { ...posCatalog, capabilities: posCatalog.capabilities.map(c => ({ ...c, securityMode: "ONLINE_PIN" })) };
  render(<PosFlow catalog={catalog} onConfirm={vi.fn()} />);
  expect(screen.getByText(/Không nhập PIN thật/)).toBeTruthy(); expect(screen.getByRole("button", { name: "Chuyển sang POS" }).disabled).toBe(true);
  expect(document.querySelector('input[type="password"]')).toBeNull();
});
it("keyboard keypad edits only amount and final confirmation receives focus", async () => {
  const onConfirm = vi.fn(); render(<PosFlow catalog={posCatalog} onConfirm={onConfirm} />); const user = userEvent.setup();
  await user.click(screen.getByText("Bàn phím số tiền")); const keypad = screen.getByRole("group", { name: "Bàn phím số tiền" });
  await user.click(within(keypad).getByRole("button", { name: "5", exact: true })); await user.click(within(keypad).getByRole("button", { name: "0", exact: true }));
  expect(screen.getByLabelText("Số tiền (VND)").value).toBe("50"); await user.click(screen.getByRole("button", { name: "Chuyển sang POS" }));
  const swipe = screen.getByRole("button", { name: "Quẹt thẻ", exact: true }); swipe.focus(); await user.keyboard("{Enter}");
  expect(document.activeElement).toBe(screen.getByRole("button", { name: "Xác nhận gửi", exact: true })); expect(onConfirm).not.toHaveBeenCalled();
});

it("historical JSON execution has no request-controlled reversal scenario", async () => {
  const { default: ExecutionActions } = await import("../transaction/ExecutionActions");
  const reverse = vi.fn(); const user = userEvent.setup();
  render(<ExecutionActions detail={{ executionId: "old-json", transactionType: "RETAIL", requestSnapshot: { configuration: { connector: "MOCK_JSON" } }, actions: { requestReversal: { allowed: true } } }} onReversal={reverse} canReverse />);
  await user.click(screen.getByRole("button", { name: "Yêu cầu Reversal" }));
  expect(screen.queryByLabelText("Kịch bản Reversal")).toBeNull();
  await user.click(screen.getByRole("button", { name: "Xác nhận thao tác" }));
  expect(reverse).toHaveBeenCalledWith("old-json", "USER_REQUEST");
});

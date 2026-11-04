import { afterEach, it, expect, vi } from "vitest";
import { render, screen, cleanup, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import ExecutionDetail from "../transaction/ExecutionDetail";

const detail = { executionId: "receipt-tx", transactionType: "RETAIL", environment: "MOCK", version: 5,
  deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED", responseCode: "D0", acceptedAt: "2026-11-04T03:00:00Z", timeline: [],
  requestSnapshot: { merchant: { name: "Cửa hàng đã lưu" }, terminal: { communicationCode: "TERM0001" }, source: { maskedIdentifier: "****0014" }, amount: { minor: "125000", currency: "VND", minorUnits: 0 } } };
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
it("prints the saved approval together with its current conflict review warning", async () => {
  render(<ExecutionDetail detail={{ ...detail, reviewStatus: "REQUIRED" }} />);
  await userEvent.setup().click(screen.getByRole("button", { name: "Xem biên lai", exact: true }));
  const receipt = screen.getByRole("article", { name: "Biên lai mua hàng" });
  expect(within(receipt).getByText("Thanh toán thành công")).toBeTruthy();
  expect(within(receipt).getByText(/Cần kiểm tra giao dịch/)).toBeTruthy();
});
it("previews and prints the saved snapshot without submitting a transaction", async () => {
  const print = vi.fn(), fetch = vi.fn(); vi.stubGlobal("print", print); vi.stubGlobal("fetch", fetch);
  render(<ExecutionDetail detail={detail} />); const user = userEvent.setup();
  const button = screen.queryByRole("button", { name: "Xem biên lai", exact: true }); expect(button).not.toBeNull(); await user.click(button);
  const receipt = screen.getByRole("article", { name: "Biên lai mua hàng" });
  expect(within(receipt).getByText("125.000 ₫")).toBeTruthy(); expect(within(receipt).getByText("TERM0001")).toBeTruthy();
  await user.click(within(receipt).getByRole("button", { name: "In biên lai", exact: true })); expect(print).toHaveBeenCalledTimes(1); expect(fetch).not.toHaveBeenCalled();
});

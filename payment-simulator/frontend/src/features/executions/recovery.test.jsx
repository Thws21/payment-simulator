import { beforeEach, afterEach, it, expect, vi } from "vitest";
import { renderHook, act, waitFor, cleanup } from "@testing-library/react";
import { useRetail } from "../retail/useRetail";
import { useExecution } from "./useExecution";

const session = vi.hoisted(() => ({ user: { id: "actor-a" }, call: null }));
vi.mock("../../shared/auth/SessionContext", () => ({ useSession: () => session }));
const storageKey = "acq-retail-pending:actor-a";
const command = { environment: "MOCK", transactionType: "RETAIL", terminalId: "pos", cardInputId: "opaque", amountMinor: "125000", currency: "VND" };
beforeEach(() => { localStorage.clear(); session.user = { id: "actor-a" }; });
afterEach(() => { cleanup(); vi.useRealTimers(); });
it("a missing saved execution is reconciled by key and only an explicit backend close unlocks the form", async () => {
  localStorage.setItem(storageKey, JSON.stringify({ key: "old-key", executionId: "old-tx", completed: true }));
  const financialPosts = [], closes = [];
  session.call = async (path, options = {}) => {
    if (path === "/executions/old-tx") throw Object.assign(new Error("missing"), { status: 404, code: "EXECUTION_NOT_FOUND" });
    if (path === "/submissions/old-key") throw Object.assign(new Error("not found yet"), { status: 404, code: "SUBMISSION_NOT_FOUND_YET" });
    if (path === "/executions/close-submission") { closes.push(options.key); return { status: "CLOSED_WITHOUT_EXECUTION" }; }
    if (options.method === "POST") financialPosts.push(path);
    throw new Error(`Unexpected request ${path}`);
  };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false }));
  await waitFor(() => expect(result.current.readStale).toBe(true));
  await act(async () => { await result.current.resolve(); });
  expect(result.current.pending).toMatchObject({ key: "old-key", executionId: null, completed: false, lookupNotFound: true });
  expect(result.current.canCreate).toBe(false); expect(closes).toHaveLength(0); expect(financialPosts).toHaveLength(0);
  await act(async () => { await result.current.closeSubmission(); });
  expect(closes).toEqual(["old-key"]); expect(result.current.canCreate).toBe(true); expect(financialPosts).toHaveLength(0);
});
it("lostPostThenResolve404DoesNotResubmit", async () => {
  let posts = 0, reads = 0;
  session.call = async (path, options = {}) => {
    if (path === "/executions" && options.method === "POST") { posts++; throw Object.assign(new Error("lost response"), { status: 504 }); }
    if (path.startsWith("/submissions/") && !options.method) { reads++; throw Object.assign(new Error("not visible yet"), { status: 404, code: "SUBMISSION_NOT_FOUND_YET" }); }
    throw new Error(`Unexpected operation ${path}`);
  };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false }));
  await act(async () => { await result.current.send(command); });
  const key = JSON.parse(localStorage.getItem(storageKey)).key;
  await waitFor(() => expect(reads).toBeGreaterThan(0));
  await act(async () => { await result.current.resolve(); });
  expect(posts).toBe(1); expect(JSON.parse(localStorage.getItem(storageKey)).key).toBe(key); expect(result.current.canCreate).toBe(false);
});
it("staleRevisionIsIgnored", async () => {
  localStorage.setItem(storageKey, JSON.stringify({ key: "existing-key", body: command, executionId: "tx", completed: false }));
  let version = 5;
  session.call = async path => {
    if (path === "/executions/tx") return { executionId: "tx", transactionType: "RETAIL", version, deliveryStatus: version === 5 ? "RESPONSE_RECEIVED" : "WAITING_RESPONSE", businessOutcome: version === 5 ? "APPROVED" : "UNKNOWN", timeline: [] };
    throw new Error(`Unexpected read ${path}`);
  };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false }));
  await waitFor(() => expect(result.current.detail?.version).toBe(5));
  version = 3; await act(async () => { await result.current.refreshDetail(); });
  expect(result.current.detail.version).toBe(5); expect(result.current.detail.businessOutcome).toBe("APPROVED");
});
it("a successful same-revision read clears a stale-data warning", async () => {
  let fail = false;
  session.call = async () => { if (fail) throw new Error("network unavailable"); return { executionId: "tx", version: 5, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" }; };
  const { result } = renderHook(() => useExecution("tx")); await waitFor(() => expect(result.current.data?.version).toBe(5));
  fail = true; await act(async () => { await result.current.refresh().catch(() => {}); }); expect(result.current.error).not.toBe("");
  fail = false; await act(async () => { await result.current.refresh(); }); expect(result.current.error).toBe("");
});
it("a manual read completing after unmount cannot publish an update", async () => {
  let release; let manual = false;
  const onUpdate = vi.fn();
  session.call = async () => manual ? new Promise(resolve => { release = resolve; }) : { executionId: "tx", version: 1, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" };
  const { result, unmount } = renderHook(() => useExecution("tx", { onUpdate })); await waitFor(() => expect(onUpdate).toHaveBeenCalledTimes(1));
  manual = true; let reading; act(() => { reading = result.current.refresh(); }); unmount();
  await act(async () => { release({ executionId: "tx", version: 2, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" }); await reading; });
  expect(onUpdate).toHaveBeenCalledTimes(1);
});
it("polling uses bounded read-only backoff and stops on unmount", async () => {
  vi.useFakeTimers(); let reads = 0; session.call = async (path, options) => { expect(path).toBe("/executions/tx"); expect(options?.method).toBeUndefined(); reads++; throw new Error("offline"); };
  const { unmount } = renderHook(() => useExecution("tx")); await act(async () => {}); expect(reads).toBe(1);
  await act(async () => { await vi.advanceTimersByTimeAsync(3999); }); expect(reads).toBe(1);
  await act(async () => { await vi.advanceTimersByTimeAsync(1); }); expect(reads).toBe(2);
  await act(async () => { await vi.advanceTimersByTimeAsync(8000); }); expect(reads).toBe(3);
  await act(async () => { await vi.advanceTimersByTimeAsync(10000); }); expect(reads).toBe(4);
  unmount(); await vi.advanceTimersByTimeAsync(30000); expect(reads).toBe(4);
});
it("timeout keeps polling every two seconds for a late response", async () => {
  vi.useFakeTimers(); let reads = 0;
  session.call = async () => ({ executionId: "tx", version: ++reads, deliveryStatus: reads === 1 ? "TIMED_OUT" : "RESPONSE_RECEIVED",
    businessOutcome: reads === 1 ? "UNKNOWN" : "APPROVED", timedOutAt: "2026-11-04T03:00:00Z", ...(reads > 1 ? { lateResponseReceivedAt: "2026-11-04T03:00:02Z" } : {}) });
  const { result } = renderHook(() => useExecution("tx")); await act(async () => {}); expect(result.current.data.deliveryStatus).toBe("TIMED_OUT");
  await act(async () => { await vi.advanceTimersByTimeAsync(2000); }); expect(reads).toBe(2);
  expect(result.current.data.businessOutcome).toBe("APPROVED"); expect(result.current.data.timedOutAt).toBe("2026-11-04T03:00:00Z");
});
it("storage failure blocks the financial POST", async () => {
  let posts = 0; session.call = async () => { posts++; return { executionId: "unexpected" }; };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false }));
  const storage = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => { throw new Error("storage unavailable"); });
  try { await act(async () => { await result.current.send(command); }); expect(posts).toBe(0); expect(result.current.message).toContain("storage unavailable"); }
  finally { storage.mockRestore(); }
});
it("reload sanitizes a legacy command and resolves only the actor reference", async () => {
  localStorage.setItem(storageKey, JSON.stringify({ key: "recover-me", body: { ...command, pan: "sensitive-pan", balance: "sensitive-balance" } }));
  session.call = async path => {
    if (path === "/submissions/recover-me") return { executionId: "tx" };
    if (path === "/executions/tx") return { executionId: "tx", version: 1, deliveryStatus: "WAITING_RESPONSE", businessOutcome: "UNKNOWN" };
    throw new Error(`Unexpected operation ${path}`);
  };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false })); await waitFor(() => expect(result.current.pending?.executionId).toBe("tx"));
  expect(localStorage.getItem(storageKey)).not.toContain("sensitive"); expect(JSON.parse(localStorage.getItem(storageKey)).body).toBeUndefined();
  session.user = { id: "actor-b" }; cleanup();
  const other = renderHook(() => useRetail("RETAIL", { loadCatalog: false })); expect(other.result.current.pending).toBeNull(); expect(other.result.current.detail).toBeNull();
});
it("a POST settling after explicit reference removal cannot recreate it", async () => {
  let release;
  session.call = async (path, options) => {
    if (path === "/executions" && options?.method === "POST") return new Promise(resolve => { release = resolve; });
    if (path === "/executions/tx") return { executionId: "tx", version: 1, deliveryStatus: "WAITING_RESPONSE", businessOutcome: "UNKNOWN" };
    throw new Error(`Unexpected operation ${path}`);
  };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false })); let posting;
  act(() => { posting = result.current.send(command); }); expect(localStorage.getItem(storageKey)).not.toBeNull();
  localStorage.removeItem(storageKey);
  await act(async () => { release({ executionId: "tx" }); await posting; }); expect(localStorage.getItem(storageKey)).toBeNull();
});
it("202 carries only an acceptance reference, never business approval", async () => {
  session.call = async (path, options) => options?.method === "POST" ? { executionId: "tx", businessOutcome: "APPROVED", version: 99 }
    : { executionId: "tx", version: 1, deliveryStatus: "WAITING_RESPONSE", businessOutcome: "UNKNOWN" };
  const { result } = renderHook(() => useRetail("RETAIL", { loadCatalog: false }));
  await act(async () => { await result.current.send(command); }); await waitFor(() => expect(result.current.detail?.version).toBe(1));
  expect(result.current.detail.businessOutcome).toBe("UNKNOWN"); expect(result.current.canCreate).toBe(false);
});
it("returning to an execution cannot accept a read from its previous visit", async () => {
  let aReads = 0, releaseOld, releaseCurrent;
  session.call = async path => {
    if (path === "/executions/b") return { executionId: "b", version: 1, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" };
    if (++aReads === 1) return { executionId: "a", version: 5, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" };
    if (aReads === 2) return new Promise(resolve => { releaseOld = resolve; });
    return new Promise(resolve => { releaseCurrent = resolve; });
  };
  const { result, rerender } = renderHook(({ id }) => useExecution(id), { initialProps: { id: "a" } });
  await waitFor(() => expect(result.current.data?.version).toBe(5)); let oldRead; act(() => { oldRead = result.current.refresh(); });
  rerender({ id: "b" }); await waitFor(() => expect(result.current.data?.executionId).toBe("b")); rerender({ id: "a" });
  await act(async () => { releaseOld({ executionId: "a", version: 6, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "DECLINED" }); await oldRead; });
  expect(result.current.data).toBeNull();
  await act(async () => { releaseCurrent({ executionId: "a", version: 7, deliveryStatus: "RESPONSE_RECEIVED", businessOutcome: "APPROVED" }); });
  expect(result.current.data.version).toBe(7);
});

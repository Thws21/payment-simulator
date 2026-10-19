"use strict";
const $ = (id) => document.getElementById(id);
let token = null,
  user = null,
  profiles = [],
  terminals = [],
  pending = null,
  draft = null;
let selected = null,
  page = 0,
  totalPages = 0,
  timer = null,
  busy = false;
const finished = new Set([
  "RESPONSE_RECEIVED",
  "FAILED_NOT_SENT",
  "TIMED_OUT",
  "SENT_UNKNOWN",
]);
function message(text = "") {
  $("message").textContent = text;
  $("message").hidden = !text;
}
function storageKey() {
  return `acq-retail-pending:${user.id}`;
}
function savePending(value) {
  // Lưu bền vững trước khi gửi; không lưu token hoặc mật khẩu.
  localStorage.setItem(storageKey(), JSON.stringify(value));
  pending = value;
  renderPending();
}
function renderPending() {
  $("pending-panel").hidden = !pending;
  const canStartNew = !pending || pending.completed || pending.rejected;
  $("prepare").disabled = !canStartNew || busy;
  $("prepare").textContent = pending && canStartNew
    ? "Tạo giao dịch mới →"
    : "Xem lại và xác nhận →";
  $("close-submission").hidden = !pending || Boolean(pending.executionId) || !pending.lookupNotFound;
  $("close-submission").disabled = busy;
  $("resolve").disabled = busy;
  if (!pending) return;
  $("pending-key").textContent = pending.key;
  $("pending-description").textContent = pending.completed
    ? "Đã nhận trạng thái xử lý. Bạn có thể tạo giao dịch mới bằng nút bên form; giao dịch cũ vẫn được lưu trong lịch sử. Nếu kết quả là UNKNOWN, hãy kiểm tra giao dịch cũ trước khi thử lại cùng nghiệp vụ."
    : pending.rejected
      ? "Backend đã từ chối dữ liệu yêu cầu. Sửa thông tin rồi chọn Tạo giao dịch mới."
      : pending.executionId
        ? "Giao dịch đang được xử lý. Dùng tra cứu để đọc trạng thái trước khi tạo giao dịch tiếp theo."
        : "Yêu cầu đã được lưu. Tra cứu để xác định backend đã tiếp nhận hay chưa; không tự động gửi lại.";
  $("clear-pending").hidden = !pending.completed && !pending.rejected;
}
function clearPending() {
  // Chỉ bỏ yêu cầu đã kết thúc theo dõi hoặc bị từ chối rõ ràng; lịch sử vẫn ở backend.
  if (!pending || (!pending.completed && !pending.rejected)) return;
  localStorage.removeItem(storageKey());
  pending = null;
  draft = null;
  renderPending();
  message();
}
async function api(path, { method = "GET", body, key } = {}) {
  const headers = { Accept: "application/json" };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body) headers["Content-Type"] = "application/json";
  if (key) headers["Idempotency-Key"] = key;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 15000);
  try {
    const response = await fetch(`/api/v1${path}`, {
      method,
      headers,
      body: body ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });
    const data = await response.json();
    if (!response.ok) {
      if (response.status === 401 && token) logout();
      const error = new Error(
        `${data.message || "Yêu cầu không thành công"} (${data.errorCode || response.status})`,
      );
      error.status = response.status;
      error.code = data.errorCode;
      throw error;
    }
    return data;
  } finally {
    clearTimeout(timeout);
  }
}
function guarded(fn) {
  return async (event) => {
    try {
      await fn(event);
    } catch (e) {
      message(
        e.name === "AbortError"
          ? "Hết thời gian chờ HTTP. Kết quả giao dịch chưa xác định; dùng tra cứu, không tạo lại yêu cầu."
          : e.message,
      );
    }
  };
}
function logout() {
  clearTimeout(timer);
  token = null;
  user = null;
  pending = null;
  selected = null;
  $("workspace").hidden = true;
  $("login-panel").hidden = false;
  $("result").hidden = true;
}
function addPair(target, label, value) {
  const dt = document.createElement("dt"),
    dd = document.createElement("dd");
  dt.textContent = label;
  dd.textContent = value ?? "—";
  target.append(dt, dd);
}
function money(value) {
  return value ? `${BigInt(value).toLocaleString("vi-VN")} ₫` : "—";
}
function date(value) {
  return value ? new Date(value).toLocaleString("vi-VN") : "—";
}
function option(select, value, label) {
  const el = document.createElement("option");
  el.value = value;
  el.textContent = label;
  select.append(el);
}
$("login-form").addEventListener(
  "submit",
  guarded(async (event) => {
    event.preventDefault();
    const button = event.submitter;
    button.disabled = true;
    message();
    try {
      if (
        !/^(?=.*[A-Z])(?=.*[0-9])(?=.*[^A-Za-z0-9])[\x21-\x7E]{8,20}$/.test(
          $("password").value,
        )
      ) {
        throw new Error(
          "Mật khẩu cần 8–20 ký tự, có chữ hoa, chữ số và ký tự đặc biệt; không có dấu hoặc khoảng trắng.",
        );
      }
      const login = await api("/auth/login", {
        method: "POST",
        body: { username: $("username").value, password: $("password").value },
      });
      token = login.accessToken;
      user = login.user;
      $("password").value = "";
      page = 0;
      $("identity").textContent = `${user.username} · ${user.role}`;
      $("workspace").hidden = false;
      $("login-panel").hidden = true;
      $("profile").replaceChildren();
      $("terminal").replaceChildren();
      // Yêu cầu đang chờ được tách theo người dùng, kể cả khi đăng nhập lại.
      pending = JSON.parse(localStorage.getItem(storageKey()) || "null");
      renderPending();
      [profiles, terminals] = await Promise.all([
        api("/master-data/profiles?environment=MOCK"),
        api("/master-data/terminals?environment=MOCK&transactionType=RETAIL"),
      ]);
      profiles.forEach((p) =>
        option($("profile"), p.id, `${p.displayName} · ${p.maskedIdentifier}`),
      );
      terminals.forEach((t) =>
        option($("terminal"), t.id, `${t.name} · ${t.merchantName}`),
      );
      if (!profiles.length || !terminals.length)
        message("Chưa có hồ sơ/POS MOCK hoạt động.");
      await history();
      if (pending) await resolvePending();
    } finally {
      button.disabled = false;
    }
  }),
);
$("logout").onclick = logout;
$("retail-form").addEventListener(
  "submit",
  guarded(async (event) => {
    event.preventDefault();
    if (busy || (pending && !pending.completed && !pending.rejected)) return;
    const amount = $("amount").value;
    if (
      !/^[1-9][0-9]{0,18}$/.test(amount) ||
      BigInt(amount) > 9223372036854775807n
    )
      throw new Error("Số tiền phải là số nguyên dương trong giới hạn bigint.");
    // Người dùng chủ động bắt đầu giao dịch mới; khóa mới chỉ sinh khi xác nhận gửi.
    clearPending();
    draft = {
      environment: "MOCK",
      transactionType: "RETAIL",
      sourceProfileId: $("profile").value,
      terminalId: $("terminal").value,
      amountMinor: amount,
      currency: "VND",
      sourceInputMethod: "MANUAL",
      note: $("note").value.trim() || null,
    };
    const summary = $("summary");
    summary.replaceChildren();
    addPair(summary, "Hồ sơ thử", $("profile").selectedOptions[0].textContent);
    addPair(summary, "POS", $("terminal").selectedOptions[0].textContent);
    addPair(summary, "Số tiền", money(amount));
    addPair(summary, "Ghi chú", draft.note);
    $("confirmation").showModal();
  }),
);
$("cancel").onclick = () => $("confirmation").close();
$("send").onclick = guarded(async () => {
  if (busy || pending || !draft) return;
  busy = true;
  $("send").disabled = true;
  message();
  try {
    savePending({
      key: crypto.randomUUID(),
      body: draft,
      executionId: null,
      completed: false,
    });
    $("confirmation").close();
    // Chỉ một POST sau xác nhận. Mất kết nối thì dùng resolve chỉ đọc.
    const result = await api("/executions", {
      method: "POST",
      key: pending.key,
      body: pending.body,
    });
    if (!user) return;
    savePending({ ...pending, executionId: result.executionId });
    await showDetail(result.executionId);
    await history();
  } catch (error) {
    // Chỉ cho bắt đầu lại khi backend từ chối rõ ràng dữ liệu mới; 409 vẫn giữ khóa để tra cứu.
    if (user && pending && [400, 422].includes(error.status))
      savePending({ ...pending, rejected: true });
    throw error;
  } finally {
    busy = false;
    $("send").disabled = false;
    renderPending();
  }
});
async function resolvePending() {
  if (!pending) return;
  let id = pending.executionId;
  if (!id) {
    let response;
    try {
      response = await api("/executions/resolve", {
        method: "POST",
        key: pending.key,
      });
    } catch (error) {
      if (user && pending && error.status === 410 && error.code === "SUBMISSION_CLOSED") {
        // Backend có bản ghi chặn khóa vĩnh viễn, nên yêu cầu đến trễ cũng không tạo được execution.
        localStorage.removeItem(storageKey());
        pending = null;
        draft = null;
        renderPending();
        message("Yêu cầu cũ đã được backend khép. Bạn có thể tạo giao dịch mới.");
        return;
      }
      if (user && pending && error.code === "SUBMISSION_NOT_FOUND_YET") {
        savePending({ ...pending, lookupNotFound: true });
        message("Chưa tìm thấy giao dịch. Bạn có thể tra cứu tiếp hoặc chọn Khép yêu cầu và mở form để backend chặn khóa cũ trước khi tạo giao dịch mới.");
        return;
      }
      throw error;
    }
    if (!user) return;
    id = response.executionId;
    savePending({ ...pending, executionId: id });
  }
  await showDetail(id);
}
$("resolve").onclick = guarded(resolvePending);
$("close-submission").onclick = guarded(async () => {
  if (busy || !pending || pending.executionId || !pending.lookupNotFound) return;
  const key = pending.key;
  busy = true;
  renderPending();
  try {
    // Đây là thao tác khép khóa tại backend; không kết luận an toàn chỉ từ một lần 404.
    const result = await api("/executions/close-submission", { method: "POST", key });
    if (!user || pending?.key !== key) return;
    if (result.status === "EXECUTION_EXISTS") {
      savePending({ ...pending, executionId: result.executionId, lookupNotFound: false });
      await showDetail(result.executionId);
      message("Backend đã có giao dịch cho yêu cầu cũ. Đã mở giao dịch đó để theo dõi.");
    } else if (result.status === "CLOSED_WITHOUT_EXECUTION") {
      localStorage.removeItem(storageKey());
      pending = null;
      draft = null;
      renderPending();
      message("Backend đã khép khóa cũ và chặn yêu cầu đến trễ. Bạn có thể tạo giao dịch mới.");
      $("amount").focus();
    } else throw new Error("Backend chưa xác nhận khép yêu cầu. Tiếp tục tra cứu.");
  } finally {
    busy = false;
    renderPending();
  }
});
$("clear-pending").onclick = guarded(async () => {
  clearPending();
});
async function showDetail(id) {
  clearTimeout(timer);
  selected = id;
  const detail = await api(`/executions/${encodeURIComponent(id)}`);
  if (!token || selected !== id) return;
  $("empty").hidden = true;
  $("result").hidden = false;
  $("outcome").textContent =
    detail.businessOutcome === "APPROVED"
      ? "✓ Mock chấp nhận"
      : detail.businessOutcome;
  $("outcome").className =
    `outcome ${detail.businessOutcome === "APPROVED" ? "approved" : ""}`;
  $("details").replaceChildren();
  addPair($("details"), "Execution ID", detail.executionId);
  addPair(
    $("details"),
    "Trạng thái gửi / kết quả",
    `${detail.deliveryStatus} / ${detail.businessOutcome}`,
  );
  addPair(
    $("details"),
    "Số tiền",
    money(detail.requestSnapshot?.amount?.minor),
  );
  addPair($("details"), "Mã phản hồi", detail.responseCode);
  addPair($("details"), "Yêu cầu review", detail.reviewStatus);
  $("timeline").replaceChildren();
  for (const item of detail.timeline || []) {
    const li = document.createElement("li"),
      time = document.createElement("small");
    li.textContent = item.eventType;
    time.textContent = date(item.occurredAt);
    li.append(time);
    $("timeline").append(li);
  }
  const complete = finished.has(detail.deliveryStatus);
  if (pending?.executionId === id)
    savePending({ ...pending, completed: complete });
  if (!complete)
    timer = setTimeout(
      guarded(() => showDetail(id)),
      1000,
    );
  else await history();
}
$("refresh-detail").onclick = guarded(async () => {
  if (selected) await showDetail(selected);
});
async function history() {
  const data = await api(
    `/executions?environment=MOCK&transactionType=RETAIL&page=${page}&size=10`,
  );
  if (!token) return;
  totalPages = data.totalPages;
  $("history").replaceChildren();
  for (const row of data.content) {
    const tr = document.createElement("tr");
    for (const value of [
      date(row.acceptedAt),
      money(row.amountMinor),
      row.businessOutcome,
      row.deliveryStatus,
    ]) {
      const td = document.createElement("td");
      td.textContent = value;
      tr.append(td);
    }
    const td = document.createElement("td"),
      button = document.createElement("button");
    button.className = "secondary";
    button.textContent = "Xem →";
    button.onclick = guarded(() => showDetail(row.executionId));
    td.append(button);
    tr.append(td);
    $("history").append(tr);
  }
  if (!data.content.length) {
    const tr = document.createElement("tr"),
      td = document.createElement("td");
    td.colSpan = 5;
    td.textContent = "Chưa có giao dịch.";
    tr.append(td);
    $("history").append(tr);
  }
  $("page-label").textContent =
    `${data.totalElements} giao dịch · Trang ${page + 1}/${Math.max(1, totalPages)}`;
  $("previous").disabled = page === 0;
  $("next").disabled = page + 1 >= totalPages;
}
$("refresh-history").onclick = guarded(history);
$("previous").onclick = guarded(async () => {
  if (page > 0) {
    page--;
    await history();
  }
});
$("next").onclick = guarded(async () => {
  if (page + 1 < totalPages) {
    page++;
    await history();
  }
});

param(
    [string]$BaseUrl = "http://localhost:8080/api/v1",
    [string]$Username = "tester",
    [string]$Password = $env:ACQ_BOOTSTRAP_PASSWORD
)
$ErrorActionPreference = "Stop"
if (-not $Password) { throw "Hãy đặt ACQ_BOOTSTRAP_PASSWORD trước khi chạy demo." }

# Đăng nhập và lấy token, không ghi token hoặc mật khẩu ra màn hình.
$loginBody = @{username=$Username;password=$Password} | ConvertTo-Json
$login = Invoke-RestMethod -Method Post -Uri "$BaseUrl/auth/login" -ContentType "application/json" -Body $loginBody
$headers = @{Authorization="Bearer $($login.accessToken)"}
$profiles = Invoke-RestMethod -Uri "$BaseUrl/master-data/profiles?environment=MOCK" -Headers $headers
$terminals = Invoke-RestMethod -Uri "$BaseUrl/master-data/terminals?environment=MOCK&transactionType=RETAIL" -Headers $headers

# Sinh khóa một lần, dùng lại đúng nội dung để kiểm tra chống trùng.
$key = [guid]::NewGuid().ToString()
$headers["Idempotency-Key"] = $key
$body = @{
    environment="MOCK";transactionType="RETAIL"
    sourceProfileId=$profiles[0].id;terminalId=$terminals[0].id
    amountMinor="500000";currency="VND";sourceInputMethod="MANUAL"
} | ConvertTo-Json
$execution = Invoke-RestMethod -Method Post -Uri "$BaseUrl/executions" -Headers $headers -ContentType "application/json" -Body $body
$replayed = Invoke-RestMethod -Method Post -Uri "$BaseUrl/executions" -Headers $headers -ContentType "application/json" -Body $body
if ($execution.executionId -ne $replayed.executionId) { throw "Lỗi: cùng khóa tạo hai execution." }

# Sau khi có ID chỉ đọc trạng thái, không phát lại giao dịch.
$deadline = [DateTime]::UtcNow.AddSeconds(10)
do {
    $detail = Invoke-RestMethod -Uri "$BaseUrl/executions/$($execution.executionId)" -Headers $headers
    if ($detail.businessOutcome -eq "APPROVED") { break }
    Start-Sleep -Milliseconds 200
} while ([DateTime]::UtcNow -lt $deadline)
if ($detail.businessOutcome -ne "APPROVED") { throw "Mock chưa trả APPROVED trong thời gian demo." }
[pscustomobject]@{
    ExecutionId=$detail.executionId
    Environment=$detail.environment
    DeliveryStatus=$detail.deliveryStatus
    BusinessOutcome=$detail.businessOutcome
    SameExecutionOnReplay=($execution.executionId -eq $replayed.executionId)
    EventCount=$detail.timeline.Count
}

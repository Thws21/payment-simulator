param([string]$ReportPath)
$ErrorActionPreference = 'Stop'
$base = 'http://127.0.0.1:18081/api/v1'
$results = [Collections.Generic.List[object]]::new()
function Assert-True($value, [string]$message) { if (-not $value) { throw $message } }
function Api([string]$method, [string]$path, $body = $null, [string]$key = '') {
    $headers = @{ Authorization = "Bearer $script:token" }
    if ($key) { $headers['Idempotency-Key'] = $key }
    $params = @{ Uri = "$base$path"; Method = $method; Headers = $headers; ContentType = 'application/json' }
    if ($null -ne $body) { $params.Body = $body | ConvertTo-Json -Depth 12 -Compress }
    Invoke-RestMethod @params
}
function Expect-Conflict([scriptblock]$operation) {
    try { & $operation | Out-Null } catch {
        Assert-True ([int]$_.Exception.Response.StatusCode -eq 409) 'Cần trả HTTP 409'
        return
    }
    throw 'Thao tác phải bị chặn bằng HTTP 409'
}
function Wait-Finished([string]$id) {
    $deadline = [DateTime]::UtcNow.AddSeconds(20)
    do {
        $detail = Api GET "/executions/$id"
        if ($detail.deliveryStatus -in @('RESPONSE_RECEIVED','FAILED_NOT_SENT','TIMED_OUT','SENT_UNKNOWN')) { return $detail }
        Start-Sleep -Milliseconds 100
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "Execution chưa kết thúc trong cửa sổ kiểm tra: $id"
}
function Submit([string]$type, [string]$scenario) {
    $body = @{ environment = 'MOCK'; transactionType = $type; sourceProfileId = '20000000-0000-0000-0000-000000000101';
        terminalId = '40000000-0000-0000-0000-000000000002'; currency = 'VND'; mockScenario = $scenario }
    if ($type -eq 'CASH') { $body.amountMinor = '100000' }
    $key = [guid]::NewGuid().ToString()
    $created = Api POST '/executions' $body $key
    $same = Api POST '/executions' $body $key
    Assert-True ($same.executionId -eq $created.executionId) 'Replay không giữ execution gốc'
    Wait-Finished $created.executionId
}
function Record($detail, [string]$scenario) {
    $results.Add([pscustomobject][ordered]@{ scenario = $scenario; executionId = $detail.executionId; transactionType = $detail.transactionType;
        originalExecutionId = $detail.originalExecutionId; deliveryStatus = $detail.deliveryStatus; businessOutcome = $detail.businessOutcome;
        reversalOutcome = $detail.reversalOutcome; cashOutcome = $detail.cashOutcome; balanceDataStatus = $detail.balanceDataStatus;
        observationCount = @($detail.balanceObservations).Count; passed = $true })
}
$script:token = (Invoke-RestMethod -Uri "$base/auth/login" -Method Post -ContentType 'application/json' -Body '{"username":"tester","password":"AcceptanceOnly123!"}').accessToken
foreach ($scenario in @('APPROVED','DECLINED','UNKNOWN','TIMEOUT','LATE')) {
    $detail = Submit 'CASH' $scenario
    Assert-True ($detail.cashOutcome -eq 'NOT_ATTEMPTED') 'Cash không được tự ghi trả tiền'
    $expected = if ($scenario -in @('APPROVED','LATE')) { 'APPROVED' } elseif ($scenario -eq 'DECLINED') { 'DECLINED' } else { 'UNKNOWN' }
    Assert-True ($detail.businessOutcome -eq $expected) "Sai kết quả Cash $scenario"
    if ($scenario -ne 'APPROVED') {
        Assert-True (-not $detail.actions.recordCashOutcome.allowed) 'Không được mở trả tiền ở trạng thái không an toàn'
        Assert-True (-not $detail.actions.requestReversal.allowed) 'Không tự mở Reversal cho timeout/review'
    } else { $approvedCash = $detail }
    if ($scenario -eq 'LATE') { Assert-True ($detail.timedOutAt -and $detail.lateResponseReceivedAt) 'Mất dấu vết phản hồi muộn' }
    Record $detail "cash-$scenario"
}
$cashId = $approvedCash.executionId
$first = Api POST "/executions/$cashId/cash-outcome" @{ cashOutcome = 'NOT_DISPENSED' }
$same = Api POST "/executions/$cashId/cash-outcome" @{ cashOutcome = 'NOT_DISPENSED' }
Assert-True ($first.version -eq $same.version) 'Ghi cùng kết quả trả tiền phải không lặp tác dụng'
Expect-Conflict { Api POST "/executions/$cashId/cash-outcome" @{ cashOutcome = 'FULL_DISPENSED' } }
$request = Api POST "/executions/$cashId/reversals" @{ reversalReason = 'CASH_NOT_DISPENSED' } ([guid]::NewGuid().ToString())
$reversal = Wait-Finished $request.executionId
Assert-True ($reversal.reversalOutcome -eq 'ACKNOWLEDGED') 'Reversal Cash chưa ACK'
$original = Api GET "/executions/$cashId"
Assert-True ($original.businessOutcome -eq 'APPROVED' -and $original.cashOutcome -eq 'NOT_DISPENSED') 'Reversal làm mất kết quả gốc'
Record $reversal 'cash-not-dispensed-reversal'
$paid = Submit 'CASH' 'APPROVED'
$paid = Api POST "/executions/$($paid.executionId)/cash-outcome" @{ cashOutcome = 'FULL_DISPENSED' }
Assert-True (-not $paid.actions.requestReversal.allowed) 'Cash trả đủ không được đảo với policy hiện tại'
Record $paid 'cash-full-dispensed'
foreach ($scenario in @('APPROVED','ZERO_BALANCE','MALFORMED_BALANCE','OVERFLOW_BALANCE','DECLINED','UNKNOWN','TIMEOUT','LATE')) {
    $detail = Submit 'BALANCE_INQUIRY' $scenario
    $expected = if ($scenario -in @('APPROVED','ZERO_BALANCE','LATE')) { 'VALID' } elseif ($scenario -eq 'MALFORMED_BALANCE') { 'INVALID' } elseif ($scenario -eq 'OVERFLOW_BALANCE') { 'OVERFLOW' } else { 'NOT_AVAILABLE' }
    Assert-True ($detail.balanceDataStatus -eq $expected) "Sai chất lượng số dư $scenario"
    Assert-True (@($detail.balanceObservations).Count -eq $(if ($expected -eq 'VALID') { 2 } else { 0 })) 'Sai số quan sát số dư'
    if ($scenario -eq 'ZERO_BALANCE') { Assert-True (@($detail.balanceObservations | Where-Object amountMinor -ne '0').Count -eq 0) 'Số dư zero chưa đúng' }
    Record $detail "balance-$scenario"
}
foreach ($scenario in @('APPROVED','DECLINED','UNKNOWN','TIMEOUT','LATE')) {
    $original = Submit 'BALANCE_INQUIRY' 'APPROVED'
    $body = @{ reversalReason = 'USER_REQUEST'; mockScenario = $scenario }
    $key = [guid]::NewGuid().ToString()
    $created = Api POST "/executions/$($original.executionId)/reversals" $body $key
    $same = Api POST "/executions/$($original.executionId)/reversals" $body $key
    Assert-True ($created.executionId -eq $same.executionId) 'Replay Reversal tạo lần khác'
    $detail = Wait-Finished $created.executionId
    $expected = if ($scenario -in @('APPROVED','LATE')) { 'ACKNOWLEDGED' } elseif ($scenario -eq 'DECLINED') { 'REJECTED' } else { 'UNKNOWN' }
    Assert-True ($detail.reversalOutcome -eq $expected) "Sai kết quả Reversal $scenario"
    $after = Api GET "/executions/$($original.executionId)"
    Assert-True ($after.businessOutcome -eq 'APPROVED' -and $after.reversalExecutionId -eq $detail.executionId) 'Liên kết/kết quả gốc không đúng'
    Expect-Conflict { Api POST "/executions/$($original.executionId)/reversals" $body ([guid]::NewGuid().ToString()) }
    Record $detail "reversal-$scenario"
}
if ($ReportPath) { $results | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $ReportPath -Encoding utf8 }
$results | Format-Table scenario,transactionType,deliveryStatus,businessOutcome,reversalOutcome,balanceDataStatus,passed

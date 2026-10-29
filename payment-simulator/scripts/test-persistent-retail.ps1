param([string]$ReportPath)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $project 'infra/retail-acceptance.compose.yaml'
$base = 'http://127.0.0.1:18081/api/v1'
$previousScenario = $env:RETAIL_SCENARIO
$previousCode = $env:RETAIL_RESPONSE_CODE
$results = [Collections.Generic.List[object]]::new()
function Assert-True($condition, $message) { if (-not $condition) { throw $message } }
function Query-Db([string]$sql) {
    $result = $sql | docker compose -f $compose exec -T db psql -X -v ON_ERROR_STOP=1 -At -U acq -d acq_simulator
    if ($LASTEXITCODE -ne 0) { throw 'SQL nghiệm thu thất bại' }
    return ($result -join "`n").Trim()
}
function Api([string]$method, [string]$path, $body = $null, [string]$key = '') {
    $headers = @{ Authorization = "Bearer $script:token" }
    if ($key) { $headers['Idempotency-Key'] = $key }
    $params = @{ Uri = "$base$path"; Method = $method; Headers = $headers; ContentType = 'application/json' }
    if ($null -ne $body) { $params.Body = $body | ConvertTo-Json -Depth 10 -Compress }
    Invoke-RestMethod @params
}
function Start-Scenario([string]$scenario, [string]$code = '00') {
    $env:RETAIL_SCENARIO = $scenario; $env:RETAIL_RESPONSE_CODE = $code
    docker compose -f $compose up -d --force-recreate mock | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Không khởi động được mock' }
    $ready = $false
    for ($i = 0; $i -lt 240; $i++) {
        $log = docker compose -f $compose logs --no-color mock 2>&1 | Out-String
        if ($log -match 'Persistent connection accepted') { $ready = $true; break }
        Start-Sleep -Milliseconds 200
    }
    Assert-True $ready 'Mock chưa sẵn sàng'
    # Cho reconnect socket hoàn tất; không tự thử lại bất kỳ giao dịch nào.
    # Mock đã ghi nhận socket từ ACQ; không cần chờ cố định.
}
function Submit-Retail {
    $pos = '40000000-0000-0000-0000-000000000101'
    $card = Api POST '/card-inputs' @{ environment = 'MOCK'; transactionType = 'RETAIL'; terminalId = $pos;
        captureMode = 'MAGSTRIPE_FIXTURE'; sourceProfileId = '20000000-0000-0000-0000-000000000101'; pinMode = 'NO_PIN' }
    $body = @{ environment = 'MOCK'; transactionType = 'RETAIL'; terminalId = $pos; cardInputId = $card.cardInputId; amountMinor = '150000'; currency = 'VND' }
    $key = [guid]::NewGuid().ToString()
    $execution = Api POST '/executions' $body $key
    $same = Api POST '/executions' $body $key
    Assert-True ($same.executionId -eq $execution.executionId) 'Idempotency tạo execution khác'
    return $execution.executionId
}
function Wait-Outcome([string]$id, [string]$status, [int]$seconds = 12) {
    $deadline = [DateTime]::UtcNow.AddSeconds($seconds)
    do {
        $detail = Api GET "/executions/$id"
        if ($detail.deliveryStatus -eq $status) { return $detail }
        Start-Sleep -Milliseconds 150
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "Execution $id có trạng thái $($detail.deliveryStatus), cần $status"
}
try {
    $script:token = (Invoke-RestMethod -Uri "$base/auth/login" -Method Post -ContentType 'application/json' -Body '{"username":"tester","password":"AcceptanceOnly123!"}').accessToken
    Query-Db @'
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
SELECT '60000000-0000-0000-0000-000000000008',profile_id,environment,5,settings||'{"host":"mock"}'::jsonb,created_by
FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000006' ON CONFLICT DO NOTHING;
UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000008',message_template_version_id='70000000-0000-0000-0000-000000000005'
WHERE environment='MOCK' AND transaction_type='RETAIL';
'@ | Out-Null
    foreach ($scenario in @('normal','reorder','late','duplicate','conflict','wrong-correlation','silent','malformed','disconnect','declined','unknown-code')) {
        $code = if ($scenario -eq 'declined') { '05' } elseif ($scenario -eq 'unknown-code') { '91' } else { '00' }
        $mode = if ($scenario -in @('declined','unknown-code')) { 'normal' } else { $scenario }
        Start-Scenario $mode $code
        $ids = @(Submit-Retail)
        if ($scenario -in @('normal','reorder')) { $ids += Submit-Retail }
        foreach ($id in $ids) {
            if ($scenario -eq 'late') { Wait-Outcome $id 'TIMED_OUT' | Out-Null }
            $expected = if ($scenario -in @('wrong-correlation','silent','malformed','disconnect')) { 'TIMED_OUT' } else { 'RESPONSE_RECEIVED' }
            $detail = Wait-Outcome $id $expected
            $outcome = if ($code -eq '05') { 'DECLINED' } elseif ($code -eq '91' -or $expected -eq 'TIMED_OUT') { 'UNKNOWN' } else { 'APPROVED' }
            Assert-True ($detail.businessOutcome -eq $outcome) "Sai outcome: $scenario"
            if ($scenario -eq 'late') { Assert-True ($detail.timedOutAt -and $detail.lateResponseReceivedAt) 'Mất dấu vết timeout/phản hồi muộn' }
            if ($scenario -in @('duplicate','conflict')) {
                Start-Sleep -Milliseconds 200
                $kind = if ($scenario -eq 'duplicate') { 'DUPLICATE' } else { 'CONFLICT' }
                Assert-True ((Query-Db "SELECT count(*) FROM message_processing_events WHERE execution_id='$id' AND result='$kind'") -eq '1') "Thiếu evidence $kind"
            }
            Assert-True ((Query-Db "SELECT count(*) FROM send_attempts WHERE execution_id='$id'") -eq '1') 'Sai số lần gửi'
            $results.Add([pscustomobject][ordered]@{ scenario = $scenario; executionId = $id; deliveryStatus = $detail.deliveryStatus; businessOutcome = $detail.businessOutcome; passed = $true })
        }
        if ($scenario -in @('normal','reorder')) {
            $trace = docker compose -f $compose logs --no-color mock | Out-String
            $matches = [regex]::Matches($trace, '\[conn=(\d+) profile=napas-retail-v1\] RX MTI=')
            Assert-True ($matches.Count -eq 2) 'Go không nhận đúng hai request'
            Assert-True ($matches[0].Groups[1].Value -eq $matches[1].Groups[1].Value) 'Hai request không dùng chung socket'
            if ($scenario -eq 'reorder') {
                $one = Api GET "/executions/$($ids[0])"; $two = Api GET "/executions/$($ids[1])"
                Assert-True ([DateTime]$two.responseReceivedAt -lt [DateTime]$one.responseReceivedAt) 'Response chưa đảo thứ tự'
            }
        }
        Write-Host "PASS $scenario"
    }
    Start-Scenario 'silent'
    $id = Submit-Retail
    Wait-Outcome $id 'WAITING_RESPONSE' | Out-Null
    docker compose -f $compose restart backend | Out-Host
    Assert-True ($LASTEXITCODE -eq 0) 'Không restart được backend nghiệm thu'
    $ready = $false
    for ($i = 0; $i -lt 100; $i++) {
        try { Api GET "/executions/$id" | Out-Null; $ready = $true; break } catch { Start-Sleep -Milliseconds 300 }
    }
    Assert-True $ready 'Backend chưa sẵn sàng sau restart'
    $detail = Wait-Outcome $id 'TIMED_OUT'
    Assert-True ((Query-Db "SELECT count(*) FROM send_attempts WHERE execution_id='$id'") -eq '1') 'Restart đã gửi lại execution'
    $trace = docker compose -f $compose logs --no-color mock | Out-String
    Assert-True ([regex]::Matches($trace, '\] RX MTI=').Count -eq 1) 'Mock nhận request phát lại sau restart'
    $results.Add([pscustomobject][ordered]@{ scenario = 'restart'; executionId = $id; deliveryStatus = $detail.deliveryStatus; businessOutcome = $detail.businessOutcome; passed = $true })
    Write-Host 'PASS restart'
    if ($ReportPath) {
        [IO.File]::WriteAllText($ReportPath, ($results | ConvertTo-Json -Depth 8), [Text.UTF8Encoding]::new($false))
    }
    $results | Format-Table scenario,deliveryStatus,businessOutcome,passed
} finally {
    $script:token = $null
    $env:RETAIL_SCENARIO = 'normal'; $env:RETAIL_RESPONSE_CODE = '00'
    docker compose -f $compose up -d --force-recreate mock | Out-Host
    $env:RETAIL_SCENARIO = $previousScenario; $env:RETAIL_RESPONSE_CODE = $previousCode
}

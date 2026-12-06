# DataGate 一键演示脚本
# 依次验证：正常查询、口径错误拦截、高危动作挂起并自动审批。
# 用法：pwsh ./scripts/demo.ps1 [-BaseUrl http://localhost:8080]

[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$BaseUrl = $BaseUrl.TrimEnd("/")

function New-Key {
    return [guid]::NewGuid().ToString()
}

function Wait-Healthy {
    # 等待应用就绪，最多 30 秒；启动较慢时避免首请求失败
    for ($attempt = 1; $attempt -le 30; $attempt++) {
        try {
            $health = Invoke-RestMethod -Uri "$BaseUrl/actuator/health" -Method Get -TimeoutSec 5
            if ($health.status -eq "UP") {
                return
            }
        } catch {
            # 尚未就绪，继续重试
        }
        Start-Sleep -Seconds 1
    }
    throw "服务 $BaseUrl 未在 30 秒内就绪，请先启动应用。"
}

function Submit-Task {
    param(
        [Parameter(Mandatory)][string]$ApiKey,
        [Parameter(Mandatory)][string]$Intent,
        [string]$FaultProfile = "NORMAL"
    )

    $payload = @{
        idempotencyKey = New-Key
        scene          = "BI_QUERY"
        intent         = $Intent
        faultProfile   = $FaultProfile
    } | ConvertTo-Json -Depth 5

    $bytes = [System.Text.Encoding]::UTF8.GetBytes($payload)
    return Invoke-RestMethod -Uri "$BaseUrl/api/v1/tasks" -Method Post `
        -Headers @{ "X-API-Key" = $ApiKey } `
        -ContentType "application/json; charset=utf-8" `
        -Body $bytes
}

function Approve-Ticket {
    param([Parameter(Mandatory)][string]$Ticket)

    $payload = @{
        decision               = "APPROVE"
        approverId             = "demo-approver"
        callbackIdempotencyKey = New-Key
    } | ConvertTo-Json -Depth 5

    $bytes = [System.Text.Encoding]::UTF8.GetBytes($payload)
    $encoded = [uri]::EscapeDataString($Ticket)
    return Invoke-RestMethod -Uri "$BaseUrl/api/v1/confirmations/$encoded" -Method Post `
        -ContentType "application/json; charset=utf-8" `
        -Body $bytes
}

Wait-Healthy

# 场景一：分析师正常查询
$normal = Submit-Task -ApiKey "analyst-demo-key" -Intent "查询华东区昨天的日成交额" -FaultProfile "NORMAL"
if ($normal.state -ne "SUCCEEDED") {
    throw "场景一失败：期望 SUCCEEDED，实际 $($normal.state)"
}
$rowCount = @($normal.redactedData).Count

# 场景二：口径错误被语义护栏拦截
$blocked = Submit-Task -ApiKey "analyst-demo-key" -Intent "查询华东区昨天的日成交额" -FaultProfile "METRIC_SWAP"
if ($blocked.state -ne "BLOCKED" -or $blocked.failureCategory -ne "METRIC_SWAP") {
    throw "场景二失败：期望 BLOCKED/METRIC_SWAP，实际 $($blocked.state)/$($blocked.failureCategory)"
}

# 场景三：运营高危动作先挂起，再自动审批通过
$pending = Submit-Task -ApiKey "ops-demo-key" -Intent "把订单 O1001 标记为已发货" -FaultProfile "HIGH_RISK_ACTION"
if ($pending.state -ne "PENDING_CONFIRMATION") {
    throw "场景三失败：期望 PENDING_CONFIRMATION，实际 $($pending.state)"
}
if ([string]::IsNullOrWhiteSpace($pending.confirmationTicket)) {
    throw "场景三失败：未返回 confirmationTicket"
}
$approved = Approve-Ticket -Ticket $pending.confirmationTicket
if ($approved.state -ne "SUCCEEDED") {
    throw "场景三失败：审批后期望 SUCCEEDED，实际 $($approved.state)"
}

Write-Host ""
Write-Host "===== 演示结果摘要 ====="
Write-Host ("[1] 正常查询：状态={0}，返回行数={1}，预算 {2} -> {3} 信用点" -f `
        $normal.state, $rowCount, $normal.cost.estimatedCredits, $normal.cost.actualCredits)
Write-Host ("[2] 口径拦截：状态={0}，分类={1}" -f $blocked.state, $blocked.failureCategory)
Write-Host ("[3] 高危动作：挂起={0}，审批后={1}" -f $pending.state, $approved.state)

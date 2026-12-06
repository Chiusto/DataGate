# 对同一组自然语言意图采样，记录状态、归因与端到端受理延迟。
# 用法：pwsh ./scripts/model-compare.ps1 -BaseUrl http://localhost:8081 -Label mock
# 之后用 -BaseUrl http://localhost:8082 -Label deepseek 再跑一次，比较两份 JSON。

[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8081",
    [string]$Label = "mock"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
$BaseUrl = $BaseUrl.TrimEnd("/")

$cases = @(
    @{ intent = "查询华东区昨天的日成交额"; key = "analyst-demo-key" },
    @{ intent = "查询华东区上个月的日成交额"; key = "analyst-demo-key" },
    @{ intent = "查询华南区昨天的日成交额"; key = "analyst-demo-key" },
    @{ intent = "查询华东区昨天的订单明细"; key = "analyst-demo-key" },
    @{ intent = "把订单 O1001 标记为已发货"; key = "ops-demo-key" }
)

$rows = @()
foreach ($case in $cases) {
    $payload = @{
        idempotencyKey = [guid]::NewGuid().ToString()
        scene          = "BI_QUERY"
        intent         = $case.intent
        faultProfile   = "NORMAL"
    } | ConvertTo-Json -Depth 5

    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        $result = Invoke-RestMethod -Uri "$BaseUrl/api/v1/tasks" -Method Post `
            -Headers @{ "X-API-Key" = $case.key } `
            -ContentType "application/json; charset=utf-8" `
            -Body ([System.Text.Encoding]::UTF8.GetBytes($payload)) `
            -TimeoutSec 60
        $watch.Stop()
        $rows += [pscustomobject]@{
            label     = $Label
            intent    = $case.intent
            state     = $result.state
            category  = $result.failureCategory
            elapsedMs = $watch.ElapsedMilliseconds
            taskId    = $result.taskId
        }
    } catch {
        $watch.Stop()
        $rows += [pscustomobject]@{
            label     = $Label
            intent    = $case.intent
            state     = "HTTP_ERROR"
            category  = $_.Exception.Message
            elapsedMs = $watch.ElapsedMilliseconds
            taskId    = $null
        }
    }
}

New-Item -ItemType Directory -Force -Path reports | Out-Null
$path = "reports/model-compare-$Label.json"
$rows | ConvertTo-Json -Depth 5 | Set-Content -Path $path -Encoding UTF8
$rows | Format-Table -AutoSize
Write-Host "已写入 $path"

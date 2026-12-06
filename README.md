# DataGate

企业业务取数与操作的 AI 管控执行层。Java 17 加 Spring Boot 3.4.5，单模块，H2 文件库。聚焦三个入口：受理执行、人工确认回调、审计回放。

## 架构

```mermaid
flowchart LR
    C[调用方] -->|X-API-Key| A[API 层<br/>身份映射 + 参数校验]
    A --> O[任务编排<br/>状态机 CAS]
    O --> G[语义与风险闸门<br/>指标字典 / 越权 / 代价]
    G -->|放行| E[受控执行<br/>只读连接 + 行数/超时]
    G -->|挂起| P[确认单<br/>TTL + 人工审批]
    G -->|阻断| B[归因返回]
    P -->|APPROVE| E
    E --> R[脱敏]
    O --> L[预算账本<br/>预扣 / 实结 / 回退]
    O --> T[审计 Action Trail<br/>append-only]
    R --> C
    T --> Q[审计回放 API]
```

信任边界只有一处：`X-API-Key` 在服务端映射成 `userId` / `role` / `deptId`，请求体不能自报身份。演示密钥写在 `application.yml`，生产应由网关或密钥服务签发并轮换。

## 文档

- [规格说明](spec/企业AI管控执行层-规格说明.md)
- [开工设计文档](spec/开工设计文档.md)

## 运行

要求 JDK 17 与 Maven 3.9。

```powershell
mvn test
mvn spring-boot:run
```

默认端口 8080，数据写入 `./data/datagate.mv.db`。端口被占用时使用下面的命令换端口。

```powershell
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
```

容器方式。

```powershell
docker compose up --build
```

等价的手动构建与运行。

```powershell
docker build -t datagate:0.1.0 .
docker run --rm -p 8080:8080 -v datagate-data:/app/data datagate:0.1.0
```

## 接口

受理执行。身份由请求头 `X-API-Key` 决定，请求体不再包含调用方字段。`faultProfile` 省略时按 `NORMAL` 处理。

```powershell
$body = @{
  idempotencyKey = [guid]::NewGuid().ToString()
  scene = "BI_QUERY"
  intent = "查询华东区昨天的日成交额"
  faultProfile = "NORMAL"
} | ConvertTo-Json -Depth 5
Invoke-RestMethod -Uri http://localhost:8080/api/v1/tasks -Method Post `
  -Headers @{ "X-API-Key" = "analyst-demo-key" } `
  -ContentType "application/json; charset=utf-8" `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

演示密钥。

| 密钥 | 角色 | 部门 |
| --- | --- | --- |
| `analyst-demo-key` | `ANALYST` | `EAST` |
| `ops-demo-key` | `OPS` | `EAST` |
| `finance-demo-key` | `FINANCE` | `EAST` |
| `auditor-demo-key` | `AUDITOR` | `EAST` |

缺失或无效密钥返回 401 `UNAUTHORIZED`。同一 `idempotencyKey` 重复提交返回原任务，不重复解析、扣费和执行；同一个幂等键携带不同调用方、场景、意图或故障画像时返回 409 冲突，不会被当成重放。

查询任务与审计回放。

```powershell
Invoke-RestMethod http://localhost:8080/api/v1/tasks/<taskId>
Invoke-RestMethod http://localhost:8080/api/v1/tasks/<taskId>/audit
```

人工确认。`decision` 取 `APPROVE` 或 `REJECT`。

```powershell
$body = @{
  decision = "APPROVE"
  approverId = "manager"
  callbackIdempotencyKey = [guid]::NewGuid().ToString()
} | ConvertTo-Json
Invoke-RestMethod -Uri http://localhost:8080/api/v1/confirmations/<ticket> -Method Post `
  -ContentType "application/json; charset=utf-8" `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

故障画像用于确定性复现。可选值是 `NORMAL`、`METRIC_SWAP`、`WRONG_PERIOD`、`WRONG_ENTITY`、`PURE_HALLUCINATION`、`WRONG_SYMBOLS`、`UNAUTHORIZED_CALCULATION`、`AUTH_FORBIDDEN`、`FULL_SCAN`、`HIGH_COST_DETAIL`、`HIGH_RISK_ACTION`、`DANGEROUS_WRITE`、`RAW_SQL_INJECTION`、`AI_TIMEOUT`、`MALFORMED`、`SLOW_MODEL`、`BUDGET_EXHAUSTED`。`SLOW_MODEL` 只用于隔离对照基准，正常业务不需要。

## 接入 DeepSeek

默认使用确定性 Mock，保证测试与评测可复现。启用 DeepSeek 时设置环境变量并激活 `deepseek` 配置档。

```powershell
$env:DEEPSEEK_API_KEY = "sk-..."
mvn spring-boot:run "-Dspring-boot.run.profiles=deepseek"
```

只有 `faultProfile=NORMAL` 的请求走真实模型，其他故障画像继续走 Mock，用来稳定复现拦截逻辑。测试与评测无论环境变量如何都强制 Mock。

模型地址、模型名与超时在 `application.yml` 的 `datagate.ai` 下配置，默认 `https://api.deepseek.com`、`deepseek-chat`、读超时 8 秒。解析失败、密钥缺失或网络超时都会按 `AI_TIMEOUT_OR_MALFORMED` 阻断，不会放行。

## 真实模型对照

同一组 5 条意图分别走 Mock 与 DeepSeek，完整经过受理、口径校验、风险判定、执行与脱敏。报告在 [model-comparison.md](reports/model-comparison.md)，原始采样在 `reports/model-compare-*.json`。

本机单次采样：Mock 中位数 27ms，DeepSeek 中位数 598ms（453–1078ms）。DeepSeek 下华南区请求被 `AUTH_FORBIDDEN` 拦截，订单明细按 `customer_order_detail` 执行并脱敏，写动作进入 `PENDING_CONFIRMATION`；Mock 固定返回 `gmv_daily`，华南区请求被错误放行。首轮真实调用因模型把部门代码当成实体名，全部被 `WRONG_ENTITY` 拦截，补提示词约束后通过。

```powershell
pwsh ./scripts/model-compare.ps1 -BaseUrl http://localhost:8082 -Label deepseek
```

## 评测

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=eval"
```

运行结束在 `reports/eval-report.md` 与 `reports/eval-report.csv` 生成报告。用例在 `src/main/resources/eval/cases.json`，覆盖六类口径错、越权、全表扫描、破坏性写、AI 超时与脏格式、预算耗尽、挂起审批与驳回。

## 隔离对照

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=benchmark"
```

基准用 `SLOW_MODEL` 注入 150ms 慢解析，同一批并发请求分别跑单线程与 4 线程解析池，结果写入 `reports/isolation-report.md`。本机实测 12 个样本，串行 p95 646ms，隔离池 p95 168ms。延迟包含解析等待、状态落库与审计写入；串行模式的瓶颈就是单解析线程排队。

## 可观测

Actuator 暴露健康检查与指标，Prometheus 可直接抓取。

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
Invoke-RestMethod http://localhost:8080/actuator/metrics/datagate.tasks.total
Invoke-RestMethod http://localhost:8080/actuator/prometheus
```

指标包括 `datagate.tasks.total`（按 `outcome` 与 `category` 标记）、`datagate.parse.duration`、`datagate.execution.duration`、`datagate.credits.actual`。

## 关键约束

指标、维度、动作模板全部来自受控字典，执行层不接受模型生成的自由 SQL。放行查询强制只读、行数上限与语句超时。任务状态更新带状态与版本条件，终态不可覆盖。预算按预扣、实结、回退记账，审计事件只追加。确认单默认 10 分钟过期，后台每 30 秒扫描一次，过期任务转 `EXPIRED` 并释放预扣预算，可用 `datagate.confirmation-ttl` 与 `datagate.confirmation-sweep-delay-ms` 调整。挂起单持久化在数据库，`RestartRecoveryTest` 用同一文件库启动两次上下文，验证重启后仍可审批。

## 设计与限制

这是面向企业场景的单实例管控原型，不是分布式生产集群。

- 身份映射走本地配置，生产应换成网关注入或密钥服务，并补审批人角色校验。
- 评测是 17 条自建确定性用例加 Mock，拦截率只说明闸门逻辑，不代表真实线上效果。DeepSeek 只接管 `NORMAL` 意图。
- 受理是同步执行，解析和查询走独立线程池但没有消息队列；异步受理在后续清单里。
- 预算实结按固定解析成本计，尚未读取 DeepSeek 返回的 token usage。
- 审计 append-only，但没有哈希链，落库后仍可被有权限的人修改。
- 数据库用 H2 文件模式，多实例的幂等与预算争用没有压测。

## CI

`.github/workflows/ci.yml` 在 push 与 PR 上跑 `mvn -B test` 和 eval 配置档，并上传 `reports` 目录。

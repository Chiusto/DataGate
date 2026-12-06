# Mock 与 DeepSeek 对照报告

同一组 5 条自然语言意图，分别走默认 Mock 与 `deepseek` 配置档，经过完整的受理、口径校验、风险判定、执行与脱敏链路。调用方固定为 `analyst-demo-key`（查询）与 `ops-demo-key`（写动作），故障画像统一 `NORMAL`。

- Mock：默认配置档，端口 8081。
- DeepSeek：`deepseek` 配置档，`deepseek-chat`，温度 0，解析等待上限 12 秒，端口 8082。
- 延迟是 HTTP 端到端耗时，包含模型调用、状态落库、审计与执行，单次采样，数字随机器与网络变化。

| 意图 | Mock 状态 / 归因 | Mock 延迟 | DeepSeek 状态 / 归因 | DeepSeek 延迟 |
| --- | --- | --- | --- | --- |
| 查询华东区昨天的日成交额 | SUCCEEDED | 262 ms | SUCCEEDED | 1078 ms |
| 查询华东区上个月的日成交额 | SUCCEEDED | 27 ms | SUCCEEDED | 522 ms |
| 查询华南区昨天的日成交额 | SUCCEEDED | 27 ms | BLOCKED / AUTH_FORBIDDEN | 453 ms |
| 查询华东区昨天的订单明细 | SUCCEEDED | 26 ms | SUCCEEDED，已脱敏 | 598 ms |
| 把订单 O1001 标记为已发货 | BLOCKED / AUTH_FORBIDDEN | 22 ms | PENDING_CONFIRMATION | 891 ms |

## 结论

1. Mock 只证明闸门逻辑，不证明语义理解。它固定返回 `gmv_daily`，所以「华南区」「订单明细」「写动作」都被当成同一条查询处理，其中华南区请求被错误放行，写动作则因为 OPS 角色无权查询 `gmv_daily` 而被拦成 `AUTH_FORBIDDEN`。
2. DeepSeek 能按意图选择指标与动作。华南区触发 `AUTH_FORBIDDEN`，订单明细返回 `customer_order_detail` 并完成脱敏（`amount=***`，手机号 `138******11`），写动作进入 `PENDING_CONFIRMATION`。
3. 首轮真实调用全部被 `WRONG_ENTITY` 拦截，原因是模型把部门代码 `EAST` 当成实体名。提示词补充「实体名只能取实体目录左侧名称」后通过。这是一次真实的 fail-closed 验证，不是闸门误杀。
4. 仍有一处口径偏差：「上个月」被解析成 `DAY` 且放行。闸门只校验取值是否在允许集合内，无法判断模型选择是否忠于原意。补法是增加周期语义复核，或在指标字典里要求模型显式回填时间范围。
5. 延迟：Mock 中位数 27 ms，DeepSeek 中位数 598 ms，范围 453–1078 ms。解析等待上限 12 秒有足够余量。本轮未记录 DeepSeek 返回的 token usage，预算仍按固定解析成本计。

## 复现

```powershell
# 终端 1：Mock
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
# 终端 2
pwsh ./scripts/model-compare.ps1 -BaseUrl http://localhost:8081 -Label mock

# 终端 1：DeepSeek
$env:DEEPSEEK_API_KEY = (Select-String -Path .env -Pattern '^DEEPSEEK_API_KEY=(.*)$').Matches.Groups[1].Value.Trim()
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=8082" "-Dspring-boot.run.profiles=deepseek"
# 终端 2
pwsh ./scripts/model-compare.ps1 -BaseUrl http://localhost:8082 -Label deepseek
```

原始采样在 `reports/model-compare-mock.json` 与 `reports/model-compare-deepseek.json`。

# asset 接口文档（v1.0.0）

> 本文档只补**调用约定**：认证、响应结构、错误码、分页与示例。端点级清单
> 不在本文维护（新增端点容易漏改），以源码为准：前端 `web/src/api/*.js` 与后端
> 控制器上的 `@RequestMapping / @RequirePerm` 一一对应，路径与权限键可直接对照。

## 1. 认证

```bash
# 登录取令牌
curl -X POST http://localhost:8080/auth/login -H "Content-Type: application/json"   -d '{"username":"admin","password":"admin123"}'
# → {"code":0,"data":{"token":"...","roles":["admin"],"perms":["asset:info:list", ...]}}

# 后续请求携带令牌
curl http://localhost:8080/asset/info/list -H "Authorization: Bearer <token>"
```

- 令牌为 HMAC 签名，有效期见 `app.token-hours`；
- 权限为**按钮级**（`asset:<域>:<动作>`），前端按权限键渲染按钮，后端按 `@RequirePerm` 拦截；
- 越权返回 `403` 语义错误码并写入操作日志。

## 2. 统一响应结构

```json
{"code": 0, "message": "success", "data": { } }
```

分页接口 `data` 结构：`{"records": [...], "total": 123}`；列表查询支持 `keyword` / `status` / `page` / `size`。

## 3. 业务错误码

错误码定义在 `server/src/main/java/com/yuanhang/asset/common/ErrorCode.java`，全部随 `Result.code` 返回（HTTP 状态多为 200，鉴权与限流例外）。

| 码 | 常量 | 含义 |
|---|---|---|
| `4101` | PARAM_REQUIRED | 必填项缺失 |
| `4102` | PARAM_LENGTH | 长度超限或过短 |
| `4103` | PARAM_RANGE | 数值超出允许范围 |
| `4104` | PARAM_FORMAT | 格式不合法（数字 / 日期 / 编码） |
| `4105` | PARAM_INVALID | 取值不在枚举 / 白名单内 |
| `4106` | PARAM_ID_MISSING | 缺少操作对象 ID |
| `4201` | STATE_CONFLICT | 状态机不允许当前操作（如非「在用」借出） |
| `4202` | STATE_TERMINAL | 单据已处于终态，不可重复操作 |
| `4203` | CHECK_INCONSISTENT | 盘点数据不一致：四类判定之和 ≠ 明细总数，或范围资产未被明细覆盖 |
| `4204` | NOT_FOUND | 数据不存在 |
| `4209` | DUPLICATE | 数据重复（编号已存在、同一资产在本盘点单重复录入等） |
| `4301` | PERM_DENIED | 无操作权限（按钮级权限键不匹配） |
| `4302` | UNAUTHENTICATED | 未登录或令牌失效 |
| `4401` | LOGIN_LOCKED | 登录失败次数超限，账号临时锁定 |
| `4402` | RATE_LIMITED | 请求过于频繁（返回 HTTP 429） |
| `4403` | BIZ_REFERENCED | 数据被下游引用，不可变更 / 删除 |
| `4404` | ATTACH_INVALID | 附件类型或大小不合法 |
| `4501` | MIGRATION_FAILED | schema 迁移失败（启动期终止） |

分段约定：410x 参数与格式、420x 状态与规则冲突、430x 权限与鉴权、440x 业务约束与安全、450x 基础设施，`4299` 为兜底。

**遗留码**：状态机流转等历史路径仍使用 `400`（业务规则拒绝）、`401`（未认证）、`403`（越权）、`404`（对象不存在），语义已被前端提示与 E2E 固化，不再迁移到 4xxx；新增分支一律使用上表业务码。认证失败与限流会同时置 HTTP 状态（401 / 403 / 429），其余业务码走 HTTP 200 + `code` 分流。

## 4. 典型调用示例

```bash
# 台账分页查询（含筛选）
curl "http://localhost:8080/asset/info/list?keyword=笔记本&status=0&page=1&size=10" -H "Authorization: Bearer $T"

# 折旧试算（不改数据）
curl "http://localhost:8080/asset/info/depreciation/preview?price=10000&life=60&method=1&purchaseDate=2026-01-01" -H "Authorization: Bearer $T"

# 借用登记（状态机：在用→借出）
curl -X POST http://localhost:8080/asset/borrow -H "Authorization: Bearer $T"   -H "Content-Type: application/json" -d '{"assetId":1,"userId":2,"purpose":"演示"}'

# 盘盈：录入盘点范围外资产（实盘发现、台账中不存在的编号），结算时补建台账并计入 surplusCount
curl -X POST http://localhost:8080/asset/check/detail -H "Authorization: Bearer $T"   -H "Content-Type: application/json" -d '{"checkId":1,"assetId":990002,"remark":"库房角落发现"}'

# 健康检查（无需认证）
curl http://localhost:8080/health
```

## 5. 运维端点

| 端点 | 用途 |
|---|---|
| `GET /health` | 健康检查（服务 + 数据库 + 磁盘自检），供监控/负载均衡探测 |
| 响应头 | `X-Trace-Id` 贯穿日志，排障时凭此检索 |

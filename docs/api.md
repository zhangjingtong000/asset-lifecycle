# asset 接口文档（v1.0.0）

> 接口清单可由 `web/` 下的 `src/api/*.js` 与后端 `@RequirePerm` 注解对照得到（路径、权限键一一对应）。
> 本文档补充**调用约定**：认证、响应结构、错误码、分页与示例。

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

| 码 | 名称 | 说明 |
|---|---|---|
| `4106` | PARAM_ID_MISSING | ── 420x 状态与业务规则 ── |
| `4209` | DUPLICATE | ── 430x 权限与认证 ── |
| `4302` | UNAUTHENTICATED | ── 440x 业务约束与安全 ── |
| `4404` | ATTACH_INVALID | ── 450x 基础设施 ── |

分段约定：410x 参数与格式、420x 状态与规则冲突、430x 权限与鉴权、440x 业务约束、4299 兜底。
此外：登录失败锁定与接口限流返回 **429** 语义码；认证失败 401/403 由拦截器返回。

## 4. 典型调用示例

```bash
# 台账分页查询（含筛选）
curl "http://localhost:8080/asset/info/list?keyword=笔记本&status=0&page=1&size=10" -H "Authorization: Bearer $T"

# 折旧试算（不改数据）
curl "http://localhost:8080/asset/info/depreciation/preview?price=10000&life=60&method=1&purchaseDate=2026-01-01" -H "Authorization: Bearer $T"

# 借用登记（状态机：在用→借出）
curl -X POST http://localhost:8080/asset/borrow -H "Authorization: Bearer $T"   -H "Content-Type: application/json" -d '{"assetId":1,"userId":2,"purpose":"演示"}'

# 健康检查（无需认证）
curl http://localhost:8080/health
```

## 5. 运维端点

| 端点 | 用途 |
|---|---|
| `GET /health` | 健康检查（服务 + 数据库 + 磁盘自检），供监控/负载均衡探测 |
| 响应头 | `X-Trace-Id` 贯穿日志，排障时凭此检索 |

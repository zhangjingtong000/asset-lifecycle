# 固定资产全生命周期管理

固定资产从入库、领用、调拨、维修到报废的全生命周期管理，重点在**状态机约束**与**账实对账不变量**。后端 Spring Boot + MyBatis，前端 Vue 3，支持 H2 零配置启动与 MySQL 部署。

## 架构

Controller 只做参数与权限，业务规则集中在 Service；资产状态是一条显式状态机，所有流转端点先校验当前状态。

```mermaid
flowchart LR
  UI["Vue 3 前端<br/>Element Plus / ECharts"] -->|HTTP · Bearer| C["Controller 层<br/>14 个控制器 · @RequirePerm 按钮级鉴权"]
  C --> S["Service 层<br/>AssetFlowService 状态机 · DepreService 折旧 · CheckRules 对账"]
  S --> M["Mapper 层<br/>MyBatis · 全 #{} 参数化"]
  M --> DB[("H2 / MySQL")]
  S -.-> AI["AI 查询<br/>缓存 → LLM → 关键词"]
```

```mermaid
stateDiagram-v2
  [*] --> 在用
  在用 --> 借出: 借用
  借出 --> 在用: 归还
  在用 --> 维修中: 报修
  维修中 --> 在用: 完工
  在用 --> 已报废: 报废审批
  在用 --> 在用: 调拨（仅改部门/位置）
```

## 三个设计点

### 1. 状态机约束流转

状态只有四态：在用 `0` / 借出 `1` / 维修中 `2` / 已报废 `3`。借用、报修、调拨、报废审批前统一走 `requireStatus`，状态不符时错误信息直接给出当前态与目标态。`PUT /asset/info` 会把 `status` 字段剥离，状态只能经流转端点变更。

### 2. 折旧与资产变更同事务重算

入库、编辑、调拨都会调 `recalcDepre`：以库内现值重算月折旧与净值，和业务写操作在同一事务内完成，避免「改了原值、净值还是旧的」。支持直线法与双倍余额递减，净值下限 0。

### 3. 对账不变量：账 = 明细之和

盘点结算前由 `CheckRules.assertBalanced` 校验四类判定（正常 / 盘亏 / 毁损 / 状态异常）计数之和等于明细总数，不相等直接抛 4203 拒绝结算。判定结果为空或无法识别的明细不会被悄悄吞掉。

## 其他实现要点

- **口令**：PBKDF2-HmacSHA256，12 万次迭代、16 字节随机盐，校验用 `MessageDigest.isEqual` 常量时间比较
- **AI 查询三级降级**：缓存回放 → LLM 意图解析（白名单字段过滤）→ 关键词检索；AI 不可用不影响主流程
- **删除前检查**：借用中、维修中、有待审批报废单的资产不允许删除
- **零注入面**：全部 SQL 走 `#{}` 参数化，无字符串拼接

## 快速开始

需要 JDK 17+、Maven 3.9+。默认 H2 文件库，无外部依赖。

```bash
cd server
mvn package
java -jar target/asset-management-1.0.0.jar
```

打开 http://localhost:8080 。空库首次启动会自动建表并注入演示数据：`admin/admin123`（管理员）、`zhangsan/123456`、`lisi/123456`（普通用户）。

### MySQL 部署

```bash
mysql -uroot -p -e "CREATE DATABASE asset_mgmt DEFAULT CHARSET utf8mb4"
mysql -uroot -p asset_mgmt < server/src/main/resources/schema.sql
cd server && mvn package
MYSQL_PASSWORD=你的密码 java -jar target/asset-management-1.0.0.jar --spring.profiles.active=mysql
```

连接串与账号见 `server/src/main/resources/application-mysql.yml`。

### 前端

```bash
cd web && npm install && npm run dev
```

http://localhost:5173 ，`/api` 由 Vite 代理到 8080。构建产物放入 `server/src/main/resources/static/`，可随 jar 同源发布。

### Docker

先在 `server` 下执行 `mvn package`，再回到项目根执行 `docker compose up --build`。

## 测试

```bash
cd server && mvn test
```

5 个测试类、**25 个用例全部通过**（JDK 21 / Maven 3.9.9：`Tests run: 25, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`）。覆盖折旧两种算法、状态机流转与删除守卫、盘点平衡校验、AI 降级链与白名单过滤。

E2E 在 `e2e/`，共 29 个 Playwright 用例：

```bash
cd e2e && npm install && npx playwright install chromium
BASE_URL=http://localhost:8080 npm test
```

覆盖登录、台账、借用、报修、盘点、报表、标签与智能查询。用例串行执行（共享种子数据，并行会互相污染）。

## 已知问题

代码层面尚未修复，如实列出以免误用：

1. **并发借出会静默产生两条在借单**。`registerBorrow` 先 `selectById` 校验 `status='0'`，再无条件 `UPDATE asset_info SET status='1' WHERE asset_id=?`；两个请求都能通过校验，各插一条借用记录。修复方向：条件更新（`AND status='0'`）并检查影响行数，或加唯一约束。
2. **盘点覆盖不全也能结算，且无调账闭环**。结算只校验「四类计数之和 = 明细总数」，不校验明细是否覆盖范围内全部资产；`surplus_count`（盘盈）有字段和 Mapper 写入位，却无任何业务路径赋值，是死字段；盘亏/毁损不生成调账或处置单。
3. **多表写操作缺事务**。14 个 Controller 中只有 `AssetFlowService` 带 `@Transactional`；其余约 38 个写端点直接调 Mapper，中途失败可能半提交。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.0.3、MyBatis 4.0.1、AspectJ 1.9.22 |
| 数据库 | H2（默认，MODE=MySQL）/ MySQL 8 |
| 前端 | Vue 3.5、Vite 6、Element Plus、ECharts、Three.js |
| 测试 | JUnit 5 + Mockito、Playwright |
| 运行时 | JDK 17+，单 jar 部署 |

MIT 许可证，见 [LICENSE](LICENSE)。

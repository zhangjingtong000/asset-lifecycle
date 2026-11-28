# 固定资产全生命周期管理

> [!WARNING]
> **演示项目，含默认口令，仅用于本地演示。**
> 空库首次启动会自动注入 `admin/admin123`、`zhangsan/123456`、`lisi/123456` 三个演示账号，登录页还提供一键代填，这些凭据会随前端产物一起打进 jar。
> 请只在本地或内网体验，**不要照本 README 直接部署到公网**。确需上线时，至少先删除演示账号并改口令，再用环境变量覆盖令牌密钥等默认配置。

固定资产从入库、领用、调拨、维修到报废的全生命周期管理，重点在**状态机约束**与**账实对账不变量**。后端 Spring Boot + MyBatis，前端 Vue 3，支持 H2 零配置启动与 MySQL 部署。

> **代码来源**：本项目代码由 AI 辅助生成，经人工评审后多轮迭代修正；提交历史集中在同一开发轮次内，时间跨度不代表实际开发周期。

## 界面预览

截图取自本地演示环境（空库启动注入的演示数据，1600px 视口）。

**登录页 · 墨蓝账本**：账本页边线、经手人登记与印章式登录，演示账号点一行即代填。

![登录页](docs/screenshots/login.png)

**资产台账**：卡片式台账，状态机结果与折旧金额直接落在卡面。

![资产台账](docs/screenshots/ledger.png)

**大屏放映**：Three.js 数据雕塑 + ECharts 分布图，按账面口径汇总。

![大屏放映](docs/screenshots/screen.png)

## 架构

Controller 只做参数与权限，业务规则集中在 Service；资产状态是一条显式状态机，所有流转端点先校验当前状态。

```mermaid
flowchart LR
  UI["Vue 3 前端<br/>Element Plus / ECharts"] -->|HTTP · Bearer| C["Controller 层<br/>18 个控制器 · @RequirePerm 按钮级鉴权"]
  C --> S["Service 层<br/>AssetFlowService 状态机 · AssetCheckService 盘点 · AssetImportService 导入 · DepreService 折旧 · CheckRules 对账"]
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

## 关键取舍

设计细节、计数口径与升级作业都在 [docs/DESIGN.md](docs/DESIGN.md)，这里只列影响使用的几条：

- **状态只能经流转端点变更**。`PUT /asset/info` 会剥离 `status`；并发防护只给借出做了条件更新 + 数据库唯一索引兜底，其余 6 条流转是「先查后写」，面向单用户场景。
- **折旧在业务事务内重算**。入库、编辑会按库内现值重算净值；调拨不动原值与年限，因此不重算。
- **盘点结算前强制两道校验**。明细计数必须平账，盘点范围内的资产必须全部有明细，否则拒绝结算（4203）——漏盘的资产不会从账面上消失。
- **盘盈按 0 原值、未分类入账**。盘点只能证明实物存在，不替使用部门编造原值，需要管理员二次补档案后才能计提折旧。
- **单表直写端点不挂事务**。42 个写端点里 22 个只写一张表，加事务只增加连接与锁持有成本；一旦要写第二张表，必须把事务提到 Service（详见 DESIGN.md 的计数口径与扫描脚本）。

## 快速开始

需要 **JDK 21+**、Maven 3.9+（`pom.xml` 的 surefire `argLine` 用了 JDK 21 才有的 `-XX:+EnableDynamicAgentLoading`，17 上跑不了测试）。默认 H2 文件库，无外部依赖。

```bash
cd server
mvn package
java -jar target/asset-management-1.0.0.jar
```

打开 http://localhost:8080 。空库首次启动会自动建表并注入演示数据：`admin/admin123`（管理员）、`zhangsan/123456`（资产管理员）、`lisi/123456`（普通员工）。

### MySQL 部署

```bash
mysql -uroot -p -e "CREATE DATABASE asset_mgmt DEFAULT CHARSET utf8mb4"
mysql -uroot -p asset_mgmt < server/src/main/resources/schema.sql
cd server && mvn package
MYSQL_PASSWORD=你的密码 java -jar target/asset-management-1.0.0.jar --spring.profiles.active=mysql
```

连接串与账号见 `server/src/main/resources/application-mysql.yml`。已有数据的库升级前先看 [DESIGN.md 的升级与迁移](docs/DESIGN.md#升级与迁移)。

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

9 个测试类、**46 个用例**（JDK 21 / Maven 3.9.9），覆盖折旧两种算法、状态机流转与删除守卫、并发借出竞争与数据库层在借唯一兜底、批量导入整批回滚、盘点平衡与范围覆盖校验、盘盈入账与盘亏处置单生成、AI 降级链与白名单过滤。

端到端用例在 `e2e/`，31 个 Playwright 用例，串行执行（共享种子数据，并行会互相污染）：

```bash
cd e2e && npm install && npx playwright install chromium
BASE_URL=http://localhost:8080 npm test
```

覆盖登录、台账、借用、报修、盘点（含盘盈录入）、报表、标签、权限矩阵与智能查询。CI 会起后端、构建前端后跑这 31 条用例。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.0.3、MyBatis 4.0.1、AspectJ 1.9.22 |
| 数据库 | H2（默认，MODE=MySQL）/ MySQL 8 |
| 前端 | Vue 3.5、Vite 6、Element Plus、ECharts、Three.js |
| 测试 | JUnit 5 + Mockito、Playwright |
| 运行时 | JDK 21+，单 jar 部署 |

MIT 许可证，见 [LICENSE](LICENSE)。

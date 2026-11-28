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

## 三个设计点

### 1. 状态机约束流转

状态只有四态：在用 `0` / 借出 `1` / 维修中 `2` / 已报废 `3`。借用、报修、调拨、报废审批前统一走 `requireStatus`，状态不符时错误信息直接给出当前态与目标态。`PUT /asset/info` 会把 `status` 字段剥离，状态只能经流转端点变更。

并发防护只覆盖借出：借出用条件更新（`UPDATE ... WHERE status='0'`）+ `asset_borrow.active_asset_id` 唯一索引兜底；其余 6 条流转（归还 / 报修 / 派工 / 完工 / 调拨 / 报废审批）都是「先查后写 + 无条件 `updateStatus`」，面向单用户操作场景，未加条件更新。

### 2. 折旧随资产信息变更同事务重算

入库、编辑会调 `recalcDepre`：以库内现值重算月折旧与净值，和业务写操作在同一事务内完成，避免「改了原值、净值还是旧的」。调拨**不**调 `recalcDepre`——它只改部门与位置，不触碰原值 / 使用年限 / 已计提折旧，折旧基数不变，净值也就无需重算（早期版本把调拨也列进来，与实际不符）。支持直线法与双倍余额递减，净值下限 0。

### 3. 对账不变量：账 = 明细之和，且范围必须全覆盖

盘点结算前跑两道校验（`CheckRules`）：

- `assertBalanced`：四类判定（正常 / 盘亏 / 毁损 / 状态异常）计数之和等于明细总数，不相等直接抛 4203；
- `assertScopeCovered`：盘点范围内的资产必须全部出现在明细里，漏盘同样抛 4203 —— 否则「少生成几条明细」也能平账结算，漏掉的资产会从账面上消失。

明细里出现台账不存在的资产记为盘盈（写入 `surplus_count`），结算时为它补建一条台账记录
（编号 `PY<盘点单ID>-<实盘编号>`，按 0 原值、`未分类` 入账）。

**盘盈闭环已接通 HTTP**：执行盘点时可调 `POST /asset/check/detail` 录入账外资产（前端盘点弹窗
「录入账外资产（盘盈）」同源），写入一条 `expected_status=未入账` 的明细；结算时它落在盘点范围之外，
`AssetCheckService.finish` 据此补建台账并累计 `surplus_count`。端点只收台账中不存在的实盘编号——
在册但不在本次范围的资产不是盘盈，录入会被拒（4201），同一编号重复录入抛 4209。

盘亏 / 毁损则在结算时给台账内资产生成一张待审批处置单，进入既有报废审批流程——这一条是真实可达的。
盘盈、盘亏两条路径都在 HTTP 流程下可达，e2e 里各有一条用例覆盖。

## 其他实现要点

- **口令**：PBKDF2-HmacSHA256，12 万次迭代、16 字节随机盐，校验用 `MessageDigest.isEqual` 常量时间比较
- **AI 查询三级降级**：缓存回放 → LLM 意图解析（白名单字段过滤）→ 关键词检索；AI 不可用不影响主流程
- **删除前检查**：借用中、维修中、有待审批报废单的资产不允许删除
- **在借并发防护**：借出先用条件更新 `UPDATE asset_info SET status='1' WHERE asset_id=? AND status='0'` 拿行锁，影响行数为 0 直接拒绝（4201），之后才插借用单；数据库层再加一道兜底——`asset_borrow` 用条件生成列 `active_asset_id`（在借行 = asset_id，已归还行 = NULL）加唯一索引，等价于 PostgreSQL 的部分唯一索引，绕过 Service 直接写库也无法给同一资产留下两条在借记录；这条防护只覆盖借出，其余 6 条流转未加条件更新（见「状态机约束流转」）
- **导入事务在 Service**：批量导入的事务边界在 `AssetImportService.importCsv`，行级校验失败只记 `failRows`，写库异常整批回滚
- **零注入面**：全部 SQL 走 `#{}` 参数化，无字符串拼接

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

9 个测试类、**46 个用例全部通过**（JDK 21 / Maven 3.9.9：`Tests run: 46, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`）。覆盖折旧两种算法、状态机流转与删除守卫、并发借出竞争与数据库层在借唯一兜底、批量导入整批回滚、盘点平衡与范围覆盖校验、盘盈入账（服务层单测 + HTTP 端点 e2e）与盘亏处置单生成（含真实 H2 落库）、AI 降级链与白名单过滤。

E2E 在 `e2e/`，共 31 个 Playwright 用例：

```bash
cd e2e && npm install && npx playwright install chromium
BASE_URL=http://localhost:8080 npm test
```

覆盖登录、台账、借用、报修、盘点（含盘盈录入）、报表、标签与智能查询。用例串行执行（共享种子数据，并行会互相污染）。

## 升级注意

### 在借唯一索引（V2）

`V2__borrow_active_unique.sql` 建 `uk_borrow_active` 唯一索引的前提是库里「同一资产至多一条在借记录」。
已有数据的库在升级前先跑诊断脚本（手工脚本，不接入启动流程）：

```bash
node scripts/check-active-borrow-dup.mjs          # 只报告：列出有多条在借记录的 asset_id 与 borrow_id，有重复时退出码 1
node scripts/check-active-borrow-dup.mjs --fix    # 收敛：每个资产保留最早一条，其余标记为已归还（只改 status，不物理删除）
```

库里若已存在同一资产的两条在借记录，V2 建唯一索引会因唯一冲突失败并中止启动
（有意的硬失败，不做静默改写历史数据），所以清洗是升级前的固定作业。
脚本不依赖 `active_asset_id` 生成列，迁移前后都能跑；
H2 文件库需先停服（`scripts/stop.sh`，同库不允许两个进程），驱动默认在 `~/.m2` 里找、也可用 `--h2-jar` 指定；
MySQL 部署加 `--mysql`，读 `MYSQL_HOST/MYSQL_PORT/MYSQL_USERNAME/MYSQL_PASSWORD/MYSQL_DATABASE`。

## 设计取舍

### 单表直写端点不额外加事务

写方法端点共 **42 个**（`@PostMapping / @PutMapping / @DeleteMapping / @PatchMapping` 计数），
按事务归属分成三类（`node scripts/scan-multi-write-endpoints.mjs` 的实测口径，脚本识别的写表端点为 40 个）：

- **18 条写路径经 Service**：借出、归还、借用删除、报修、派工、完工、维修删除、调拨、报废审批、
  资产增改删、盘点生成 / 结算 / 删除、盘盈录入（`POST /asset/check/detail`）、批量导入、
  自助改密（`AuthController` → `AuthService`，Service 内单表更新、未挂事务）。
  其中 17 条的事务声明在 Service 方法上，任何一步失败整笔回滚；
- **22 个端点由 Controller 直接写单表**（字典、通知、角色、用户、附件、消息已读、盘点单增改与明细核录等），不加事务；
- **另外 2 个写方法端点不写业务表**：`POST /ai/ask` 只写问答缓存 `ai_qa_cache`（不在脚本的写入白名单内），
  `POST /auth/login` 只读库、登录失败计数留在内存。42 = 18 + 22 + 2。

理由是后者不存在跨表半提交：单表一次写失败与整体回滚等价，而挂上事务会多占连接、拉长行锁持有时间，
在低冲突的热点表上只增加排队。代价是这类端点没有「多语句原子性」的语义，因此新增逻辑时一旦变成写第二张表，
就必须把事务提到 Service 方法上，不能沿用原写法。改动后用 `node scripts/scan-multi-write-endpoints.mjs`
复查清单，脚本按端点统计实际写表的数量。

### 盘盈入账先落「未分类」，档案由人工补

执行盘点时通过「录入账外资产」把实盘发现的编号写进明细（`POST /asset/check/detail`），
结算时该明细落在盘点范围之外、台账中又查不到，于是被判定为盘盈并补建台账（见「对账不变量」一节）。
下面讲的是补建台账记录时的入账口径。

盘点能提供的只有「这个编号的实物存在」，原值、分类、购置日期、使用年限都不在盘点信息里。
所以盘盈补建的台账记录按 0 原值、`未分类` 入账，实盘编号与来源盘点单写进备注，账目上先保证账实一致，
不替使用部门编造财务数据。代价是盘盈资产需要资产管理员二次完善档案后才能计提折旧；
若要求入账即完整，应在盘点前先在线下确认原值与分类。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.0.3、MyBatis 4.0.1、AspectJ 1.9.22 |
| 数据库 | H2（默认，MODE=MySQL）/ MySQL 8 |
| 前端 | Vue 3.5、Vite 6、Element Plus、ECharts、Three.js |
| 测试 | JUnit 5 + Mockito、Playwright |
| 运行时 | JDK 21+，单 jar 部署 |

MIT 许可证，见 [LICENSE](LICENSE)。

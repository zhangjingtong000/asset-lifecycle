# 固定资产全生命周期管理

固定资产从入库、领用、调拨、维修到报废的全生命周期管理，重点在**状态机约束**与**账实对账不变量**。后端 Spring Boot + MyBatis，前端 Vue 3，支持 H2 零配置启动与 MySQL 部署。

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

### 2. 折旧与资产变更同事务重算

入库、编辑、调拨都会调 `recalcDepre`：以库内现值重算月折旧与净值，和业务写操作在同一事务内完成，避免「改了原值、净值还是旧的」。支持直线法与双倍余额递减，净值下限 0。

### 3. 对账不变量：账 = 明细之和，且范围必须全覆盖

盘点结算前跑两道校验（`CheckRules`）：

- `assertBalanced`：四类判定（正常 / 盘亏 / 毁损 / 状态异常）计数之和等于明细总数，不相等直接抛 4203；
- `assertScopeCovered`：盘点范围内的资产必须全部出现在明细里，漏盘同样抛 4203 —— 否则「少生成几条明细」也能平账结算，漏掉的资产会从账面上消失。

明细里出现台账不存在的资产记为盘盈写入 `surplus_count`，不再静默丢弃。

## 其他实现要点

- **口令**：PBKDF2-HmacSHA256，12 万次迭代、16 字节随机盐，校验用 `MessageDigest.isEqual` 常量时间比较
- **AI 查询三级降级**：缓存回放 → LLM 意图解析（白名单字段过滤）→ 关键词检索；AI 不可用不影响主流程
- **删除前检查**：借用中、维修中、有待审批报废单的资产不允许删除
- **在借唯一兜底**：`asset_borrow` 用条件生成列 `active_asset_id`（在借行 = asset_id，已归还行 = NULL）加唯一索引，等价于 PostgreSQL 的部分唯一索引；绕过 Service 直接写库也无法给同一资产留下两条在借记录
- **导入事务在 Service**：批量导入的事务边界在 `AssetImportService.importCsv`，行级校验失败只记 `failRows`，写库异常整批回滚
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

8 个测试类、**41 个用例全部通过**（JDK 21 / Maven 3.9.9：`Tests run: 41, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`）。覆盖折旧两种算法、状态机流转与删除守卫、并发借出竞争与数据库层在借唯一兜底、批量导入整批回滚、盘点平衡与范围覆盖校验、盘盈计数、AI 降级链与白名单过滤。

E2E 在 `e2e/`，共 29 个 Playwright 用例：

```bash
cd e2e && npm install && npx playwright install chromium
BASE_URL=http://localhost:8080 npm test
```

覆盖登录、台账、借用、报修、盘点、报表、标签与智能查询。用例串行执行（共享种子数据，并行会互相污染）。

## 已知问题

上一版列了三条代码缺陷，当前状态与剩余风险如下。回归用例见 `server/src/test/java`，多表写清单用 `node scripts/scan-multi-write-endpoints.mjs` 复查。

### 升级前置检查：在借唯一索引（V2）

`V2__borrow_active_unique.sql` 建 `uk_borrow_active` 唯一索引的前提是库里「同一资产至多一条在借记录」。
已有数据的库在升级前先跑诊断脚本（手工脚本，不接入启动流程）：

```bash
node scripts/check-active-borrow-dup.mjs          # 只报告：列出有多条在借记录的 asset_id 与 borrow_id，有重复时退出码 1
node scripts/check-active-borrow-dup.mjs --fix    # 收敛：每个资产保留最早一条，其余标记为已归还（只改 status，不物理删除）
```

**跳过这一步，库里若已存在同一资产的两条在借记录，V2 建唯一索引会因唯一冲突失败并中止启动**
（有意的硬失败，不做静默改写历史数据）。脚本不依赖 `active_asset_id` 生成列，迁移前后都能跑；
H2 文件库需先停服（`scripts/stop.sh`，同库不允许两个进程），驱动默认在 `~/.m2` 里找、也可用 `--h2-jar` 指定；
MySQL 部署加 `--mysql`，读 `MYSQL_HOST/MYSQL_PORT/MYSQL_USERNAME/MYSQL_PASSWORD/MYSQL_DATABASE`。

### 已修复

1. **并发借出会静默产生两条在借单 —— 已修复（commit 98213f9 + 本轮数据库兜底）**
   `registerBorrow` 改为条件更新 `UPDATE asset_info SET status='1' WHERE asset_id=? AND status='0'`（`AssetInfoMapper.updateStatusIf`），先拿行锁再插借用单；影响行数为 0 抛 4201 拒绝。回归用例 `AssetFlowServiceTest.并发借出_后到请求条件更新0行_被拒且只落一条在借单`；真实 HTTP 冒烟用两个并发请求打同一资产：一个返回 0、一个返回 4201，该资产在借单仍为 1 条。
   数据库层兜底：迁移脚本 `V2__borrow_active_unique.sql` 给 `asset_borrow` 加条件生成列 `active_asset_id = CASE WHEN status='0' THEN asset_id ELSE NULL END` 并建唯一索引 `uk_borrow_active`。MySQL 不支持 `UNIQUE ... WHERE`，这里用「生成列 + 唯一索引」等价实现部分唯一：在借行参与唯一、已归还行恒为 NULL 互不冲突，因此同一资产多次借还的历史记录不会被误伤。直接 `INSERT` 第二条在借单会被数据库拒绝。回归用例 `AssetBorrowUniqueConstraintTest` 5 条（绕过服务直插被拒 / 历史多条已归还共存 / 归还后可重借 / 生成列随状态维护 / 不同资产互不影响）。升级已有库前先按上一节「升级前置检查」跑清洗脚本。

2. **盘点覆盖不全也能结算 / 盘盈是死字段 —— 已修复（commit b6cc3a0）**
   结算新增覆盖校验 `CheckRules.assertScopeCovered`：范围内资产必须全部出现在明细里，缺少即抛 4203，报文给出范围数、明细数与缺失资产 ID；明细里出现台账不存在的资产记为盘盈写入 `surplus_count`；盘点生成 / 结算 / 删除收敛到 `AssetCheckService`，方法级事务。回归用例：`AssetCheckFinishTest` 3 条覆盖分支 + `AssetCheckServiceTest` 4 条结算分支。真实冒烟：生成明细后再新增一项范围内资产，结算返回 4203「14 项资产在盘点范围内，明细只出现 13 项，缺少 1 项」。
   **仍未闭环**：盘盈只计数，不生成盘盈资产台账；盘亏 / 毁损也不生成调账或处置单，仍靠线下处理。

3. **多表写操作缺事务 —— 部分修复（commit cba5962 + 本轮导入下沉）**
   `node scripts/scan-multi-write-endpoints.mjs` 实测（39 个 `@Post/@Put/@Delete` 写端点）：
   - **Controller 直接写多表的端点：0 个**。原有 3 个（盘点 generate / finish / remove）已收进 `AssetCheckService`。
   - **16 个写路径经事务 Service**：借出、归还、借用删除、报修、派工、完工、维修删除、调拨、报废审批、资产增改删、盘点生成 / 结算 / 删除，事务在 `AssetFlowService` / `AssetCheckService` 方法上。
   - **批量导入**：解析、校验、落库与事务边界全部下沉到 `AssetImportService.importCsv`（方法级 `@Transactional(rollbackFor = Exception)`），Controller 只做参数与权限。行级校验失败只记 `failRows`，写库异常整批回滚。
   - **其余 22 个单表直写端点未加事务**：字典、通知、角色、用户、附件、消息已读等一次只写一张表，中途失败不会留下跨表半提交，加事务收益低。
   剩余风险：以后新增跨表流程（例如报废联动处置单、盘点差异生成调账单）时必须把事务加在 Service 方法上，并用上面的脚本复查清单。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.0.3、MyBatis 4.0.1、AspectJ 1.9.22 |
| 数据库 | H2（默认，MODE=MySQL）/ MySQL 8 |
| 前端 | Vue 3.5、Vite 6、Element Plus、ECharts、Three.js |
| 测试 | JUnit 5 + Mockito、Playwright |
| 运行时 | JDK 17+，单 jar 部署 |

MIT 许可证，见 [LICENSE](LICENSE)。

# 固定资产全生命周期管理

固定资产从入库、领用、调拨、维修、盘点到报废的全生命周期管理。后端 Spring Boot，前端 Vue 3，默认 H2 零配置启动，也能切到 MySQL 8。

> [!WARNING]
> 这是演示项目，空库启动会注入 `admin / admin123` 等三个演示账号，登录页支持一键代填，口令随前端产物打进 jar。只在本地或内网体验，对外部署前先删账号、改口令。

## 界面预览

截图取自本地演示环境（空库启动注入的数据，1600px 视口）。三张分别是登录、台账、大屏。

**登录页**：账本页边线、印章式登录，演示账号点一行即代填。

![登录页](docs/screenshots/login.png)

**资产台账**：卡片式列表，状态与折旧金额直接落在卡面。

![资产台账](docs/screenshots/ledger.png)

**大屏放映**：Three.js 数据雕塑 + ECharts 分布图，按账面口径汇总。

![大屏放映](docs/screenshots/screen.png)

## 它做什么

资产入库后有四态：在用、借出、维修中、已报废。借用要登记在借人，归还释放额度；调拨只改部门和位置，原值、年限不动；报修经派工、完工回到在用；报废必须走审批单。

每次流转先校验当前状态，不符直接拒绝，错误信息给出当前态与目标态。折旧随原值、年限变更在同一事务内重算，不会留下旧净值。盘点把账与实物对上：漏盘的资产不会从账面上消失，账外实物按「未分类」补建台账。

一台笔记本的路径大致是这样：采购入库录原值、年限、购置日期，按月计提折旧；下发部门后在用；员工借用转借出，归还回在用；送修转维修中，派工完工再回在用；跨部门调拨只改归属；到期报废走审批，通过后归档。

## 快速开始

需要 JDK 21+、Maven 3.9+，默认 H2 文件库，无外部依赖。

```bash
cd server && mvn -DskipTests package && cd ..
bash scripts/start.sh
```

打开 http://localhost:8080 ，空库首次启动自动建表、执行 V1/V2 迁移并注入演示数据。停服用 `scripts/stop.sh`。端口、令牌密钥、MySQL 口令分别由 `ASSET_PORT`、`APP_TOKEN_SECRET`、`MYSQL_PASSWORD` 覆盖。

### 切到 MySQL

```bash
mysql -uroot -p -e "CREATE DATABASE asset_mgmt DEFAULT CHARSET utf8mb4"
mysql -uroot -p asset_mgmt < server/src/main/resources/schema.sql
MYSQL_PASSWORD=<库口令> java -jar server/target/asset-management-1.0.0.jar --spring.profiles.active=mysql
```

已有数据的库升级前先读 [docs/DESIGN.md](docs/DESIGN.md#升级与迁移)。

### 前端热更新

```bash
cd web && npm install && npm run dev
```

http://localhost:5173 ，`/api` 由 Vite 代理到 8080；构建产物放进 `server/src/main/resources/static/` 可随 jar 同源发布。

### Docker

项目根执行 `docker compose up --build` 即可：Dockerfile 是多阶段构建，镜像内用 Maven 打包再换成 JRE 运行，干净 clone 不需要本地装 Maven 或先手工打 jar。H2 数据落在 `asset-data` 卷，容器重建不丢。

### 测试

```bash
cd server && mvn -B -o test               # 9 个测试类、46 个用例
cd e2e && npm install && npx playwright install chromium
BASE_URL=http://localhost:8080 npm test   # 31 个 Playwright 用例，串行
```

单测覆盖折旧两种算法、状态机流转与删除守卫、并发借出竞争与唯一索引、导入整批回滚、盘点平账与范围覆盖、盘盈入账、AI 降级链。e2e 覆盖登录、台账、借用、报修、盘点、报表、标签、权限矩阵与智能查询，共享种子数据，并行会互相污染。

## 功能

| 模块 | 能力 |
|---|---|
| 资产台账 | 增删改查、图片附件、二维码与批量标签；借用中、维修中、有待审批报废单的资产拒绝删除 |
| 借用 | 借出、归还、在借列表与借用单打印 |
| 调拨与维修 | 调拨只改部门与位置；报修、派工、完工按状态推进 |
| 报废 | 报废申请与审批，盘亏、毁损在盘点结算时生成待办处置单 |
| 盘点 | 生成盘点单、明细核录、账外资产录入、结算；平账与范围覆盖两道校验 |
| 折旧 | 直线法、双倍余额递减，净值下限 0 |
| 报表与大屏 | 台账汇总、分类与部门分布、打印，大屏放映 |
| 导入 | CSV 批量导入，行级校验失败记明细，写库异常整批回滚 |
| 智能查询 | 缓存回放 → LLM 意图解析（字段白名单）→ 关键词检索，三级降级 |
| 系统管理 | 用户、角色、菜单、字典、通知、操作日志；`@RequirePerm` 按钮级鉴权 |

## 设计要点

**状态机约束流转**。状态只有四态，借用、报修、调拨、报废审批前统一走 `AssetFlowService.requireStatus`，不符直接拒绝。`PUT /asset/info` 会剥离请求里的 `status`，状态只能经流转端点变更，编辑接口绕不过状态校验。

**折旧与变更同事务**。入库和编辑调用 `recalcDepre`，按库内现值重算月折旧与净值，与业务写操作在同一事务里完成。调拨不触发重算：折旧基数没变，净值就不该动。

**盘点账实不变量**。结算前强制两道校验：四类判定之和等于明细总数，范围内的资产必须全部有明细，任一不满足拒绝结算（4203）。少生成几条明细平不了账，漏盘的资产不会凭空消失。

**并发防护只覆盖借出**。借出用条件更新（`UPDATE ... WHERE status = '0'`）抢状态位，影响行数为 0 就拒绝，之后才插借用单；`asset_borrow.active_asset_id` 上加唯一索引，绕过 Service 直接写库也留不下两条在借记录。其余 6 条流转是先查后写，面向单用户场景。

写端点 42 个，其中 18 个经 Service 事务，22 个只写单表、不加事务（单表失败与整笔回滚等价，挂事务只多占连接）。新增逻辑一旦要写第二张表，事务就得提到 Service 方法上。

## 已知边界

- 演示口令硬编码进前端产物，对外部署前必须删账号并换令牌密钥。
- 盘盈按 0 原值、「未分类」入账，补完档案后才能计提折旧。
- 并发防护只做了借出，其余 6 条流转在多人抢改同一资产时可能互相覆盖。
- 只在 H2 与 MySQL 8 单实例上验证过，未经集群、多实例与压测。
- 升级 MySQL 前若存在同一资产的多条在借记录，V2 唯一索引建不上，需先跑清洗脚本。

## 技术栈

Spring Boot 4.0.3 · MyBatis · H2 / MySQL 8 ｜ Vue 3.5 · Vite 6 · Element Plus · ECharts · Three.js ｜ JUnit 5 + Mockito · Playwright ｜ JDK 21，单 jar 部署。

## 目录结构

```
asset-lifecycle/
├── server/
│   ├── src/main/java/com/yuanhang/asset/
│   │   ├── web/               18 个控制器，只做参数与权限
│   │   └── asset/             状态机、折旧、盘点、导入等 Service 与 Mapper
│   ├── src/main/resources/    schema.sql、mapper XML、db/migration 版本化迁移
│   └── src/test/java/         9 个测试类，46 个用例
├── web/                       Vue 3 前端，src/views 下按业务分页
├── e2e/                       Playwright 用例，tests/ 下 5 个 spec
├── docs/                      DESIGN.md、api.md、backup-recovery.md、截图
└── scripts/                   启停、备份、在借重复数据清洗、写端点扫描
```

设计细节在 [docs/DESIGN.md](docs/DESIGN.md)，接口清单在 [docs/api.md](docs/api.md)，备份恢复在 [docs/backup-recovery.md](docs/backup-recovery.md)。MIT 许可证，见 [LICENSE](LICENSE)。

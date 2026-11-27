# 备份与恢复操作手册（asset-management）

> 适用版本：v1.0.0 ｜ 对应需求项：B9 数据备份与恢复（含演练）
> 目标：任何一次数据损坏都可在 10 分钟内恢复到最近一次备份，且每年至少演练一次并留痕。

## 1. 备份对象与频率

| 对象 | 位置 | 频率 | 说明 |
|---|---|---|---|
| H2 数据文件 | `server/data/assetmgmt.mv.db` | 每日（业务低峰） | 演示/单机部署默认形态 |
| H2 附件 | `server/data/attachments/` | 随数据目录一起 | 资产附件随台账备份 |
| MySQL 库 | `asset_mgmt` | 每日 `mysqldump` | 正式部署形态（profile=mysql） |
| 令牌密钥 | 环境变量 `APP_TOKEN_SECRET` | 变更即登记 | **不落盘备份**，由密管/运维台账保管 |

## 2. 一键备份

```bash
# H2（自动识别 server/data）
scripts/backup-db.sh

# MySQL
DB_MODE=mysql MYSQL_HOST=127.0.0.1 MYSQL_USER=asset MYSQL_PASSWORD=*** scripts/backup-db.sh
```

- 产物目录：`backups/h2-<yyyyMMdd-HHmmss>/` 或 `backups/mysql-<db>-<时间戳>.sql.gz`
- 保留策略：默认保留最近 7 份（`KEEP=7` 可覆盖）
- H2 备份会同时生成 `SHA256SUMS`，用于恢复前校验

**建议**：文件级 H2 备份在停服后执行最稳（`scripts/stop.sh` → 备份 → `scripts/start.sh`）；热备可用但可能丢失最后几秒写入。

## 3. 恢复步骤

### 3.1 H2 恢复

```bash
# 1) 停服，避免文件占用
scripts/stop.sh

# 2) 校验备份完整性（可选）
cd backups/h2-20260917-020000 && shasum -a 256 -c SHA256SUMS && cd -

# 3) 备份当前现场（可回退）
mv server/data "server/data.bak-$(date +%Y%m%d-%H%M%S)"

# 4) 用备份还原
cp -r backups/h2-20260917-020000 server/data

# 5) 启服并验证健康检查
scripts/start.sh
curl -s http://localhost:8080/health
```

### 3.2 MySQL 恢复

```bash
# 1) 建库（如需）
mysql -h127.0.0.1 -uasset -p -e "CREATE DATABASE IF NOT EXISTS asset_mgmt DEFAULT CHARACTER SET utf8mb4;"
# 2) 导入
gunzip -c backups/mysql-asset_mgmt-20260917-020000.sql.gz | mysql -h127.0.0.1 -uasset -p asset_mgmt
# 3) 启服（mysql profile）
java -jar server/target/asset-management-1.0.0.jar --spring.profiles.active=mysql
```

## 4. 恢复演练记录模板

> 每次演练复制一份填写，归档到本目录 `drill-YYYYMMDD.md`；演练前务必备份当前数据。

| 项目 | 内容 |
|---|---|
| 演练日期 |  |
| 演练人 |  |
| 备份来源 | `backups/...`（文件名 + 时间戳） |
| 恢复目标环境 | 本机 H2 / 测试 MySQL |
| 恢复耗时 | 从执行恢复到 `/health` 返回 200：____ 分钟 |
| 数据校验 | 资产数 `____`；抽样单据编号 `____`；附件可下载 ☐ 是 ☐ 否 |
| 结论 | ☐ 通过 ☐ 不通过（原因：____） |
| 后续动作 |  |

## 5. 验收口径（与 readiness B9 对齐）

- [x] 有备份脚本：`scripts/backup-db.sh`（H2 复制 / MySQL mysqldump）
- [x] 有恢复步骤文档：本文件第 3 节
- [x] 有演练模板与留痕要求：本文件第 4 节
- [x] 备份保留与清理策略：保留最近 7 份，自动轮转

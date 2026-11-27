-- A1 数据库层兜底：同一资产至多一条「在借」记录
--
-- MySQL 不支持部分索引（PostgreSQL 的 UNIQUE ... WHERE status='0'），
-- 直接对 (asset_id, status) 建唯一索引会误伤历史：同一资产多次借还后会有多条 status='1' 行，
-- 它们会互相冲突。
--
-- 这里用「条件生成列 + 唯一索引」等价实现部分唯一：
--   active_asset_id = CASE WHEN status='0' THEN asset_id ELSE NULL END
--   * 在借行（status='0'）取 asset_id，同一资产第二条在借单必然主键/唯一冲突；
--   * 已归还行（status='1'）恒为 NULL，唯一索引对 NULL 不去重，多条历史互不冲突。
-- 生成列由数据库自动维护，任何写入路径（包括绕过 Service 的直接 SQL）都受约束，
-- 应用层的 status 条件更新（CAS）仍是第一道防线，这里是最后一道。
--
-- 生成列语法两库通用：MySQL 8 省略 VIRTUAL 默认虚拟列且允许对其建唯一索引；
-- H2 2.x 的 GENERATED ALWAYS AS 等价。执行前不做数据清洗：若库内已存在同一资产的两条在借单，
-- 建唯一索引会失败并中止启动（这是需要人工处置的真实脏数据，不做静默改写）。
ALTER TABLE asset_borrow ADD COLUMN active_asset_id BIGINT GENERATED ALWAYS AS (CASE WHEN status = '0' THEN asset_id ELSE NULL END);

CREATE UNIQUE INDEX uk_borrow_active ON asset_borrow(active_asset_id);

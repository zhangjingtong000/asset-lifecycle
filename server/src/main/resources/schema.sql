-- 底座系统表（幂等：仅建表不删数据，演示数据由应用层注入）
CREATE TABLE IF NOT EXISTS sys_user (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  username    VARCHAR(50)  NOT NULL UNIQUE,
  password    VARCHAR(200) NOT NULL,
  nickname    VARCHAR(50)  DEFAULT '',
  status      CHAR(1)      DEFAULT '0',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_role (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_name VARCHAR(50)  NOT NULL,
  role_key  VARCHAR(50)  NOT NULL UNIQUE,
  status    CHAR(1)      DEFAULT '0',
  remark    VARCHAR(200) DEFAULT ''
);

CREATE TABLE IF NOT EXISTS sys_menu (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  parent_id BIGINT      DEFAULT 0,
  menu_name VARCHAR(50) NOT NULL,
  path      VARCHAR(100) DEFAULT '',
  perms     VARCHAR(100) DEFAULT '',
  menu_type CHAR(1)      DEFAULT 'C',
  order_num INT          DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sys_user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS sys_role_menu (
  role_id BIGINT NOT NULL,
  menu_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, menu_id)
);

-- 模块范式 specimen：通知公告
CREATE TABLE IF NOT EXISTS biz_notice (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  title       VARCHAR(100) NOT NULL,
  content     TEXT,
  status      CHAR(1)      DEFAULT '0',
  create_by   VARCHAR(50)  DEFAULT '',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS asset_info (asset_id BIGINT AUTO_INCREMENT, asset_code VARCHAR(30) NOT NULL UNIQUE, asset_name VARCHAR(100) NOT NULL, category VARCHAR(30) NOT NULL, model VARCHAR(100) DEFAULT '', specs VARCHAR(200) DEFAULT '', purchase_date DATE, purchase_price DECIMAL(12,2) DEFAULT 0.00, useful_life INT DEFAULT 60, depreciation_method CHAR(1) DEFAULT '1', monthly_depre DECIMAL(10,2) DEFAULT 0.00, net_value DECIMAL(12,2) DEFAULT 0.00, department_id BIGINT, custodian_id BIGINT, location VARCHAR(200) DEFAULT '', qrcode_url VARCHAR(300) DEFAULT '', status CHAR(1) DEFAULT '0', last_check_date DATE, create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP, remark VARCHAR(500), PRIMARY KEY (asset_id));
-- 借用单：active_asset_id 为条件生成列，配合 uk_borrow_active 唯一约束，等价实现
-- PostgreSQL 的「部分唯一索引」——同一资产至多一条在借（status='0'），
-- 已归还行（status='1'）生成列为 NULL，唯一约束不对 NULL 去重，历史多条互不冲突。
-- 本表直接写最终态（= V1 基线 + V2 迁移的结果）：只导入 schema.sql 的离线库同样具备该约束；
-- 迁移 Runner 检测到约束已存在时只登记 V2 版本、不重复执行 ADD COLUMN。
CREATE TABLE IF NOT EXISTS asset_borrow (borrow_id BIGINT AUTO_INCREMENT, asset_id BIGINT NOT NULL, user_id BIGINT NOT NULL, borrow_type CHAR(1) DEFAULT '1', borrow_time TIMESTAMP NOT NULL, expect_return TIMESTAMP, actual_return TIMESTAMP, purpose VARCHAR(500) DEFAULT '', status CHAR(1) DEFAULT '0', active_asset_id BIGINT GENERATED ALWAYS AS (CASE WHEN status = '0' THEN asset_id ELSE NULL END), create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP, remark VARCHAR(500), PRIMARY KEY (borrow_id), CONSTRAINT uk_borrow_active UNIQUE (active_asset_id));
CREATE TABLE IF NOT EXISTS asset_repair (repair_id BIGINT AUTO_INCREMENT, asset_id BIGINT NOT NULL, fault_desc VARCHAR(500) NOT NULL, fault_level CHAR(1) DEFAULT '1', repair_date DATE, dispatch_time TIMESTAMP, complete_time TIMESTAMP, response_hours DECIMAL(6,1) DEFAULT 0, repair_hours DECIMAL(6,1) DEFAULT 0, cost DECIMAL(10,2) DEFAULT 0.00, repair_company VARCHAR(100) DEFAULT '', repair_person VARCHAR(64) DEFAULT '', result VARCHAR(500) DEFAULT '', next_maintenance DATE, status CHAR(1) DEFAULT '0', create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP, remark VARCHAR(500), PRIMARY KEY (repair_id));
CREATE TABLE IF NOT EXISTS asset_scrap (scrap_id BIGINT AUTO_INCREMENT, asset_id BIGINT NOT NULL, scrap_reason VARCHAR(500) NOT NULL, net_value_at_scrap DECIMAL(12,2) DEFAULT 0.00, scrap_value DECIMAL(10,2) DEFAULT 0.00, apply_time TIMESTAMP, approve_time TIMESTAMP, approver_id BIGINT, approve_comment VARCHAR(500) DEFAULT '', status CHAR(1) DEFAULT '0', create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP, remark VARCHAR(500), PRIMARY KEY (scrap_id));
CREATE TABLE IF NOT EXISTS asset_check (check_id BIGINT AUTO_INCREMENT, check_name VARCHAR(100) NOT NULL, check_time DATE NOT NULL, department_id BIGINT, checker_id BIGINT, scope_category VARCHAR(30) DEFAULT '', total_count INT DEFAULT 0, matched_count INT DEFAULT 0, missing_count INT DEFAULT 0, damaged_count INT DEFAULT 0, surplus_count INT DEFAULT 0, abnormal_count INT DEFAULT 0, status CHAR(1) DEFAULT '0', create_by VARCHAR(64) DEFAULT '', create_time TIMESTAMP, update_by VARCHAR(64) DEFAULT '', update_time TIMESTAMP, remark VARCHAR(500), PRIMARY KEY (check_id));
CREATE TABLE IF NOT EXISTS asset_check_detail (detail_id BIGINT AUTO_INCREMENT, check_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, expected_status VARCHAR(20) DEFAULT '', actual_status VARCHAR(20) DEFAULT '', result VARCHAR(10) DEFAULT '正常', remark VARCHAR(500), PRIMARY KEY (detail_id), CONSTRAINT uk_check_asset UNIQUE (check_id, asset_id));

-- 数据字典：分类 / 部门 / 存放地点
CREATE TABLE IF NOT EXISTS asset_dict (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  dict_type   VARCHAR(20)  NOT NULL,
  item_name   VARCHAR(100) NOT NULL,
  remark      VARCHAR(200) DEFAULT '',
  sort_num    INT          DEFAULT 0,
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);

-- 调拨记录（时间线事件源）
CREATE TABLE IF NOT EXISTS asset_transfer (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  asset_id     BIGINT      NOT NULL,
  from_dept    BIGINT,
  to_dept      BIGINT,
  from_location VARCHAR(200) DEFAULT '',
  to_location  VARCHAR(200) DEFAULT '',
  reason       VARCHAR(300) DEFAULT '',
  operator     VARCHAR(64)  DEFAULT '',
  create_time  DATETIME     DEFAULT CURRENT_TIMESTAMP
);

-- 资产附件（购置发票等）
CREATE TABLE IF NOT EXISTS asset_attachment (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  asset_id    BIGINT       NOT NULL,
  file_name   VARCHAR(200) NOT NULL,
  file_path   VARCHAR(300) NOT NULL,
  file_size   BIGINT       DEFAULT 0,
  upload_by   VARCHAR(64)  DEFAULT '',
  upload_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);

-- 操作日志（写操作留痕）
CREATE TABLE IF NOT EXISTS sys_oper_log (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  module     VARCHAR(50)  DEFAULT '',
  action     VARCHAR(200) DEFAULT '',
  operator   VARCHAR(64)  DEFAULT '',
  status     VARCHAR(10)  DEFAULT '成功',
  oper_time  DATETIME     DEFAULT CURRENT_TIMESTAMP
);

-- 防御性 AI 层：智能查询问答缓存（question 归一化去空白转小写后 sha256 唯一；
-- intent_json 可回放；演示问答由应用层注入，无 key 首启即可演示缓存回放）
CREATE TABLE IF NOT EXISTS ai_qa_cache (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  question_hash  VARCHAR(64)   NOT NULL,
  question_norm  VARCHAR(255)  NOT NULL,
  intent_json    VARCHAR(512)  NOT NULL,
  answer_summary VARCHAR(1024) DEFAULT '',
  source         VARCHAR(16)   NOT NULL,
  created_at     DATETIME      DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_qhash UNIQUE (question_hash)
);

-- 站内信（待办 / 预警的主动触达载体，由业务事件与定时任务写入）
CREATE TABLE IF NOT EXISTS sys_message (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  title       VARCHAR(100) NOT NULL,
  content     VARCHAR(500) DEFAULT '',
  type        VARCHAR(16)  DEFAULT 'info',
  biz_type    VARCHAR(32)  DEFAULT '',
  biz_id      BIGINT,
  receiver    VARCHAR(50)  NOT NULL,
  status      CHAR(1)      DEFAULT '0',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- 增量脚本：wf_api_param 支持流程参数归属（owner_type）
-- 背景：流程入参/出参复用 wf_api_param 表存储（替代 wf_flow_definition
--      input_params/output_params 的扁平 JSON），owner_type 区分归属：
--      api-接口参数（默认） flow-流程参数；流程参数的 api_id 存 flow_id，
--      param_type 取值 input(流程入参)/output(流程出参)
-- 说明：MySQL 与达梦(DM) 写法分段给出，按实际数据库执行对应段即可；
--      两种写法均幂等，可重复执行
-- ============================================================

-- ============================================================
-- MySQL
-- ============================================================
SET @sql := IF(EXISTS(SELECT 1 FROM information_schema.columns
                      WHERE table_schema = DATABASE() AND table_name = 'wf_api_param' AND column_name = 'owner_type'),
    'SELECT 1',
    'ALTER TABLE `wf_api_param` ADD COLUMN `owner_type` varchar(20) NOT NULL DEFAULT ''api'' COMMENT ''归属类型：api-接口 flow-流程'' AFTER `api_id`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(EXISTS(SELECT 1 FROM information_schema.statistics
                      WHERE table_schema = DATABASE() AND table_name = 'wf_api_param' AND index_name = 'idx_owner'),
    'SELECT 1',
    'ALTER TABLE `wf_api_param` ADD INDEX `idx_owner`(`owner_type`, `api_id`, `param_type`) USING BTREE');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================
-- 达梦(DM8)
-- ============================================================
DECLARE
  v_cnt INT;
BEGIN
  SELECT COUNT(*) INTO v_cnt FROM ALL_TAB_COLUMNS
    WHERE OWNER = 'RIVERFLOW' AND TABLE_NAME = 'WF_API_PARAM' AND COLUMN_NAME = 'OWNER_TYPE';
  IF v_cnt = 0 THEN
    EXECUTE IMMEDIATE 'ALTER TABLE RIVERFLOW.wf_api_param ADD COLUMN owner_type VARCHAR(20) DEFAULT ''api'' NOT NULL';
    EXECUTE IMMEDIATE 'COMMENT ON COLUMN RIVERFLOW.wf_api_param.owner_type IS ''归属类型：api-接口 flow-流程''';
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM ALL_INDEXES
    WHERE OWNER = 'RIVERFLOW' AND TABLE_NAME = 'WF_API_PARAM' AND INDEX_NAME = 'IDX_WF_API_PARAM_OWNER';
  IF v_cnt = 0 THEN
    EXECUTE IMMEDIATE 'CREATE INDEX RIVERFLOW.IDX_WF_API_PARAM_OWNER ON RIVERFLOW.wf_api_param(owner_type, api_id, param_type)';
  END IF;
END;
/

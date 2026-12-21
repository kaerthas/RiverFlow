-- ============================================================
-- 增量脚本：同步流程响应脚本配置（wf_flow_definition）
-- 背景：同步流程支持绑定 Groovy 响应脚本，自定义响应格式（如 XML）
-- 内容：result_script_id / result_content_type 两个新列
-- 说明：MySQL 与达梦(DM) 写法分段给出，按实际数据库执行对应段即可；
--      两种写法均幂等，可重复执行
-- ============================================================

-- ============================================================
-- MySQL
-- ============================================================
SET @sql := IF(EXISTS(SELECT 1 FROM information_schema.columns
                      WHERE table_schema = DATABASE() AND table_name = 'wf_flow_definition' AND column_name = 'result_script_id'),
    'SELECT 1',
    'ALTER TABLE `wf_flow_definition` ADD COLUMN `result_script_id` bigint(20) NULL COMMENT ''同步流程响应脚本ID（关联 wf_api_script），配置后响应由脚本渲染并直接写出'' AFTER `output_params`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(EXISTS(SELECT 1 FROM information_schema.columns
                      WHERE table_schema = DATABASE() AND table_name = 'wf_flow_definition' AND column_name = 'result_content_type'),
    'SELECT 1',
    'ALTER TABLE `wf_flow_definition` ADD COLUMN `result_content_type` varchar(100) NULL COMMENT ''同步流程默认响应Content-Type，脚本未返回 contentType 时使用'' AFTER `result_script_id`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================
-- 达梦(DM8)
-- ============================================================
DECLARE
  v_cnt INT;
BEGIN
  SELECT COUNT(*) INTO v_cnt FROM ALL_TAB_COLUMNS
    WHERE OWNER = 'RIVERFLOW' AND TABLE_NAME = 'WF_FLOW_DEFINITION' AND COLUMN_NAME = 'RESULT_SCRIPT_ID';
  IF v_cnt = 0 THEN
    EXECUTE IMMEDIATE 'ALTER TABLE RIVERFLOW.wf_flow_definition ADD COLUMN result_script_id BIGINT NULL';
    EXECUTE IMMEDIATE 'COMMENT ON COLUMN RIVERFLOW.wf_flow_definition.result_script_id IS ''同步流程响应脚本ID（关联 wf_api_script），配置后响应由脚本渲染并直接写出''';
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM ALL_TAB_COLUMNS
    WHERE OWNER = 'RIVERFLOW' AND TABLE_NAME = 'WF_FLOW_DEFINITION' AND COLUMN_NAME = 'RESULT_CONTENT_TYPE';
  IF v_cnt = 0 THEN
    EXECUTE IMMEDIATE 'ALTER TABLE RIVERFLOW.wf_flow_definition ADD COLUMN result_content_type VARCHAR(100) NULL';
    EXECUTE IMMEDIATE 'COMMENT ON COLUMN RIVERFLOW.wf_flow_definition.result_content_type IS ''同步流程默认响应Content-Type，脚本未返回 contentType 时使用''';
  END IF;
END;
/

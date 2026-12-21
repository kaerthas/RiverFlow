package com.riverflow.admin.infra.migrate;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.riverflow.admin.service.ApiParamService;
import com.riverflow.admin.service.FlowDefinitionService;
import com.riverflow.api.entity.ApiParam;
import com.riverflow.api.entity.FlowDefinition;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 流程参数存量数据迁移：wf_flow_definition.input_params/output_params（扁平JSON）
 * 迁移为 wf_api_param 参数行（owner_type=flow，param_type=input/output）。
 *
 * 幂等可重跑：目标流程已有对应类型参数行时跳过；
 * 迁移成功后保留原 JSON 字段作为运行时兼容回退，不主动清除。
 */
@Slf4j
@Component
public class FlowParamMigrationRunner implements ApplicationRunner {

    @Autowired
    private FlowDefinitionService flowDefinitionService;
    @Autowired
    private ApiParamService apiParamService;

    @Override
    public void run(ApplicationArguments args) {
        // 清理历史删插保存积累的逻辑删除残留行（物理删除，避免垃圾数据堆积）
        try {
            int purged = apiParamService.purgeLogicalRemoved();
            if (purged > 0) {
                log.info("[FlowParamMigration] 清理逻辑删除残留参数行 {} 条", purged);
            }
        } catch (Exception e) {
            log.warn("[FlowParamMigration] 清理逻辑删除残留参数行失败", e);
        }

        List<FlowDefinition> defs;
        try {
            defs = flowDefinitionService.list(new QueryWrapper<FlowDefinition>()
                    .and(qw -> qw.isNotNull("input_params").ne("input_params", "")
                            .or(w -> w.isNotNull("output_params").ne("output_params", "")))
                    .eq("del_flag", 0));
        } catch (Exception e) {
            log.warn("[FlowParamMigration] 查询待迁移流程失败，跳过本次迁移", e);
            return;
        }
        if (defs == null || defs.isEmpty()) {
            return;
        }

        int inputMigrated = 0;
        int outputMigrated = 0;
        for (FlowDefinition def : defs) {
            try {
                inputMigrated += migrateOne(def, ApiParamService.FLOW_PARAM_INPUT, def.getInputParams());
                outputMigrated += migrateOne(def, ApiParamService.FLOW_PARAM_OUTPUT, def.getOutputParams());
            } catch (Exception e) {
                log.warn("[FlowParamMigration] 迁移失败: flowId={}, flowCode={}", def.getId(), def.getFlowCode(), e);
            }
        }
        if (inputMigrated + outputMigrated > 0) {
            log.info("[FlowParamMigration] 流程参数迁移完成: 入参 {} 组，出参 {} 组", inputMigrated, outputMigrated);
        }
    }

    /**
     * 迁移单个流程的一类参数；已有参数行或 JSON 为空时跳过
     *
     * @return 1 表示发生了迁移，0 表示跳过
     */
    private int migrateOne(FlowDefinition def, String paramType, String legacyJson) {
        if (legacyJson == null || legacyJson.trim().isEmpty()) {
            return 0;
        }
        List<ApiParam> existing = apiParamService.getFlowParams(def.getId(), paramType);
        if (existing != null && !existing.isEmpty()) {
            return 0;
        }
        List<ApiParam> rows = apiParamService.parseLegacyParamsJson(def.getId(), paramType, legacyJson);
        if (rows.isEmpty()) {
            return 0;
        }
        apiParamService.saveFlowParams(def.getId(), paramType, rows);
        log.info("[FlowParamMigration] 迁移流程参数: flowId={}, flowCode={}, type={}, rows={}",
                def.getId(), def.getFlowCode(), paramType, rows.size());
        return 1;
    }
}

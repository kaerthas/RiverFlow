package com.riverflow.admin.controller;

import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.riverflow.admin.infra.dynamicds.DynamicDataSourceService;
import com.riverflow.admin.modules.workflow.context.FlowContext;
import com.riverflow.admin.modules.workflow.engine.FlowEngine;
import com.riverflow.admin.modules.workflow.engine.FlowInstanceStarter;
import com.riverflow.admin.modules.workflow.loop.LoopState;
import com.riverflow.admin.service.*;
import com.riverflow.api.entity.*;
import com.riverflow.api.enums.FlowInstanceStatusEnum;
import com.riverflow.api.enums.FlowNodeTypeEnum;
import com.riverflow.api.enums.FlowTaskStatusEnum;
import com.riverflow.api.enums.FlowTaskTypeEnum;
import com.riverflow.common.result.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 工作流管理 Controller
 */
@Slf4j
@RestController
@RequestMapping("/workflow")
public class WorkflowController {

    @Autowired
    private FlowDefinitionService flowDefinitionService;
    @Autowired
    private FlowInstanceService flowInstanceService;
    @Autowired
    private FlowTaskService flowTaskService;
    @Autowired
    private FlowNodeService flowNodeService;
    @Autowired
    private FlowEdgeService flowEdgeService;
    @Autowired
    private FlowLogService flowLogService;
    @Autowired
    private FlowEngine flowEngine;
    @Autowired
    private FlowInstanceStarter flowInstanceStarter;
    @Autowired
    private com.riverflow.admin.modules.workflow.scheduler.FlowCronScheduler flowCronScheduler;
    @Autowired
    private com.riverflow.admin.modules.workflow.loop.LoopValidator loopValidator;
    @Autowired
    private com.riverflow.admin.modules.workflow.validate.FlowValidator flowValidator;
    @Autowired
    private DynamicDataSourceService dynamicDataSourceService;
    @Autowired
    private ApiParamService apiParamService;

    // ==================== 流程定义 ====================

    @GetMapping("/definition/list")
    public R<Page<FlowDefinition>> listDefinitions(
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "size", defaultValue = "10") Integer size,
            @RequestParam(value = "flowCode", required = false) String flowCode,
            @RequestParam(value = "flowName", required = false) String flowName,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestParam(value = "triggerType", required = false) String triggerType,
            @RequestParam(value = "executionMode", required = false) String executionMode,
            @RequestParam(value = "appCode", required = false) String appCode,
            @RequestParam(value = "ungrouped", required = false) Boolean ungrouped,
            @RequestParam(value = "showAllVersions", required = false) Boolean showAllVersions) {

        boolean allVersions = showAllVersions != null && showAllVersions;

        QueryWrapper<FlowDefinition> qw = new QueryWrapper<>();
        qw.eq("del_flag", 0);
        if (flowCode != null && !flowCode.isEmpty()) qw.eq("flow_code", flowCode);
        if (flowName != null && !flowName.isEmpty()) qw.like("flow_name", flowName);
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim();
            qw.and(w -> w.like("flow_code", kw).or().like("flow_name", kw));
        }
        if (status != null) qw.eq("status", status);
        if (triggerType != null && !triggerType.isEmpty()) qw.eq("trigger_type", triggerType);
        if (executionMode != null && !executionMode.isEmpty()) qw.eq("execution_mode", executionMode);
        if (appCode != null && !appCode.isEmpty()) qw.eq("app_code", appCode);
        // 只看未分组流程：app_code 为 NULL 或空串
        if (ungrouped != null && ungrouped) {
            qw.and(w -> w.isNull("app_code").or().eq("app_code", ""));
        }
        qw.orderByDesc("create_time");

        if (allVersions) {
            Page<FlowDefinition> pageParam = new Page<>(page, size);
            return R.ok(flowDefinitionService.page(pageParam, qw));
        }

        // 默认只显示每个 flow_code 的最新版本
        // 由于流程定义数据量通常不大，先全量查询再内存分页
        List<FlowDefinition> allList = flowDefinitionService.list(qw);
        Map<String, FlowDefinition> latestMap = new LinkedHashMap<>();
        for (FlowDefinition def : allList) {
            FlowDefinition existing = latestMap.get(def.getFlowCode());
            if (existing == null || (def.getVersion() != null && existing.getVersion() != null
                    && def.getVersion() > existing.getVersion())) {
                latestMap.put(def.getFlowCode(), def);
            }
        }
        List<FlowDefinition> latestList = new ArrayList<>(latestMap.values());
        latestList.sort(Comparator.comparing(FlowDefinition::getCreateTime).reversed());

        // 手动分页
        int total = latestList.size();
        int fromIndex = (page - 1) * size;
        int toIndex = Math.min(fromIndex + size, total);
        List<FlowDefinition> records = fromIndex < total ? latestList.subList(fromIndex, toIndex) : new ArrayList<>();

        Page<FlowDefinition> resultPage = new Page<>(page, size, total);
        resultPage.setRecords(records);
        return R.ok(resultPage);
    }

    /**
     * 查询某流程编码的所有历史版本
     */
    @GetMapping("/definition/versions")
    public R<List<FlowDefinition>> listVersions(@RequestParam String flowCode) {
        QueryWrapper<FlowDefinition> qw = new QueryWrapper<>();
        qw.eq("flow_code", flowCode).eq("del_flag", 0).orderByDesc("version");
        return R.ok(flowDefinitionService.list(qw));
    }

    @GetMapping("/definition/{id}")
    public R<FlowDefinition> getDefinition(@PathVariable Long id) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");
        def.setInputParamList(apiParamService.getFlowParams(id, ApiParamService.FLOW_PARAM_INPUT));
        def.setOutputParamList(apiParamService.getFlowParams(id, ApiParamService.FLOW_PARAM_OUTPUT));
        return R.ok(def);
    }

    @PostMapping("/definition")
    @Transactional(rollbackFor = Exception.class)
    public R<String> saveDefinition(@RequestBody FlowDefinition definition) {
        if (definition.getId() != null) {
            FlowDefinition exist = flowDefinitionService.getById(definition.getId());
            if (exist != null && exist.getStatus() != null && exist.getStatus() == 1) {
                return R.fail("已发布的流程不可直接修改，请先创建新版本");
            }
            // 编辑已有流程时，若未传 version，保持原值，避免唯一键冲突
            if (definition.getVersion() == null && exist != null) {
                definition.setVersion(exist.getVersion());
            }
            // 编辑已有流程时，若未传字段，保留旧值
            if (exist != null) {
                if (definition.getInputParams() == null) {
                    definition.setInputParams(exist.getInputParams());
                }
                if (definition.getOutputParams() == null) {
                    definition.setOutputParams(exist.getOutputParams());
                }
                if (definition.getResultScriptId() == null) {
                    definition.setResultScriptId(exist.getResultScriptId());
                }
                if (definition.getResultContentType() == null) {
                    definition.setResultContentType(exist.getResultContentType());
                }
                if (definition.getExecutionMode() == null || definition.getExecutionMode().isEmpty()) {
                    definition.setExecutionMode(exist.getExecutionMode());
                }
                if (definition.getTriggerType() == null || definition.getTriggerType().isEmpty()) {
                    definition.setTriggerType(exist.getTriggerType());
                }
                if (definition.getTriggerConfig() == null || definition.getTriggerConfig().isEmpty()) {
                    definition.setTriggerConfig(exist.getTriggerConfig());
                }
                if (definition.getItemCode() == null || definition.getItemCode().isEmpty()) {
                    definition.setItemCode(exist.getItemCode());
                }
                // 设计器等入口保存时不传 appCode，需保留原归属；
                // 列表页编辑弹窗传空字符串表示清除归属（空串会正常落库）
                if (definition.getAppCode() == null) {
                    definition.setAppCode(exist.getAppCode());
                }
            }
        }
        if (definition.getVersion() == null) {
            definition.setVersion(1);
        }
        // 执行模式校验与默认值
        if (definition.getExecutionMode() == null || definition.getExecutionMode().isEmpty()) {
            definition.setExecutionMode("ASYNC");
        }
        if (!"ASYNC".equals(definition.getExecutionMode()) && !"SYNC".equals(definition.getExecutionMode())) {
            return R.fail("执行模式只能是 ASYNC 或 SYNC");
        }
        // 触发方式默认值：新建流程默认手动触发
        if (definition.getTriggerType() == null || definition.getTriggerType().isEmpty()) {
            definition.setTriggerType("manual");
        }
        String cronError = validateCronConfig(definition);
        if (cronError != null) {
            return R.fail(cronError);
        }
        flowDefinitionService.saveOrUpdate(definition);
        // 流程入参/出参存 wf_api_param：null=不改动（设计器等入口不传），空列表=清空
        if (definition.getInputParamList() != null) {
            apiParamService.saveFlowParams(definition.getId(), ApiParamService.FLOW_PARAM_INPUT, definition.getInputParamList());
        }
        if (definition.getOutputParamList() != null) {
            apiParamService.saveFlowParams(definition.getId(), ApiParamService.FLOW_PARAM_OUTPUT, definition.getOutputParamList());
        }
        return R.ok(String.valueOf(definition.getId()));
    }

    /**
     * 定时触发的 cron 表达式校验：triggerType=cron 时必须配置合法的 cron 表达式
     */
    private String validateCronConfig(FlowDefinition definition) {
        if (!"cron".equals(definition.getTriggerType())) {
            return null;
        }
        String cron = definition.getTriggerConfig();
        if (cron == null || cron.trim().isEmpty()) {
            return "定时触发必须配置 cron 表达式";
        }
        if (!CronExpression.isValidExpression(cron.trim())) {
            return "cron 表达式不合法: " + cron;
        }
        definition.setTriggerConfig(cron.trim());
        return null;
    }

    /**
     * 预览 cron 表达式未来几次的执行时间（支持 6 段 Quartz 风格表达式）
     */
    @GetMapping("/definition/cron/preview")
    public R<List<String>> previewCron(@RequestParam String expression,
                                       @RequestParam(value = "count", defaultValue = "5") Integer count) {
        if (expression == null || expression.trim().isEmpty()) {
            return R.fail("cron 表达式不能为空");
        }
        if (!CronExpression.isValidExpression(expression.trim())) {
            return R.fail("cron 表达式不合法: " + expression);
        }
        CronExpression cron = CronExpression.parse(expression.trim());
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        List<String> times = new ArrayList<>();
        LocalDateTime next = LocalDateTime.now();
        int limit = Math.min(Math.max(count, 1), 20);
        for (int i = 0; i < limit && next != null; i++) {
            next = cron.next(next);
            if (next != null) {
                times.add(next.format(formatter));
            }
        }
        return R.ok(times);
    }

    @PostMapping("/definition/{id}/validate")
    public R<Void> validateDefinition(@PathVariable Long id) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");
        List<FlowNode> nodes = flowNodeService.getNodesByFlowId(id);
        List<String> errors = flowValidator.validate(nodes);
        if (!errors.isEmpty()) {
            return R.fail(String.join("; ", errors));
        }
        return R.ok();
    }

    @PutMapping("/definition/{id}/publish")
    @Transactional(rollbackFor = Exception.class)
    public R<String> publishDefinition(@PathVariable Long id) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");

        String cronError = validateCronConfig(def);
        if (cronError != null) return R.fail(cronError);

        List<FlowNode> nodes = flowNodeService.getNodesByFlowId(id);

        // 同步流程发布前校验：不能包含 timer 节点
        if ("SYNC".equals(def.getExecutionMode())) {
            boolean hasTimer = nodes.stream().anyMatch(n -> "timer".equals(n.getNodeType()));
            if (hasTimer) {
                return R.fail("同步流程不能包含定时(timer)节点，请修改流程图后重新发布");
            }
        }

        // 发布前校验：DB 节点 SQL 占位符必须在输入映射中配置
        if (def.getStatus() == null || def.getStatus() != 1) {
            List<String> errors = flowValidator.validate(nodes);
            if (!errors.isEmpty()) {
                return R.fail(String.join("; ", errors));
            }
        }

        if (def.getStatus() != null && def.getStatus() == 1) {
            // 已经是已发布状态，直接返回当前ID
            return R.ok(String.valueOf(def.getId()));
        }

        if (def.getStatus() != null && def.getStatus() == 0) {
            // 草稿状态：直接发布（若版本号未设置则自动递增）
            if (def.getVersion() == null || def.getVersion() == 0) {
                Integer maxVersion = flowDefinitionService.getMaxVersion(def.getFlowCode());
                def.setVersion((maxVersion == null ? 0 : maxVersion) + 1);
            }
            // 继承当前已发布版本的定时开关状态，避免发布新版本后定时任务意外停止
            if ("cron".equals(def.getTriggerType())) {
                FlowDefinition published = flowDefinitionService.getLatestPublished(def.getFlowCode());
                if (published != null && !published.getId().equals(def.getId())) {
                    def.setCronEnabled(published.getCronEnabled());
                }
            }
            def.setStatus(1);
            def.setUpdateTime(LocalDateTime.now());
            flowDefinitionService.updateById(def);
            // 将同流程的其他已发布版本下线，保证同一时刻只有一个已发布版本
            offlineOtherPublishedVersions(def.getFlowCode(), def.getId());
            return R.ok(String.valueOf(def.getId()));
        }

        // 下线状态(status=2) 或其他状态：复制为新版本再发布
        Long newId = flowDefinitionService.copyAsNewVersion(id);
        FlowDefinition newDef = flowDefinitionService.getById(newId);
        newDef.setStatus(1);
        newDef.setUpdateTime(LocalDateTime.now());
        flowDefinitionService.updateById(newDef);
        // 将同流程的其他已发布版本下线，保证同一时刻只有一个已发布版本
        offlineOtherPublishedVersions(newDef.getFlowCode(), newDef.getId());
        return R.ok(String.valueOf(newId));
    }

    @PutMapping("/definition/{id}/offline")
    public R<Void> offlineDefinition(@PathVariable Long id) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");
        def.setStatus(2);
        flowDefinitionService.updateById(def);
        return R.ok();
    }

    /**
     * 定时任务启停：仅对已发布的 cron 流程生效。
     * 启用时校验 cron 表达式；切换后立即刷新本节点调度注册（其他节点最迟 30 秒下一轮刷新生效）。
     */
    @PutMapping("/definition/{id}/cron-status")
    public R<Void> updateCronStatus(@PathVariable Long id, @RequestParam("enabled") boolean enabled) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");
        if (!"cron".equals(def.getTriggerType())) return R.fail("仅定时触发的流程支持启停控制");
        if (def.getStatus() == null || def.getStatus() != 1) return R.fail("流程未发布，无法操作定时任务");
        if (enabled) {
            String cronError = validateCronConfig(def);
            if (cronError != null) return R.fail(cronError);
        }
        def.setCronEnabled(enabled ? 1 : 0);
        def.setUpdateTime(LocalDateTime.now());
        flowDefinitionService.updateById(def);
        flowCronScheduler.refreshCronTasks();
        return R.ok();
    }

    /**
     * 将同流程编码下除指定版本外的其他已发布版本下线
     */
    private void offlineOtherPublishedVersions(String flowCode, Long excludeId) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<FlowDefinition> updateWrapper =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        updateWrapper.eq("flow_code", flowCode)
                .eq("status", 1)
                .ne("id", excludeId)
                .set("status", 2)
                .set("update_time", LocalDateTime.now());
        flowDefinitionService.update(updateWrapper);
    }

    @DeleteMapping("/definition/{id}")
    public R<Void> deleteDefinition(@PathVariable Long id) {
        FlowDefinition def = flowDefinitionService.getById(id);
        if (def == null) return R.fail("流程定义不存在");
        // 只允许删除草稿或已下线的版本
        if (def.getStatus() != null && def.getStatus() == 1) {
            return R.fail("已发布的流程版本不可删除");
        }
        flowDefinitionService.removeById(id);
        return R.ok();
    }

    /**
     * 复制指定版本为新草稿
     */
    @PostMapping("/definition/{id}/copy")
    public R<String> copyAsNewVersion(@PathVariable Long id) {
        Long newId = flowDefinitionService.copyAsNewVersion(id);
        return R.ok(String.valueOf(newId));
    }

    /**
     * 复制指定流程为全新流程（新流程编码，草稿状态）
     */
    @PostMapping("/definition/{id}/duplicate")
    public R<String> duplicateDefinition(@PathVariable Long id, @RequestBody Map<String, String> body) {
        try {
            Long newId = flowDefinitionService.duplicateAsNewFlow(id,
                    body.get("flowCode"), body.get("flowName"));
            return R.ok(String.valueOf(newId));
        } catch (RuntimeException e) {
            return R.fail(e.getMessage());
        }
    }

    // ==================== 流程节点与边 ====================

    @GetMapping("/definition/{flowId}/nodes")
    public R<List<FlowNode>> getNodes(@PathVariable Long flowId) {
        return R.ok(flowNodeService.getNodesByFlowId(flowId));
    }

    @GetMapping("/definition/{flowId}/edges")
    public R<List<FlowEdge>> getEdges(@PathVariable Long flowId) {
        return R.ok(flowEdgeService.getEdgesByFlowId(flowId));
    }

    @PostMapping("/definition/{flowId}/save-graph")
    @Transactional(rollbackFor = Exception.class)
    public R<Void> saveGraph(@PathVariable Long flowId, @RequestBody com.alibaba.fastjson2.JSONObject request) {
        FlowDefinition def = flowDefinitionService.getById(flowId);
        if (def == null) return R.fail("流程定义不存在");
        if (def.getStatus() != null && def.getStatus() == 1) {
            return R.fail("已发布的流程不可修改，请先创建新版本");
        }

        com.alibaba.fastjson2.JSONArray nodes = request.getJSONArray("nodes");

        // 循环结构校验
        List<FlowNode> nodeListForValidate = new ArrayList<>();
        List<FlowEdge> edgeListForValidate = new ArrayList<>();
        if (nodes != null) {
            for (int i = 0; i < nodes.size(); i++) {
                com.alibaba.fastjson2.JSONObject nodeJson = nodes.getJSONObject(i);
                FlowNode node = new FlowNode();
                node.setNodeId(nodeJson.getString("id"));
                node.setNodeName(extractNodeName(nodeJson));
                node.setNodeType(nodeJson.getString("type"));
                node.setConfigJson(nodeJson.getJSONObject("properties") != null ?
                        nodeJson.getJSONObject("properties").toJSONString() : null);
                nodeListForValidate.add(node);
            }
        }
        com.alibaba.fastjson2.JSONArray edgesForValidate = request.getJSONArray("edges");
        if (edgesForValidate != null) {
            for (int i = 0; i < edgesForValidate.size(); i++) {
                com.alibaba.fastjson2.JSONObject edgeJson = edgesForValidate.getJSONObject(i);
                FlowEdge edge = new FlowEdge();
                edge.setSourceNode(edgeJson.getString("sourceNodeId"));
                edge.setTargetNode(edgeJson.getString("targetNodeId"));
                edgeListForValidate.add(edge);
            }
        }
        loopValidator.validate(nodeListForValidate, edgeListForValidate);

        // 同步流程校验：不能包含 timer 节点
        if ("SYNC".equals(def.getExecutionMode()) && nodes != null) {
            for (int i = 0; i < nodes.size(); i++) {
                com.alibaba.fastjson2.JSONObject nodeJson = nodes.getJSONObject(i);
                if ("timer".equals(nodeJson.getString("type"))) {
                    return R.fail("同步流程不支持定时(timer)节点，请删除后保存");
                }
            }
        }

        // 保存节点（物理删除旧记录，避免唯一键冲突）
        flowNodeService.physicalDeleteByFlowId(flowId);
        if (nodes != null && !nodes.isEmpty()) {
            List<FlowNode> nodeList = new ArrayList<>();
            for (int i = 0; i < nodes.size(); i++) {
                com.alibaba.fastjson2.JSONObject nodeJson = nodes.getJSONObject(i);
                FlowNode node = new FlowNode();
                node.setFlowId(flowId);
                node.setNodeId(nodeJson.getString("id"));
                node.setNodeName(extractNodeName(nodeJson));
                node.setNodeType(nodeJson.getString("type"));

                // properties 整体序列化为 configJson
                com.alibaba.fastjson2.JSONObject props = nodeJson.getJSONObject("properties");
                if (props != null) {
                    node.setConfigJson(props.toJSONString());
                    if (node.getNodeName() == null) {
                        node.setNodeName(props.getString("name"));
                    }
                    // 提取输入/输出映射（前端以JSON字符串存储）
                    if (props.containsKey("inputMapping")) {
                        node.setInputMapping(props.getString("inputMapping"));
                    }
                    if (props.containsKey("outputMapping")) {
                        node.setOutputMapping(props.getString("outputMapping"));
                    }
                    // 提取超时和重试（兼容API/DB节点配置）
                    if (props.containsKey("timeout")) {
                        node.setTimeout(props.getIntValue("timeout"));
                    }
                    if (props.containsKey("retryTimes")) {
                        node.setRetryTimes(props.getIntValue("retryTimes"));
                    }
                }

                // x, y 坐标
                Object x = nodeJson.get("x");
                Object y = nodeJson.get("y");
                if (x != null) node.setXCoordinate(new java.math.BigDecimal(x.toString()));
                if (y != null) node.setYCoordinate(new java.math.BigDecimal(y.toString()));

                node.setSortNo(i);
                node.setDelFlag(0);
                nodeList.add(node);
            }
            // 去重：同一个 flow_id + node_id 只保留一条（防止前端数据异常）
            Map<String, FlowNode> nodeMap = new java.util.LinkedHashMap<>();
            for (FlowNode n : nodeList) {
                nodeMap.put(n.getNodeId(), n);
            }
            flowNodeService.saveBatch(new ArrayList<>(nodeMap.values()));
        }

        // 保存边（物理删除旧记录，避免唯一键冲突）
        flowEdgeService.physicalDeleteByFlowId(flowId);
        com.alibaba.fastjson2.JSONArray edges = request.getJSONArray("edges");
        if (edges != null && !edges.isEmpty()) {
            List<FlowEdge> edgeList = new ArrayList<>();
            for (int i = 0; i < edges.size(); i++) {
                com.alibaba.fastjson2.JSONObject edgeJson = edges.getJSONObject(i);
                FlowEdge edge = new FlowEdge();
                edge.setFlowId(flowId);
                edge.setEdgeId(edgeJson.getString("id"));
                edge.setSourceNode(edgeJson.getString("sourceNodeId"));
                edge.setTargetNode(edgeJson.getString("targetNodeId"));

                com.alibaba.fastjson2.JSONObject props = edgeJson.getJSONObject("properties");
                if (props != null) {
                    edge.setConditionType(props.getString("conditionType"));
                    edge.setConditionExpression(props.getString("conditionExpression"));
                }

                edge.setPriority(i);
                edge.setDelFlag(0);
                edgeList.add(edge);
            }
            flowEdgeService.saveBatch(edgeList);
        }

        return R.ok();
    }

    /**
     * 提取节点显示名：LogicFlow 的 text 是对象 {x, y, value}，取 value；
     * text 为字符串时直接使用；为空则回退 properties.name
     */
    private String extractNodeName(com.alibaba.fastjson2.JSONObject nodeJson) {
        Object text = nodeJson.get("text");
        if (text instanceof com.alibaba.fastjson2.JSONObject) {
            String value = ((com.alibaba.fastjson2.JSONObject) text).getString("value");
            if (value != null && !value.isEmpty()) {
                return value;
            }
        } else if (text instanceof String && !((String) text).isEmpty()) {
            return (String) text;
        }
        com.alibaba.fastjson2.JSONObject props = nodeJson.getJSONObject("properties");
        return props != null ? props.getString("name") : null;
    }

    // ==================== 流程实例 ====================

    @GetMapping("/instance/list")
    public R<Page<FlowInstance>> listInstances(
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "size", defaultValue = "10") Integer size,
            @RequestParam(value = "flowCode", required = false) String flowCode,
            @RequestParam(value = "status", required = false) String status) {
        Page<FlowInstance> pageParam = new Page<>(page, size);
        QueryWrapper<FlowInstance> qw = new QueryWrapper<>();
        if (flowCode != null && !flowCode.isEmpty()) qw.eq("flow_code", flowCode);
        if (status != null && !status.isEmpty()) qw.eq("status", status);
        qw.orderByDesc("create_time");
        return R.ok(flowInstanceService.page(pageParam, qw));
    }

    @GetMapping("/instance/{id}")
    public R<FlowInstance> getInstance(@PathVariable Long id) {
        return R.ok(flowInstanceService.getById(id));
    }

    @PostMapping("/instance/{flowId}/start")
    public R<String> startInstance(@PathVariable Long flowId,
                                  @RequestParam(value = "businessKey", required = false) String businessKey,
                                  @RequestParam(value = "itemCode", required = false) String itemCode) {
        FlowDefinition def = flowDefinitionService.getById(flowId);
        if (def == null) return R.fail("流程定义不存在");
        if (def.getStatus() != 1) return R.fail("流程未发布，无法启动");

        // businessKey 为可选参数，为空时生成默认值，避免写入上下文时 NPE
        if (businessKey == null || businessKey.isEmpty()) {
            businessKey = "MANUAL_" + System.currentTimeMillis();
        }
        FlowInstance instance = flowInstanceStarter.start(def, businessKey, itemCode, "manual");
        return R.ok(String.valueOf(instance.getId()));
    }

    @PutMapping("/instance/{id}/terminate")
    public R<Void> terminateInstance(@PathVariable Long id) {
        FlowInstance instance = flowInstanceService.getById(id);
        if (instance == null) return R.fail("实例不存在");
        instance.setStatus(FlowInstanceStatusEnum.TERMINATED.getCode());
        instance.setEndTime(LocalDateTime.now());
        flowInstanceService.updateById(instance);
        return R.ok();
    }

    @PutMapping("/instance/{id}/suspend")
    public R<Void> suspendInstance(@PathVariable Long id) {
        FlowInstance instance = flowInstanceService.getById(id);
        if (instance == null) return R.fail("实例不存在");
        if (!FlowInstanceStatusEnum.RUNNING.getCode().equals(instance.getStatus())) {
            return R.fail("仅运行中的实例可手动挂起");
        }
        instance.setStatus(FlowInstanceStatusEnum.SUSPENDED.getCode());
        instance.setUpdateTime(LocalDateTime.now());
        flowInstanceService.updateById(instance);
        return R.ok();
    }

    @PostMapping("/instance/{instanceId}/resume")
    public R<String> resumeInstance(@PathVariable Long instanceId) {
        FlowInstance instance = flowInstanceService.getById(instanceId);
        if (instance == null) return R.fail("实例不存在");
        if (!FlowInstanceStatusEnum.SUSPENDED.getCode().equals(instance.getStatus())) {
            return R.fail("实例不是挂起状态，无法继续");
        }
        return doResumeOrRetry(instance, "继续执行");
    }

    @PostMapping("/instance/{instanceId}/retry")
    public R<String> retryInstance(@PathVariable Long instanceId) {
        FlowInstance instance = flowInstanceService.getById(instanceId);
        if (instance == null) return R.fail("实例不存在");
        if (!FlowInstanceStatusEnum.FAILED.getCode().equals(instance.getStatus())) {
            return R.fail("实例不是失败状态，无法重试");
        }
        return doResumeOrRetry(instance, "重试");
    }

    private R<String> doResumeOrRetry(FlowInstance instance, String actionName) {
        // 1. 恢复实例状态
        instance.setStatus(FlowInstanceStatusEnum.RUNNING.getCode());
        instance.setUpdateTime(LocalDateTime.now());
        flowInstanceService.updateById(instance);

        // 2. 获取流程图（始终使用实例绑定的版本定义）
        List<FlowNode> nodes = flowNodeService.getNodesByFlowId(instance.getFlowId());
        List<FlowEdge> edges = flowEdgeService.getEdgesByFlowId(instance.getFlowId());

        FlowNode currentNode = nodes.stream()
                .filter(n -> n.getNodeId().equals(instance.getCurrentNodeId()))
                .findFirst().orElse(null);
        if (currentNode == null) return R.fail("当前节点不存在");

        // 3. 将当前节点的失败任务重置为待执行（如果存在）
        FlowTask latestTask = flowTaskService.getOne(
                new QueryWrapper<FlowTask>()
                        .eq("instance_id", instance.getId())
                        .eq("node_id", currentNode.getNodeId())
                        .orderByDesc("create_time")
                        .last("LIMIT 1")
        );
        if (latestTask != null && FlowTaskStatusEnum.FAIL.getCode().equals(latestTask.getStatus())) {
            latestTask.setStatus(FlowTaskStatusEnum.PENDING.getCode());
            latestTask.setErrorMsg(null);
            latestTask.setEndTime(null);
            latestTask.setNextExecuteTime(null);
            flowTaskService.updateById(latestTask);
        }

        // 4. 触发执行
        flowEngine.executeNode(instance, currentNode, edges, nodes);
        return R.ok(actionName + "完成");
    }

    // ==================== 流程执行（手动推进）====================

    @PostMapping("/instance/{instanceId}/execute")
    public R<String> executeInstance(@PathVariable Long instanceId) {
        FlowInstance instance = flowInstanceService.getById(instanceId);
        if (instance == null) return R.fail("实例不存在");

        List<FlowNode> nodes = flowNodeService.getNodesByFlowId(instance.getFlowId());
        List<FlowEdge> edges = flowEdgeService.getEdgesByFlowId(instance.getFlowId());

        FlowNode currentNode = nodes.stream()
                .filter(n -> n.getNodeId().equals(instance.getCurrentNodeId()))
                .findFirst().orElse(null);

        if (currentNode == null) return R.fail("当前节点不存在");

        flowEngine.executeNode(instance, currentNode, edges, nodes);
        return R.ok("执行完成");
    }

    @GetMapping("/instance/{instanceId}/tasks")
    public R<List<FlowTask>> getInstanceTasks(@PathVariable Long instanceId) {
        return R.ok(flowTaskService.list(new QueryWrapper<FlowTask>()
                .eq("instance_id", instanceId).orderByAsc("create_time")));
    }

    /**
     * 查询循环节点执行进度
     */
    @GetMapping("/instance/{instanceId}/loop-progress")
    public R<Map<String, Object>> getLoopProgress(@PathVariable Long instanceId,
                                                   @RequestParam String loopNodeId) {
        FlowInstance instance = flowInstanceService.getById(instanceId);
        if (instance == null) {
            return R.fail("实例不存在");
        }

        FlowContext context = FlowContext.fromJson(instance.getContextJson());
        LoopState state = LoopState.from(context.getGlobal(LoopState.key(loopNodeId)));

        boolean isParallel = state != null && state.isParallel();
        int total = state != null ? state.getTotal() : 0;
        int currentIndex = state != null ? state.getIndex() : 0;

        List<FlowTask> iterationTasks;
        if (isParallel) {
            iterationTasks = flowTaskService.listByInstanceIdAndLoopNodeIdAndTaskType(
                    instanceId, loopNodeId, FlowTaskTypeEnum.LOOP_ITERATION.getCode());
        } else {
            // 串行模式：入口节点任务被合并复用，按 loop_node_id 查询即可
            iterationTasks = flowTaskService.list(
                    new QueryWrapper<FlowTask>()
                            .eq("instance_id", instanceId)
                            .eq("loop_node_id", loopNodeId)
                            .orderByAsc("create_time")
            );
        }

        long completedCount = 0;
        long failedCount = 0;
        long runningCount = 0;
        long pendingCount = 0;
        for (FlowTask task : iterationTasks) {
            String status = task.getStatus();
            if (FlowTaskStatusEnum.SUCCESS.getCode().equals(status)) {
                completedCount++;
            } else if (FlowTaskStatusEnum.FAIL.getCode().equals(status)) {
                failedCount++;
            } else if (FlowTaskStatusEnum.RUNNING.getCode().equals(status)) {
                runningCount++;
            } else if (FlowTaskStatusEnum.PENDING.getCode().equals(status)) {
                pendingCount++;
            }
        }
        if (!isParallel && state != null) {
            // 串行进度以 LoopState 为准
            completedCount = Math.min(state.getResults() != null ? state.getResults().size() : 0, total);
        }
        int progress = total > 0 ? (int) ((completedCount * 100) / total) : 0;

        Map<String, Object> result = new HashMap<>();
        result.put("loopNodeId", loopNodeId);
        result.put("parallel", isParallel);
        result.put("total", total);
        result.put("currentIndex", currentIndex);
        result.put("progress", progress);
        result.put("completed", completedCount);
        result.put("failed", failedCount);
        result.put("running", runningCount);
        result.put("pending", pendingCount);
        result.put("batchNo", state != null ? state.getBatchNo() : null);

        List<Map<String, Object>> iterations = new ArrayList<>();
        for (FlowTask task : iterationTasks) {
            Map<String, Object> item = new HashMap<>();
            item.put("taskId", task.getId());
            item.put("taskType", task.getTaskType());
            item.put("iterationIndex", task.getIterationIndex());
            item.put("nodeId", task.getNodeId());
            item.put("nodeName", task.getNodeName());
            item.put("status", task.getStatus());
            item.put("executeCount", task.getExecuteCount());
            item.put("startTime", task.getStartTime());
            item.put("endTime", task.getEndTime());
            item.put("errorMsg", task.getErrorMsg());
            iterations.add(item);
        }
        result.put("iterations", iterations);

        return R.ok(result);
    }

    @GetMapping("/instance/{instanceId}/logs")
    public R<Page<FlowLog>> getInstanceLogs(
            @PathVariable Long instanceId,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "size", defaultValue = "5") Integer size) {
        Page<FlowLog> pageParam = new Page<>(page, size);
        QueryWrapper<FlowLog> qw = new QueryWrapper<>();
        qw.eq("instance_id", instanceId);
        qw.eq("del_flag", 0);
        qw.orderByDesc("create_time");
        qw.orderByDesc("id");
        return R.ok(flowLogService.page(pageParam, qw));
    }

    /**
     * 解析SQL语句的返回字段列表
     * 用于前端DB节点配置时，自动提取SELECT返回的列名
     */
    @PostMapping("/node/parse-sql-columns")
    public R<List<Map<String, String>>> parseSqlColumns(@RequestBody com.alibaba.fastjson2.JSONObject request) {
        String dsCode = request.getString("dsCode");
        String sql = request.getString("sql");
        if (sql == null || sql.trim().isEmpty()) {
            return R.fail("SQL不能为空");
        }

        // 替换 #{xxx} SpEL 占位符，避免解析执行时报错
        String testSql = sql.replaceAll("#\\{[^}]+}", "'__placeholder__'");

        DataSource dataSource = dynamicDataSourceService.resolveDataSource(dsCode);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(testSql)) {

            ResultSetMetaData meta = null;
            try {
                meta = ps.getMetaData();
            } catch (Exception e) {
                log.debug("PreparedStatement.getMetaData() 不支持，退回到 executeQuery");
            }

            if (meta == null) {
                try (ResultSet rs = ps.executeQuery()) {
                    meta = rs.getMetaData();
                }
            }

            List<Map<String, String>> columns = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                Map<String, String> col = new LinkedHashMap<>();
                col.put("name", meta.getColumnLabel(i));      // 列别名（或列名）
                col.put("dbName", meta.getColumnName(i));     // 数据库原始列名
                col.put("type", meta.getColumnTypeName(i));   // 数据类型
                columns.add(col);
            }
            return R.ok(columns);
        } catch (Exception e) {
            log.error("SQL字段解析失败: {}", testSql, e);
            return R.fail("SQL字段解析失败: " + e.getMessage());
        }
    }

    /**
     * 图保存请求
     */
    @lombok.Data
    public static class GraphSaveRequest {
        private String graphJson;
        private List<FlowNode> nodes;
        private List<FlowEdge> edges;
    }
}

package com.riverflow.admin.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.riverflow.admin.mapper.ApiParamMapper;
import com.riverflow.admin.service.ApiParamService;
import com.riverflow.api.entity.ApiParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class ApiParamServiceImpl extends ServiceImpl<ApiParamMapper, ApiParam> implements ApiParamService {

    private static final String OWNER_API = "api";
    private static final String OWNER_FLOW = "flow";

    @Override
    public List<ApiParam> getParamsByApiId(Long apiId) {
        return baseMapper.selectByApiId(apiId);
    }

    @Override
    public List<ApiParam> getFlowParams(Long flowId, String paramType) {
        if (flowId == null) {
            return new ArrayList<>();
        }
        return list(new QueryWrapper<ApiParam>()
                .eq("owner_type", OWNER_FLOW)
                .eq("api_id", flowId)
                .eq("param_type", paramType)
                .orderByAsc("sort_no"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveFlowParams(Long flowId, String paramType, List<ApiParam> params) {
        // 现有有效行（逻辑删除字段由 @TableLogic 自动过滤）
        List<ApiParam> existing = getFlowParams(flowId, paramType);
        Set<Long> existingIds = new HashSet<>();
        for (ApiParam e : existing) {
            existingIds.add(e.getId());
        }

        List<ApiParam> validParams = new ArrayList<>();
        if (params != null) {
            for (ApiParam p : params) {
                if (p.getParamKey() != null && !p.getParamKey().trim().isEmpty()) {
                    validParams.add(p);
                }
            }
        }

        // 第一轮：已有行按ID更新、新行插入，建立 clientId -> 真实ID 映射
        Map<String, Long> clientIdMap = new HashMap<>();
        Set<Long> keptIds = new HashSet<>();
        int sort = 1;
        for (ApiParam p : validParams) {
            p.setApiId(flowId);
            p.setOwnerType(OWNER_FLOW);
            p.setParamType(paramType);
            p.setDelFlag(0);
            if (p.getSortNo() == null || p.getSortNo() <= 0) {
                p.setSortNo(sort);
            }
            sort++;
            if (p.getId() != null && existingIds.contains(p.getId())) {
                update(new UpdateWrapper<ApiParam>()
                        .eq("id", p.getId())
                        .set("param_key", p.getParamKey())
                        .set("param_name", p.getParamName())
                        .set("data_type", p.getDataType())
                        .set("default_value", p.getDefaultValue())
                        .set("sort_no", p.getSortNo()));
            } else {
                p.setId(null);
                p.setParentId(0L);
                save(p);
            }
            keptIds.add(p.getId());
            if (p.getClientId() != null && !p.getClientId().isEmpty()) {
                clientIdMap.put(p.getClientId(), p.getId());
            }
        }

        // 本次保存移除的行：物理删除，不留逻辑删除垃圾
        for (ApiParam e : existing) {
            if (!keptIds.contains(e.getId())) {
                baseMapper.physicalDeleteById(e.getId());
            }
        }

        // 第二轮：按 parentClientId 全量回填 parent_id（父级关系可能变化，顶级行归 0）
        for (ApiParam p : validParams) {
            Long realParentId = 0L;
            String parentClientId = p.getParentClientId();
            if (parentClientId != null && !parentClientId.isEmpty() && !"0".equals(parentClientId)) {
                Long mapped = clientIdMap.get(parentClientId);
                if (mapped != null) {
                    realParentId = mapped;
                }
            }
            update(new UpdateWrapper<ApiParam>()
                    .eq("id", p.getId())
                    .set("parent_id", realParentId));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void copyFlowParams(Long sourceFlowId, Long targetFlowId) {
        List<ApiParam> sourceParams = list(new QueryWrapper<ApiParam>()
                .eq("owner_type", OWNER_FLOW)
                .eq("api_id", sourceFlowId)
                .orderByAsc("sort_no"));
        if (sourceParams == null || sourceParams.isEmpty()) {
            return;
        }
        // 第一轮：逐行复制，记录 旧ID -> 旧parentId 与 旧ID -> 新行
        Map<Long, Long> oldParentMap = new HashMap<>();
        Map<Long, ApiParam> copies = new LinkedHashMap<>();
        for (ApiParam src : sourceParams) {
            oldParentMap.put(src.getId(), src.getParentId());
            ApiParam copy = new ApiParam();
            copy.setApiId(targetFlowId);
            copy.setOwnerType(src.getOwnerType());
            copy.setParamType(src.getParamType());
            copy.setParamKey(src.getParamKey());
            copy.setParamName(src.getParamName());
            copy.setDataType(src.getDataType());
            copy.setIsRequired(src.getIsRequired());
            copy.setDefaultValue(src.getDefaultValue());
            copy.setSortNo(src.getSortNo());
            copy.setParentId(0L);
            copy.setDelFlag(0);
            save(copy);
            copies.put(src.getId(), copy);
        }
        // 第二轮：按旧 parent_id 回填新 parent_id
        for (Map.Entry<Long, ApiParam> entry : copies.entrySet()) {
            Long oldParentId = oldParentMap.get(entry.getKey());
            if (oldParentId == null || oldParentId == 0L) {
                continue;
            }
            ApiParam parentCopy = copies.get(oldParentId);
            if (parentCopy == null) {
                continue;
            }
            update(new UpdateWrapper<ApiParam>()
                    .eq("id", entry.getValue().getId())
                    .set("parent_id", parentCopy.getId()));
        }
    }

    @Override
    public Map<String, Object> buildFlowDefaultVars(Long flowId) {
        List<ApiParam> params = getFlowParams(flowId, FLOW_PARAM_INPUT);
        if (params == null || params.isEmpty()) {
            return new HashMap<>();
        }
        return buildNestedMap(params, 0L);
    }

    /**
     * 参数行 -> 嵌套默认值 Map（递归组装 object/array 子级）
     */
    private Map<String, Object> buildNestedMap(List<ApiParam> params, Long parentId) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (ApiParam p : params) {
            Long pid = p.getParentId() == null ? 0L : p.getParentId();
            if (!pid.equals(parentId)) {
                continue;
            }
            if (p.getParamKey() == null || p.getParamKey().isEmpty()) {
                continue;
            }
            String dataType = p.getDataType() == null ? "string" : p.getDataType();
            if ("object".equals(dataType)) {
                result.put(p.getParamKey(), buildNestedMap(params, p.getId()));
            } else if ("array".equals(dataType)) {
                Map<String, Object> child = buildNestedMap(params, p.getId());
                List<Object> arr = new ArrayList<>();
                if (!child.isEmpty()) {
                    arr.add(child);
                }
                result.put(p.getParamKey(), arr);
            } else {
                result.put(p.getParamKey(), convertDefaultValue(p.getDefaultValue(), dataType));
            }
        }
        return result;
    }

    /**
     * 默认值字符串按数据类型转换，与前端 convertParamValue 行为一致
     */
    private Object convertDefaultValue(String value, String dataType) {
        try {
            switch (dataType) {
                case "int":
                    return value == null || value.isEmpty() ? 0 : Integer.parseInt(value.trim());
                case "long":
                    return value == null || value.isEmpty() ? 0L : Long.parseLong(value.trim());
                case "double":
                    return value == null || value.isEmpty() ? 0D : Double.parseDouble(value.trim());
                case "boolean":
                    return "true".equalsIgnoreCase(value) || "1".equals(value);
                default:
                    return value == null ? "" : value;
            }
        } catch (NumberFormatException e) {
            log.warn("流程参数默认值类型转换失败，按原字符串使用: value={}, dataType={}", value, dataType);
            return value;
        }
    }

    @Override
    public int purgeLogicalRemoved() {
        return baseMapper.physicalDeleteLogicalRemoved();
    }

    @Override
    public List<ApiParam> parseLegacyParamsJson(Long flowId, String paramType, String json) {
        List<ApiParam> result = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return result;
        }
        try {
            JSONObject obj = JSON.parseObject(json);
            if (obj == null) {
                return result;
            }
            int[] seq = {0};
            flattenLegacyObject(obj, paramType, null, result, seq);
        } catch (Exception e) {
            log.warn("解析旧格式流程参数JSON失败: flowId={}, paramType={}, json={}", flowId, paramType, json, e);
        }
        return result;
    }

    /**
     * 旧格式扁平 JSON 递归展开为参数行，嵌套关系以 clientId/parentClientId 表达。
     * 类型推断与前端 flattenObjectToTable 一致：整数->int，小数->double，布尔->boolean。
     */
    private void flattenLegacyObject(JSONObject obj, String paramType, String parentClientId, List<ApiParam> result, int[] seq) {
        int order = 1;
        for (Map.Entry<String, Object> entry : obj.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            ApiParam row = new ApiParam();
            row.setParamKey(key);
            row.setParamType(paramType);
            row.setOwnerType(OWNER_FLOW);
            row.setParentId(0L);
            row.setSortNo(order++);
            row.setClientId("c" + (++seq[0]));
            row.setParentClientId(parentClientId);

            if (value instanceof JSONObject) {
                row.setDataType("object");
                result.add(row);
                flattenLegacyObject((JSONObject) value, paramType, row.getClientId(), result, seq);
            } else if (value instanceof com.alibaba.fastjson2.JSONArray) {
                row.setDataType("array");
                result.add(row);
                com.alibaba.fastjson2.JSONArray arr = (com.alibaba.fastjson2.JSONArray) value;
                if (!arr.isEmpty() && arr.get(0) instanceof JSONObject) {
                    flattenLegacyObject(arr.getJSONObject(0), paramType, row.getClientId(), result, seq);
                }
            } else {
                row.setDataType(inferLegacyDataType(value));
                row.setDefaultValue(value == null ? "" : String.valueOf(value));
                result.add(row);
            }
        }
    }

    private String inferLegacyDataType(Object value) {
        if (value instanceof Boolean) {
            return "boolean";
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return "int";
        }
        if (value instanceof Number) {
            return "double";
        }
        return "string";
    }
}

package com.riverflow.admin.modules.workflow.node;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.riverflow.admin.infra.http.HttpRequestService;
import com.riverflow.admin.infra.plugin.ApiPluginLoader;
import com.riverflow.admin.modules.workflow.context.FlowContext;
import com.riverflow.admin.modules.workflow.engine.NodeExecuteResult;
import com.riverflow.admin.service.ApiCallLogService;
import com.riverflow.admin.service.ApiCatalogService;
import com.riverflow.admin.service.ApiParamService;
import com.riverflow.api.entity.ApiCallLog;
import com.riverflow.api.entity.ApiCatalog;
import com.riverflow.api.entity.ApiParam;
import com.riverflow.api.entity.FlowNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 接口调用节点执行器
 * 调用已注册的第三方接口，支持输入映射和输出映射
 */
@Slf4j
@Component
public class ApiNodeExecutor implements NodeExecutor {

    @Autowired
    private HttpRequestService httpRequestService;
    @Autowired
    private ApiCatalogService apiCatalogService;
    @Autowired
    private ApiParamService apiParamService;
    @Autowired
    private ApiPluginLoader apiPluginLoader;
    @Autowired
    private ApiCallLogService apiCallLogService;

    @Override
    public String getNodeType() {
        return "api";
    }

    @Override
    public NodeExecuteResult execute(FlowNode node, FlowContext context) {
        log.info("[流程实例:{}] 执行接口节点: {}", context.getInstanceId(), node.getNodeName());

        String configJson = node.getConfigJson();
        if (configJson == null || configJson.trim().isEmpty()) {
            return NodeExecuteResult.fail("接口节点缺少配置");
        }

        JSONObject config = JSON.parseObject(configJson);
        String apiCode = config.getString("apiCode");

        if (apiCode == null || apiCode.isEmpty()) {
            return NodeExecuteResult.fail("接口节点未绑定API");
        }

        // 查询接口配置
        ApiCatalog apiCatalog = apiCatalogService.getOne(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ApiCatalog>()
                        .eq("api_code", apiCode)
                        .eq("del_flag", 0)
        );

        if (apiCatalog == null) {
            return NodeExecuteResult.fail("接口不存在: " + apiCode);
        }

        // 解析输入映射，从上下文组装参数（支持变量/常量）
        Map<String, String> headers = new HashMap<>();
        Map<String, String> queryParams = new HashMap<>();
        Object body = null;

        String inputMapping = node.getInputMapping();
        log.info("[流程实例:{}] API节点 inputMapping={}, instanceId={}",
                context.getInstanceId(), inputMapping, context.getInstanceId());
        if (inputMapping != null && !inputMapping.isEmpty()) {
            JSONArray mappings = JSON.parseArray(inputMapping);
            for (int i = 0; i < mappings.size(); i++) {
                JSONObject map = mappings.getJSONObject(i);
                String source = map.getString("source");
                String target = map.getString("target");
                String type = map.getString("type");
                // type = "const" 时直接使用 source 作为常量值，否则从上下文取值
                Object value = "const".equals(type) ? source : context.getByPath(source);
                if (log.isDebugEnabled()) {
                    log.debug("[流程实例:{}] 映射解析: source={}, target={}, type={}, value={}",
                            context.getInstanceId(), source, target, type, value);
                }
                if (value == null) continue;

                // target 格式：header.xxx / body / body.xxx / body.xxx.yyy / query.xxx
                if (target.startsWith("header.")) {
                    headers.put(target.substring(7), String.valueOf(value));
                } else if ("body".equals(target)) {
                    // 纯文本接口：将整个值作为请求体
                    body = value;
                } else if (target.startsWith("body.")) {
                    if (body == null) body = new JSONObject();
                    String bodyPath = target.substring(5);
                    setNestedValue((JSONObject) body, bodyPath, value);
                } else if (target.startsWith("query.")) {
                    queryParams.put(target.substring(6), String.valueOf(value));
                }
            }
        }
        log.info("[流程实例:{}] 组装请求参数: headers={}, body={}, queryParams={}",
                context.getInstanceId(), headers, body, queryParams);

        long startTime = System.currentTimeMillis();
        JSONObject result = null;
        try {
            if ("plugin".equals(apiCatalog.getApiType())) {
                // 插件类型接口（SDK 调用）
                String pluginType = apiCatalog.getPluginType();
                if (pluginType == null || pluginType.isEmpty()) {
                    return NodeExecuteResult.fail("插件接口未绑定插件类型: " + apiCode);
                }
                if (!apiPluginLoader.hasPlugin(pluginType)) {
                    return NodeExecuteResult.fail("插件未加载: " + pluginType);
                }
                Object pluginResult = apiPluginLoader.getPlugin(pluginType).execute(apiCatalog, body != null ? (Map<String, Object>) body : new HashMap<>());
                result = new JSONObject();
                result.put("body", pluginResult != null ? JSON.toJSONString(pluginResult) : null);
                result.put("statusCode", 200);
                log.info("[流程实例:{}] 插件接口调用完成: pluginType={}",
                        context.getInstanceId(), pluginType);

            } else {
                // 执行 HTTP 请求
                result = httpRequestService.execute(apiCatalog, headers, body, queryParams);
                int statusCode = result.getIntValue("statusCode");
                log.info("[流程实例:{}] 接口调用完成: status={}",
                        context.getInstanceId(), statusCode);

                // 检查 HTTP 状态码，非 2xx 视为失败
                if (statusCode < 200 || statusCode >= 300) {
                    String errorMsg = "接口调用失败, HTTP状态码: " + statusCode + ", 响应: " + result.getString("body");
                    saveApiCallLog(node, apiCatalog, headers, body, queryParams, result, 0, errorMsg, startTime);
                    return NodeExecuteResult.fail(errorMsg);
                }
            }

            // 查询接口定义的返回参数（只取最上层，parent_id = 0）
            List<ApiParam> responseParams = apiParamService.list(
                    new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ApiParam>()
                            .eq("api_id", apiCatalog.getId())
                            .eq("owner_type", "api")
                            .eq("param_type", "response")
                            .eq("del_flag", 0)
                            .and(qw -> qw.eq("parent_id", 0).or().isNull("parent_id"))
                            .orderByAsc("sort_no")
            );

            // 解析自定义输出映射
            String outputMapping = node.getOutputMapping();
            boolean hasOutputMapping = hasMapping(outputMapping);

            // 解析响应体为 JSON（如果可能）
            String bodyStr = result.getString("body");
            JSONObject responseBody = null;
            if (bodyStr != null && !bodyStr.isEmpty()) {
                try {
                    responseBody = JSON.parseObject(bodyStr);
                } catch (Exception e) {
                    // body 不是 JSON，忽略自动映射
                }
            }

            // 只有在需要解析响应体时（配置了返回参数或输出映射），才检查业务响应码 R<T>
            // 否则视为外部透传接口，只判断 HTTP 状态码，不做业务码校验
            boolean needParseBody = (responseParams != null && !responseParams.isEmpty()) || hasOutputMapping;
            if (needParseBody && responseBody != null && responseBody.containsKey("code")) {
                String bizCode = responseBody.getString("code");
                if (!isSuccessCode(apiCatalog, bizCode)) {
                    String bizMsg = responseBody.getString("msg");
                    String errorMsg = "接口调用失败, 业务码: " + bizCode + ", 错误: " + bizMsg;
                    saveApiCallLog(node, apiCatalog, headers, body, queryParams, result, 0, errorMsg, startTime);
                    return NodeExecuteResult.fail(errorMsg);
                }
            }

            // 自动将返回参数写入上下文（无需手动配置输出映射）
            if (responseBody != null && responseParams != null && !responseParams.isEmpty()) {
                for (ApiParam param : responseParams) {
                    String paramKey = param.getParamKey();
                    if (paramKey == null || paramKey.isEmpty()) continue;
                    Object value = null;
                    try {
                        value = responseBody.getByPath(paramKey);
                    } catch (Exception e) {
                        // getByPath 不支持含横线的 key（如 gw-serial-id），回退到直接 get
                        value = responseBody.get(paramKey);
                    }
                    if (value != null) {
                        context.set(paramKey, value);
                        log.info("[流程实例:{}] 写入上下文 key={}, value={}", context.getInstanceId(), paramKey, value);
                    }
                }
            }

            // 解析自定义输出映射，将结果写回上下文（作为补充和覆盖）
            if (hasOutputMapping) {
                JSONArray mappings = JSON.parseArray(outputMapping);
                for (int i = 0; i < mappings.size(); i++) {
                    JSONObject map = mappings.getJSONObject(i);
                    String source = map.getString("source"); // result.xxx
                    String target = map.getString("target"); // context.xxx
                    Object value = resolvePath(result, source);
                    if (value != null) {
                        context.set(target.replace("context.", ""), value);
                    }
                }
            }

            saveApiCallLog(node, apiCatalog, headers, body, queryParams, result, 1, null, startTime);
            return NodeExecuteResult.success(result);
        } catch (Exception e) {
            log.error("[流程实例:{}] 接口调用失败: {}", context.getInstanceId(), apiCode, e);
            saveApiCallLog(node, apiCatalog, headers, body, queryParams, result, 0, e.getMessage(), startTime);
            return NodeExecuteResult.fail("接口调用失败: " + e.getMessage());
        }
    }

    /**
     * 异步记录接口调用日志（流程内 API 节点调用，source=flow），失败仅打印日志不影响流程
     */
    private void saveApiCallLog(FlowNode node, ApiCatalog apiCatalog,
                                Map<String, String> headers, Object body, Map<String, String> queryParams,
                                JSONObject result, int callStatus, String errorMsg, long startTime) {
        try {
            ApiCallLog callLog = new ApiCallLog();
            callLog.setApiId(apiCatalog.getId());
            callLog.setApiCode(apiCatalog.getApiCode());
            callLog.setSource("flow");
            callLog.setRequestUrl(truncate(buildFullUrl(apiCatalog.getUrl(), queryParams), 1000));
            callLog.setRequestMethod(apiCatalog.getMethod());
            callLog.setRequestHeaders(truncate(headers != null && !headers.isEmpty() ? JSON.toJSONString(headers) : null, 4000));
            callLog.setRequestBody(truncate(body != null ? (body instanceof String ? (String) body : JSON.toJSONString(body)) : null, 8000));
            if (result != null) {
                callLog.setResponseBody(truncate(result.getString("body"), 8000));
                callLog.setStatusCode(result.getInteger("statusCode"));
                long cost = result.getLongValue("cost");
                callLog.setCostTime((int) Math.min(cost > 0 ? cost : System.currentTimeMillis() - startTime, Integer.MAX_VALUE));
            } else {
                callLog.setCostTime((int) Math.min(System.currentTimeMillis() - startTime, Integer.MAX_VALUE));
            }
            callLog.setCallStatus(callStatus);
            callLog.setErrorMsg(truncate(errorMsg, 2000));
            apiCallLogService.saveAsync(callLog);
        } catch (Exception e) {
            log.error("[流程实例:{}] 记录接口调用日志失败: {}", contextSafeId(node), e.getMessage());
        }
    }

    private String contextSafeId(FlowNode node) {
        return node != null ? String.valueOf(node.getId()) : "-";
    }

    /**
     * 将 query 参数拼接到 URL 用于日志展示
     */
    private String buildFullUrl(String url, Map<String, String> queryParams) {
        if (url == null || queryParams == null || queryParams.isEmpty()) {
            return url;
        }
        StringBuilder sb = new StringBuilder(url);
        String sep = url.contains("?") ? "&" : "?";
        for (Map.Entry<String, String> entry : queryParams.entrySet()) {
            sb.append(sep).append(entry.getKey()).append("=").append(entry.getValue());
            sep = "&";
        }
        return sb.toString();
    }

    private String truncate(String str, int maxLen) {
        if (str == null) {
            return null;
        }
        return str.length() <= maxLen ? str : str.substring(0, maxLen);
    }

    /**
     * 判断映射配置是否有效（非空且解析后数组非空）
     * 兼容数据库中保存的 "[]" 空数组
     */
    private boolean hasMapping(String mapping) {
        if (mapping == null || mapping.trim().isEmpty()) {
            return false;
        }
        try {
            JSONArray array = JSON.parseArray(mapping);
            return array != null && !array.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 判断业务码是否为成功码。
     * 优先读取接口配置 success_code，多个成功码用逗号分隔；未配置时默认 200。
     */
    boolean isSuccessCode(ApiCatalog apiCatalog, String bizCode) {
        if (bizCode == null) {
            return false;
        }
        String successCode = apiCatalog.getSuccessCode();
        if (successCode == null || successCode.trim().isEmpty()) {
            return "200".equals(bizCode);
        }
        for (String code : successCode.split(",")) {
            if (bizCode.equals(code.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 设置嵌套 JSON 值，支持 body.params.a0188 这样的嵌套路径
     */
    private void setNestedValue(JSONObject json, String path, Object value) {
        String[] keys = path.split("\\.");
        JSONObject current = json;
        for (int i = 0; i < keys.length - 1; i++) {
            String key = keys[i];
            if (!current.containsKey(key) || !(current.get(key) instanceof JSONObject)) {
                current.put(key, new JSONObject());
            }
            current = current.getJSONObject(key);
        }
        current.put(keys[keys.length - 1], value);
    }

    /**
     * 从结果对象中解析路径
     * 支持 result.xxx、body.xxx 等前缀，其中 body.xxx 会从响应体 JSON 中解析
     */
    private Object resolvePath(JSONObject result, String path) {
        if (path == null || path.isEmpty()) return null;
        String trimmed = path.trim();
        if (trimmed.startsWith("result.")) trimmed = trimmed.substring(7);
        
        // 如果路径以 body. 开头，尝试从响应体 JSON 中解析
        if (trimmed.startsWith("body.")) {
            String innerPath = trimmed.substring(5);
            String bodyStr = result.getString("body");
            if (bodyStr != null && !bodyStr.isEmpty()) {
                try {
                    JSONObject bodyJson = JSON.parseObject(bodyStr);
                    return bodyJson.getByPath(innerPath);
                } catch (Exception e) {
                    // body 不是 JSON，回退到从 result 取
                }
            }
        }
        
        return result.getByPath(trimmed);
    }
}

package com.riverflow.admin.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.riverflow.api.entity.ApiParam;

import java.util.List;
import java.util.Map;

public interface ApiParamService extends IService<ApiParam> {

    /** 流程参数 param_type：入参 */
    String FLOW_PARAM_INPUT = "input";
    /** 流程参数 param_type：出参 */
    String FLOW_PARAM_OUTPUT = "output";

    List<ApiParam> getParamsByApiId(Long apiId);

    /**
     * 查询流程参数（owner_type=flow），按 sort_no 排序
     *
     * @param paramType {@link #FLOW_PARAM_INPUT} 入参 / {@link #FLOW_PARAM_OUTPUT} 出参
     */
    List<ApiParam> getFlowParams(Long flowId, String paramType);

    /**
     * 覆盖式保存流程参数：物理清除该流程该类型的旧参数后整批插入。
     * 嵌套关系通过 clientId/parentClientId 建立（与接口参数保存机制一致）。
     */
    void saveFlowParams(Long flowId, String paramType, List<ApiParam> params);

    /**
     * 复制流程参数（入参+出参）到目标流程，parent_id 重新映射
     */
    void copyFlowParams(Long sourceFlowId, Long targetFlowId);

    /**
     * 由流程入参定义组装默认变量 Map：嵌套 object/array 递归展开，
     * 叶子默认值按 dataType 转换（int/long/double/boolean）
     */
    Map<String, Object> buildFlowDefaultVars(Long flowId);

    /**
     * 把旧格式扁平 JSON（{key: defaultValue}）解析为参数行（不落库），
     * 行内以 clientId/parentClientId 表达嵌套，供数据迁移配合 saveFlowParams 使用
     */
    List<ApiParam> parseLegacyParamsJson(Long flowId, String paramType, String json);

    /**
     * 物理清理逻辑删除残留的参数行（历史删插保存积累的垃圾数据），返回清理条数
     */
    int purgeLogicalRemoved();
}

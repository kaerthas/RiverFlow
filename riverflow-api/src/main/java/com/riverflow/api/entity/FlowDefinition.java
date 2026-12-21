package com.riverflow.api.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.riverflow.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 流程定义
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_flow_definition")
public class FlowDefinition extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /**
     * 流程编码
     */
    private String flowCode;

    /**
     * 流程名称
     */
    private String flowName;

    /**
     * 版本号
     */
    private Integer version;

    /**
     * 绑定的事项编码
     */
    private String itemCode;

    /**
     * 所属应用编码
     */
    private String appCode;

    /**
     * 触发方式：cron-定时 event-事件 manual-手动
     */
    private String triggerType;

    /**
     * 触发配置（cron表达式或事件类型）
     */
    private String triggerConfig;

    /**
     * 定时触发开关：0-停用(默认) 1-启用
     * 仅 triggerType=cron 且已发布时生效；发布后默认停用，需手动启动
     */
    private Integer cronEnabled;

    /**
     * 状态：0-草稿，1-已发布，2-下线
     */
    private Integer status;

    /**
     * 执行模式：ASYNC-异步(默认) SYNC-同步
     */
    private String executionMode;

    /**
     * 同步流程默认入参(JSON)，启动时自动注入上下文。
     * 旧格式存储字段：流程入参已迁移至 wf_api_param(owner_type=flow, param_type=input)，
     * 该字段仅作兼容回退，参数表无记录时生效
     */
    private String inputParams;

    /**
     * 同步流程输出参数(JSON)，用于声明流程返回结果结构。
     * 旧格式存储字段：流程出参已迁移至 wf_api_param(owner_type=flow, param_type=output)，
     * 该字段仅作兼容回退
     */
    private String outputParams;

    /**
     * 流程入参定义列表（存于 wf_api_param，不存本表）
     * 保存语义：null=不改动，空列表=清空
     */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private java.util.List<ApiParam> inputParamList;

    /**
     * 流程出参定义列表（存于 wf_api_param，不存本表）
     * 保存语义：null=不改动，空列表=清空
     */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private java.util.List<ApiParam> outputParamList;

    /**
     * 同步流程响应脚本ID（关联 wf_api_script），配置后响应由脚本渲染并直接写出
     * 序列化为字符串输出，避免雪花ID经 JSON 到前端后精度丢失
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long resultScriptId;

    /**
     * 同步流程默认响应Content-Type，脚本未返回 contentType 时使用
     */
    private String resultContentType;

    /**
     * 流程图JSON（LogicFlow格式）
     */
    private String graphJson;
}

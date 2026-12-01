package com.riverflow.api.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.riverflow.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 流程应用
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_flow_app")
public class FlowApp extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /**
     * 应用编码
     */
    private String appCode;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 应用描述
     */
    private String description;

    /**
     * 排序号
     */
    private Integer sortNo;

    /**
     * 应用下流程数量（非表字段，列表统计用；同一流程编码多版本只计一次）
     */
    @TableField(exist = false)
    private Long flowCount;
}

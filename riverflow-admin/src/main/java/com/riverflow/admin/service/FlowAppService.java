package com.riverflow.admin.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.riverflow.api.entity.FlowApp;

import java.util.List;

/**
 * 流程应用 Service
 */
public interface FlowAppService extends IService<FlowApp> {

    /**
     * 应用列表，附带各应用下的流程数量（同一流程编码多版本只计一次）
     */
    List<FlowApp> listWithFlowCount();

    /**
     * 未分组流程数量（app_code 为空，同一流程编码多版本只计一次）
     */
    long countUngroupedFlows();
}

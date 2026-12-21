package com.riverflow.common.exception;

import lombok.Getter;

import java.util.Map;

/**
 * 同步流程执行异常
 * 携带失败时刻的流程上下文快照，用于响应脚本在失败场景下仍能取到业务变量（如流水号）
 */
@Getter
public class SyncFlowException extends BusinessException {

    /**
     * 失败时刻的流程上下文快照（已排除下划线开头的系统内部变量）
     */
    private final Map<String, Object> contextSnapshot;

    public SyncFlowException(String message, Map<String, Object> contextSnapshot) {
        super(message);
        this.contextSnapshot = contextSnapshot;
    }
}

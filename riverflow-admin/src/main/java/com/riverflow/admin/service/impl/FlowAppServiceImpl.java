package com.riverflow.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.riverflow.admin.mapper.FlowAppMapper;
import com.riverflow.admin.mapper.FlowDefinitionMapper;
import com.riverflow.admin.service.FlowAppService;
import com.riverflow.api.entity.FlowApp;
import com.riverflow.api.entity.FlowDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程应用 Service 实现
 */
@Service
public class FlowAppServiceImpl extends ServiceImpl<FlowAppMapper, FlowApp> implements FlowAppService {

    @Autowired
    private FlowDefinitionMapper flowDefinitionMapper;

    @Override
    public List<FlowApp> listWithFlowCount() {
        List<FlowApp> apps = list(new QueryWrapper<FlowApp>()
                .eq("del_flag", 0)
                .orderByAsc("sort_no")
                .orderByDesc("create_time"));
        if (apps.isEmpty()) {
            return apps;
        }
        // 按应用统计流程数：同一 flow_code 多版本只计一次
        QueryWrapper<FlowDefinition> qw = new QueryWrapper<>();
        qw.eq("del_flag", 0);
        qw.isNotNull("app_code").ne("app_code", "");
        qw.select("app_code", "COUNT(DISTINCT flow_code) AS flowCount");
        qw.groupBy("app_code");
        List<Map<String, Object>> rows = flowDefinitionMapper.selectMaps(qw);

        // 兼容不同数据库对聚合别名的返回大小写（MySQL 原样、达梦/Oracle 大写）
        Map<String, Long> countMap = new HashMap<>();
        for (Map<String, Object> row : rows) {
            String appCode = null;
            Long cnt = null;
            for (Map.Entry<String, Object> e : row.entrySet()) {
                if ("app_code".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                    appCode = String.valueOf(e.getValue());
                } else if ("flowCount".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                    cnt = ((Number) e.getValue()).longValue();
                }
            }
            if (appCode != null && cnt != null) {
                countMap.put(appCode, cnt);
            }
        }
        for (FlowApp app : apps) {
            app.setFlowCount(countMap.getOrDefault(app.getAppCode(), 0L));
        }
        return apps;
    }

    @Override
    public long countUngroupedFlows() {
        QueryWrapper<FlowDefinition> qw = new QueryWrapper<>();
        qw.eq("del_flag", 0);
        qw.and(w -> w.isNull("app_code").or().eq("app_code", ""));
        qw.select("COUNT(DISTINCT flow_code) AS cnt");
        Map<String, Object> row = flowDefinitionMapper.selectMaps(qw).stream().findFirst().orElse(null);
        if (row == null) {
            return 0;
        }
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if ("cnt".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                return ((Number) e.getValue()).longValue();
            }
        }
        return 0;
    }
}

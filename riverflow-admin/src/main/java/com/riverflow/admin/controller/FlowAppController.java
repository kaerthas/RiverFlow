package com.riverflow.admin.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.riverflow.admin.service.FlowAppService;
import com.riverflow.admin.service.FlowDefinitionService;
import com.riverflow.api.entity.FlowApp;
import com.riverflow.api.entity.FlowDefinition;
import com.riverflow.common.result.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程应用管理 Controller
 */
@Slf4j
@RestController
@RequestMapping("/workflow/app")
public class FlowAppController {

    @Autowired
    private FlowAppService flowAppService;
    @Autowired
    private FlowDefinitionService flowDefinitionService;

    /**
     * 应用列表（含各应用下流程数量）+ 未分组流程数量
     */
    @GetMapping("/list")
    public R<Map<String, Object>> list() {
        Map<String, Object> result = new HashMap<>();
        result.put("apps", flowAppService.listWithFlowCount());
        result.put("ungroupedCount", flowAppService.countUngroupedFlows());
        return R.ok(result);
    }

    /**
     * 新增/编辑应用（有 id 为编辑，编码不可修改）
     */
    @PostMapping
    public R<String> save(@RequestBody FlowApp app) {
        if (app.getAppName() == null || app.getAppName().trim().isEmpty()) {
            return R.fail("应用名称不能为空");
        }
        app.setAppName(app.getAppName().trim());
        if (app.getId() == null) {
            if (app.getAppCode() == null || app.getAppCode().trim().isEmpty()) {
                return R.fail("应用编码不能为空");
            }
            app.setAppCode(app.getAppCode().trim());
            long count = flowAppService.count(new QueryWrapper<FlowApp>()
                    .eq("app_code", app.getAppCode()).eq("del_flag", 0));
            if (count > 0) {
                return R.fail("应用编码已存在: " + app.getAppCode());
            }
            if (app.getSortNo() == null) {
                app.setSortNo(0);
            }
        } else {
            FlowApp exist = flowAppService.getById(app.getId());
            if (exist == null || (exist.getDelFlag() != null && exist.getDelFlag() == 1)) {
                return R.fail("应用不存在");
            }
            // 编码不允许修改
            app.setAppCode(exist.getAppCode());
        }
        flowAppService.saveOrUpdate(app);
        return R.ok(String.valueOf(app.getId()));
    }

    /**
     * 删除应用：应用下仍有流程定义时不允许删除
     */
    @DeleteMapping("/{id}")
    public R<String> delete(@PathVariable Long id) {
        FlowApp app = flowAppService.getById(id);
        if (app == null) {
            return R.fail("应用不存在");
        }
        long flowCount = flowDefinitionService.count(new QueryWrapper<FlowDefinition>()
                .eq("app_code", app.getAppCode()).eq("del_flag", 0));
        if (flowCount > 0) {
            return R.fail("该应用下还有 " + flowCount + " 条流程定义，请先将流程移出该应用再删除");
        }
        flowAppService.removeById(id);
        return R.ok("删除成功");
    }
}

package com.riverflow.admin.controller;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import com.riverflow.admin.service.CaptchaTokenBindingService;
import com.riverflow.admin.service.CaptchaTrackBehaviorChecker;
import com.riverflow.admin.service.IpRateLimitService;
import com.riverflow.common.result.R;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

/**
 * 行为验证码 Controller
 */
@Slf4j
@RestController
@RequestMapping("/captcha")
public class CaptchaController {

    @Autowired
    private ImageCaptchaApplication imageCaptchaApplication;

    @Autowired
    private CaptchaTrackBehaviorChecker trackBehaviorChecker;

    @Autowired
    private IpRateLimitService ipRateLimitService;

    @Autowired
    private CaptchaTokenBindingService captchaTokenBindingService;

    /**
     * 生成验证码
     * <p>
     * 返回结构需符合 tianai-captcha-web-sdk 约定：{code:200, data:{...}}
     */
    @PostMapping("/generate")
    public R<ImageCaptchaVO> generate(HttpServletRequest httpRequest) {
        if (!ipRateLimitService.allowCaptchaGenerate(httpRequest)) {
            return R.fail("操作过于频繁，请稍后再试");
        }
        ApiResponse<ImageCaptchaVO> response = imageCaptchaApplication.generateCaptcha(CaptchaTypeConstant.WORD_IMAGE_CLICK);
        if (!response.isSuccess()) {
            log.warn("生成验证码失败: {}", response.getMsg());
            return R.fail(response.getCode(), response.getMsg());
        }
        return R.ok(response.getData());
    }

    /**
     * 校验验证码
     * <p>
     * 返回结构需符合 tianai-captcha-web-sdk 约定：{code:200, data:{id:'xxx'}} 或 {code:500, msg:'xxx'}
     */
    @PostMapping("/check")
    public R<Map<String, String>> check(@RequestBody CaptchaCheckRequest request, HttpServletRequest httpRequest) {
        if (!ipRateLimitService.allowCaptchaCheck(httpRequest)) {
            return R.fail("操作过于频繁，请稍后再试");
        }
        if (request == null || request.getId() == null || request.getData() == null) {
            return R.fail("验证码参数不能为空");
        }

        // 轨迹行为校验：拦截程序化轨迹；滑块与点选的轨迹结构不同，按验证码类型分发
        String behaviorFailReason;
        if (request.getId().startsWith(CaptchaTypeConstant.WORD_IMAGE_CLICK + "_")) {
            behaviorFailReason = trackBehaviorChecker.validateClick(request.getData());
        } else {
            behaviorFailReason = trackBehaviorChecker.validate(request.getData());
        }
        if (behaviorFailReason != null) {
            log.info("验证码轨迹行为校验不通过: {}", behaviorFailReason);
            return R.fail("验证失败，请重试");
        }

        ApiResponse<?> response = imageCaptchaApplication.matching(request.getId(), request.getData());
        if (!response.isSuccess()) {
            log.debug("验证码校验失败: {}", response.getMsg());
            return R.fail(response.getCode(), response.getMsg());
        }

        // 将二次验证 token 与当前 IP/UA 绑定，登录时校验绑定关系并一次性消费
        if (!captchaTokenBindingService.bind(request.getId(), httpRequest)) {
            return R.fail("验证失败，请重试");
        }

        // 二次验证 token，前端拿到后需随登录请求回传
        Map<String, String> data = new HashMap<>();
        data.put("id", request.getId());
        return R.ok(data);
    }

    /**
     * 验证码校验请求
     */
    @Data
    public static class CaptchaCheckRequest {
        private String id;
        private ImageCaptchaTrack data;
    }
}

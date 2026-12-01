package com.riverflow.admin.service;

import com.riverflow.admin.infra.openapi.OpenApiAuthProperties;
import com.riverflow.admin.infra.openapi.RealIpExtractor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.time.Duration;

/**
 * 基于 Redis 的 IP 维度固定窗口限流
 * <p>
 * 用于登录、验证码等匿名入口的反爆破/防刷保护，
 * 与账号维度的 {@link LoginLockService} 互补：
 * 账号锁定防单账号爆破，IP 限流防跨账号口令喷洒。
 */
@Slf4j
@Service
public class IpRateLimitService {

    private static final String KEY_PREFIX = "riverflow:ratelimit:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private OpenApiAuthProperties openApiAuthProperties;

    /** 登录接口：单 IP 每分钟最大请求次数 */
    @Value("${login.rate-limit.ip-max-per-minute:20}")
    private int loginMaxPerMinute;

    /** 验证码生成接口：单 IP 每分钟最大请求次数 */
    @Value("${captcha.rate-limit.generate-ip-max-per-minute:10}")
    private int captchaGenerateMaxPerMinute;

    /** 验证码校验接口：单 IP 每分钟最大请求次数 */
    @Value("${captcha.rate-limit.check-ip-max-per-minute:30}")
    private int captchaCheckMaxPerMinute;

    /**
     * 登录接口限流
     */
    public boolean allowLogin(HttpServletRequest request) {
        return tryAcquire("login", clientIp(request), loginMaxPerMinute, Duration.ofMinutes(1));
    }

    /**
     * 验证码生成接口限流
     */
    public boolean allowCaptchaGenerate(HttpServletRequest request) {
        return tryAcquire("captcha:gen", clientIp(request), captchaGenerateMaxPerMinute, Duration.ofMinutes(1));
    }

    /**
     * 验证码校验接口限流
     */
    public boolean allowCaptchaCheck(HttpServletRequest request) {
        return tryAcquire("captcha:check", clientIp(request), captchaCheckMaxPerMinute, Duration.ofMinutes(1));
    }

    /**
     * 固定窗口计数：窗口内第 maxPerWindow+1 次起拒绝
     */
    private boolean tryAcquire(String scene, String ip, int maxPerWindow, Duration window) {
        String key = KEY_PREFIX + scene + ":" + ip;
        try {
            Long count = stringRedisTemplate.opsForValue().increment(key);
            if (count == null) {
                return true;
            }
            if (count == 1) {
                stringRedisTemplate.expire(key, window);
            }
            if (count > maxPerWindow) {
                log.warn("IP [{}] 触发限流: scene={}, count={}/{}", ip, scene, count, maxPerWindow);
                return false;
            }
            return true;
        } catch (Exception e) {
            // Redis 异常时放行，避免影响正常登录；由监控发现 Redis 故障
            log.error("限流计数异常，本次放行: scene={}, ip={}", scene, ip, e);
            return true;
        }
    }

    /**
     * 提取客户端真实 IP（仅信任已配置代理网段转发来的 Header）
     */
    private String clientIp(HttpServletRequest request) {
        return RealIpExtractor.extract(request, openApiAuthProperties.getTrustedProxies());
    }
}

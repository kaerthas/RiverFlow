package com.riverflow.admin.service;

import com.riverflow.admin.infra.openapi.OpenApiAuthProperties;
import com.riverflow.admin.infra.openapi.RealIpExtractor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;

/**
 * 验证码 token 绑定服务
 * <p>
 * tianai 二次验证 token 本身一次性且 120s 过期，但不携带签发上下文，
 * 在有效期内可被拿到 token 的任意来源用于登录（跨 IP 复用/重放）。
 * 本服务在验证码校验通过时把 token 与发起方的 IP、UA 绑定写入 Redis，
 * 登录时校验绑定关系并立即删除，作为一次性语义的兜底：
 * 即使 tianai 缓存行为变化，token 也无法被第二次使用。
 * <p>
 * Redis 不可用时按失败关闭处理（拒绝登录），与验证码缓存共用同一 Redis 的故障域一致。
 */
@Slf4j
@Service
public class CaptchaTokenBindingService {

    private static final String KEY_PREFIX = "riverflow:captcha:bind:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private OpenApiAuthProperties openApiAuthProperties;

    /** 是否启用 token 绑定（内网多出口 IP 不一致场景可关闭） */
    @Value("${captcha.token-bind.enabled:true}")
    private boolean enabled;

    /** 绑定有效期，与 tianai 二次验证 token 有效期保持一致 */
    @Value("${captcha.secondary.expire:120000}")
    private long tokenExpireMs;

    /**
     * 验证码校验通过后绑定 token 与请求上下文
     *
     * @param captchaId 校验通过的验证码 id（即登录用 captchaToken）
     * @param request   发起校验的请求
     * @return 绑定是否成功；未启用时恒为 true
     */
    public boolean bind(String captchaId, HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        try {
            String value = clientIp(request) + "\n" + uaHash(request);
            stringRedisTemplate.opsForValue().set(key(captchaId), value, Duration.ofMillis(tokenExpireMs));
            return true;
        } catch (Exception e) {
            log.error("验证码 token 绑定写入失败: id={}", captchaId, e);
            return false;
        }
    }

    /**
     * 登录时校验 token 绑定关系，校验后立即删除（无论成败，防重放探测）
     *
     * @param captchaId 登录请求携带的 captchaToken
     * @param request   登录请求
     * @return 绑定关系是否有效；未启用时恒为 true
     */
    public boolean verifyAndConsume(String captchaId, HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String key = key(captchaId);
        String value;
        try {
            value = stringRedisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.error("验证码 token 绑定读取失败: id={}", captchaId, e);
            return false;
        } finally {
            try {
                stringRedisTemplate.delete(key);
            } catch (Exception e) {
                log.warn("验证码 token 绑定删除失败: id={}", captchaId, e);
            }
        }
        if (value == null) {
            log.warn("验证码 token 无绑定记录（已使用或非本系统签发）: id={}", captchaId);
            return false;
        }
        String[] parts = value.split("\n", 2);
        String boundIp = parts[0];
        String boundUaHash = parts.length > 1 ? parts[1] : "";
        String currentIp = clientIp(request);
        if (!boundIp.equals(currentIp)) {
            log.warn("验证码 token 绑定 IP 不一致: id={}, bound={}, current={}", captchaId, boundIp, currentIp);
            return false;
        }
        if (!boundUaHash.equals(uaHash(request))) {
            log.warn("验证码 token 绑定 UA 不一致: id={}", captchaId);
            return false;
        }
        return true;
    }

    private String key(String captchaId) {
        return KEY_PREFIX + captchaId;
    }

    private String clientIp(HttpServletRequest request) {
        return RealIpExtractor.extract(request, openApiAuthProperties.getTrustedProxies());
    }

    /**
     * UA 摘要：绑定值不落盘原文，避免在 Redis 中留存完整 User-Agent
     */
    private String uaHash(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        if (ua == null) {
            ua = "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(ua.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return ua;
        }
    }
}

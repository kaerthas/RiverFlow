package com.riverflow.admin.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.time.Duration;

/**
 * 验证码 generate/check 会话绑定服务
 * <p>
 * 匿名场景下 generate 与 check 原本互不关联：攻击者可以在 A 机器批量拉取题图离线求解，
 * 再从 B 机器集中提交 check 换取 token（分工式自动化）。
 * 本服务在 generate 时把验证码 id 与发起方客户端指纹（IP、UA）绑定写入 Redis，
 * check 时校验指纹一致并立即删除，要求"谁取题、谁作答"。
 * <p>
 * 绑定随 check 一次性消耗（无论成败即删除），与 tianai matching 的一次性语义对齐；
 * 前端校验失败后 SDK 会重新 generate，正常用户无感。
 * <p>
 * Redis 不可用时按失败关闭处理，与验证码缓存共用同一 Redis 的故障域一致。
 */
@Slf4j
@Service
public class CaptchaSessionBindingService {

    private static final String KEY_PREFIX = "riverflow:captcha:session:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private ClientFingerprintService clientFingerprintService;

    /** 是否启用 generate/check 会话绑定（内网多出口 IP 不一致场景可关闭） */
    @Value("${captcha.session-bind.enabled:true}")
    private boolean enabled;

    /** 绑定有效期，与验证码有效期（WORD_IMAGE_CLICK）保持一致 */
    @Value("${captcha.expire.WORD_IMAGE_CLICK:180000}")
    private long sessionExpireMs;

    /**
     * generate 成功后绑定验证码 id 与发起方指纹
     *
     * @param captchaId 生成的验证码 id
     * @param request   发起 generate 的请求
     * @return 绑定是否成功；未启用时恒为 true
     */
    public boolean bind(String captchaId, HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        try {
            stringRedisTemplate.opsForValue().set(key(captchaId), clientFingerprintService.fingerprint(request), Duration.ofMillis(sessionExpireMs));
            return true;
        } catch (Exception e) {
            log.error("验证码会话绑定写入失败: id={}", captchaId, e);
            return false;
        }
    }

    /**
     * check 时校验绑定关系，校验后立即删除（无论成败，一次性消耗）
     *
     * @param captchaId 提交的验证码 id
     * @param request   发起 check 的请求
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
            log.error("验证码会话绑定读取失败: id={}", captchaId, e);
            return false;
        } finally {
            try {
                stringRedisTemplate.delete(key);
            } catch (Exception e) {
                log.warn("验证码会话绑定删除失败: id={}", captchaId, e);
            }
        }
        if (value == null) {
            log.warn("验证码无会话绑定记录（非本系统签发或已消耗）: id={}", captchaId);
            return false;
        }
        if (!value.equals(clientFingerprintService.fingerprint(request))) {
            log.warn("验证码会话绑定指纹不一致: id={}", captchaId);
            return false;
        }
        return true;
    }

    private String key(String captchaId) {
        return KEY_PREFIX + captchaId;
    }
}

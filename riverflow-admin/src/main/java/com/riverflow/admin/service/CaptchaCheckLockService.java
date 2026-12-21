package com.riverflow.admin.service;

import com.riverflow.admin.infra.openapi.OpenApiAuthProperties;
import com.riverflow.admin.infra.openapi.RealIpExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 验证码校验失败计数与锁定服务
 * <p>
 * 限流只约束请求频率，不约束失败次数：脚本可以在限流额度内反复试错。
 * 本服务按客户端 IP 累计 check 失败次数（轨迹校验不通过、答案错误、会话不一致均计入），
 * 达到阈值后锁定该 IP 一段时间，锁定期间 generate 与 check 一律拒绝，
 * 使暴力试错/自动化求解的成本随尝试次数线性放大。
 * <p>
 * 校验成功后清零失败计数，正常用户偶发点错不受影响。
 */
@Service
public class CaptchaCheckLockService {

    private static final String FAIL_COUNT_KEY_PREFIX = "riverflow:captcha:checkfail:";
    private static final String LOCK_KEY_PREFIX = "riverflow:captcha:checklock:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private OpenApiAuthProperties openApiAuthProperties;

    /** 触发锁定的连续失败次数 */
    @Value("${captcha.check-lock.max-fail-times:5}")
    private int maxFailTimes;

    /** 锁定时长（分钟） */
    @Value("${captcha.check-lock.lock-minutes:10}")
    private int lockMinutes;

    /**
     * 检查请求来源 IP 是否已被锁定
     *
     * @param request 当前请求
     * @return 锁定剩余秒数，未锁定返回 0
     */
    public long checkLocked(HttpServletRequest request) {
        String lockKey = LOCK_KEY_PREFIX + clientIp(request);
        String ttlStr = stringRedisTemplate.opsForValue().get(lockKey);
        if (ttlStr == null) {
            return 0;
        }
        Long ttl = stringRedisTemplate.getExpire(lockKey, TimeUnit.SECONDS);
        return ttl == null ? 0 : Math.max(ttl, 1);
    }

    /**
     * 记录一次校验失败，达到阈值后锁定来源 IP
     *
     * @param request 当前请求
     * @return 当前累计失败次数
     */
    public int recordFailure(HttpServletRequest request) {
        String ip = clientIp(request);
        String failKey = FAIL_COUNT_KEY_PREFIX + ip;
        Long count = stringRedisTemplate.opsForValue().increment(failKey);
        if (count == null) {
            return 1;
        }
        // 失败次数有效期与锁定窗口保持一致
        stringRedisTemplate.expire(failKey, Duration.ofMinutes(lockMinutes));

        if (count >= maxFailTimes) {
            stringRedisTemplate.opsForValue().set(LOCK_KEY_PREFIX + ip, "1", Duration.ofMinutes(lockMinutes));
            stringRedisTemplate.delete(failKey);
        }
        return count.intValue();
    }

    /**
     * 校验成功后清除失败记录
     *
     * @param request 当前请求
     */
    public void clearFailure(HttpServletRequest request) {
        stringRedisTemplate.delete(FAIL_COUNT_KEY_PREFIX + clientIp(request));
    }

    private String clientIp(HttpServletRequest request) {
        return RealIpExtractor.extract(request, openApiAuthProperties.getTrustedProxies());
    }
}

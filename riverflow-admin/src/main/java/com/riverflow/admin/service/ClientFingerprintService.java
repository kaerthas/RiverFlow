package com.riverflow.admin.service;

import com.riverflow.admin.infra.openapi.OpenApiAuthProperties;
import com.riverflow.admin.infra.openapi.RealIpExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 客户端指纹服务
 * <p>
 * 由客户端真实 IP（仅信任已配置代理网段转发来的 Header）与 UA 摘要组成，
 * 用于验证码 generate/check、check/login 之间的同源绑定：
 * 要求获取验证码、提交验证、发起登录的是同一客户端，
 * 拦截"A 机器批量拉图、B 机器集中提交"的分工式自动化。
 */
@Service
public class ClientFingerprintService {

    @Autowired
    private OpenApiAuthProperties openApiAuthProperties;

    /**
     * 计算当前请求的客户端指纹
     *
     * @param request 当前请求
     * @return 指纹串，格式为 "ip\nuaHash"
     */
    public String fingerprint(HttpServletRequest request) {
        return clientIp(request) + "\n" + uaHash(request);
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

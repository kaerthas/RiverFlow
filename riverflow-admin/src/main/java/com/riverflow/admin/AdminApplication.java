package com.riverflow.admin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * RiverFlow 管理后台启动类
 */
@EnableScheduling
@SpringBootApplication(scanBasePackages = {"com.riverflow"})
public class AdminApplication {

    public static void main(String[] args) {
        // fastjson2 安全模式：完全禁用 AutoType 解析，缓解 QVD-2026-45876（2.0.62 及以下版本
        // 未开启 SupportAutoType 时仍可通过 @type 哈希碰撞绕过白名单）。
        // 必须在 fastjson2 类加载前设置，业务代码未使用 @type 反序列化，对业务无影响。
        System.setProperty("fastjson2.parser.safeMode", "true");
        SpringApplication.run(AdminApplication.class, args);
    }
}

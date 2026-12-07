package com.riverflow.admin.config;

import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.validator.ImageCaptchaValidator;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import cloud.tianai.captcha.validator.impl.SimpleImageCaptchaValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 验证码校验器配置
 * <p>
 * tianai 默认匹配容差为 2%（600px 背景图约 ±12px），对滑块而言过于宽松，
 * 脚本求解的缺口坐标即使偏差较大也能通过。
 * 这里以自定义校验器覆盖 starter 的自动装配（其标注了 @ConditionalOnMissingBean），
 * 按验证码类型区分容差：
 * <ul>
 *   <li>滑块类：收紧到 0.6%（约 ±3.6px），真人手动对齐不受影响</li>
 *   <li>文字点选：保持 3%（约 ±18px），容差需覆盖一个文字块的范围，过严会点不中</li>
 * </ul>
 */
@Slf4j
@Configuration
public class CaptchaValidatorConfiguration {

    /** 滑块类匹配容差（缺口位置百分比，相对于背景图宽度） */
    @Value("${captcha.slider-tolerant:0.006}")
    private float sliderTolerant;

    /** 文字点选匹配容差（点击位置百分比，相对于背景图宽度） */
    @Value("${captcha.click-tolerant:0.03}")
    private float clickTolerant;

    @Bean
    public ImageCaptchaValidator imageCaptchaValidator() {
        log.info("注册自定义验证码校验器，滑块容差: {}, 点选容差: {}", sliderTolerant, clickTolerant);
        return new SimpleImageCaptchaValidator() {
            @Override
            public Float recalculateTolerant(Float tolerant, ImageCaptchaTrack track, AnyMap data) {
                String type = data.getString(TYPE_KEY, CaptchaTypeConstant.SLIDER);
                if (CaptchaTypeConstant.WORD_IMAGE_CLICK.equals(type)) {
                    return clickTolerant;
                }
                return sliderTolerant;
            }
        };
    }
}

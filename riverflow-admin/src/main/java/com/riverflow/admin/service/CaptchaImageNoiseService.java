package com.riverflow.admin.service;

import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.CubicCurve2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 验证码题图加噪服务
 * <p>
 * 题图必须以下发（浏览器要渲染），无法对传输本身保密；
 * 可加固的方向是抬高自动化求解成本：在生成后对背景图叠加随机噪点与干扰曲线，
 * 干扰 OCR 文字识别与模板匹配建库。
 * <p>
 * 噪点/曲线的数量、位置、颜色、透明度逐次随机，同一张底图每次下发的图样都不同，
 * 使基于固定图库的模板匹配失效；真人识别基本不受影响。
 * <p>
 * 只处理背景图（文字点选的答案文字渲染在背景图上），提示条 templateImage 保持清晰。
 * 答案坐标保存在服务端，加噪只改变下发图样，不影响校验逻辑。
 * <p>
 * 加噪失败时降级为下发原图，不阻断验证码生成。
 */
@Slf4j
@Service
public class CaptchaImageNoiseService {

    private static final String DATA_URI_PREFIX = "data:image/";
    private static final String BASE64_MARKER = ";base64,";

    /** 干扰曲线数量下限 */
    private static final int MIN_CURVES = 3;
    /** 干扰曲线数量上限 */
    private static final int MAX_CURVES = 5;
    /** 噪点密度（占像素总数比例） */
    private static final double NOISE_DENSITY = 0.005;

    private final SecureRandom random = new SecureRandom();

    /** 是否启用题图加噪 */
    @Value("${captcha.noise.enabled:true}")
    private boolean enabled;

    /**
     * 对验证码背景图叠加随机噪点与干扰曲线
     *
     * @param vo 生成完毕的验证码数据，backgroundImage 为 data:image base64
     */
    public void applyNoise(ImageCaptchaVO vo) {
        if (!enabled || vo == null || vo.getBackgroundImage() == null) {
            return;
        }
        String dataUri = vo.getBackgroundImage();
        int markerIndex = dataUri.indexOf(BASE64_MARKER);
        if (!dataUri.startsWith(DATA_URI_PREFIX) || markerIndex < 0) {
            return;
        }
        String format = dataUri.substring(DATA_URI_PREFIX.length(), markerIndex);
        String base64 = dataUri.substring(markerIndex + BASE64_MARKER.length());
        try {
            byte[] imageBytes = Base64.getDecoder().decode(base64);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (image == null) {
                return;
            }
            BufferedImage noised = addNoise(image);
            vo.setBackgroundImage(dataUri.substring(0, markerIndex + BASE64_MARKER.length()) + encode(noised, format));
        } catch (Exception e) {
            // 加噪失败降级为原图，不阻断验证码生成
            log.warn("验证码题图加噪失败，本次下发原图: id={}", vo.getId(), e);
        }
    }

    /**
     * 叠加干扰曲线与噪点，返回新图（不修改入参）
     */
    private BufferedImage addNoise(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // 1. 随机干扰曲线：横贯全图的三次贝塞尔曲线
            int curves = MIN_CURVES + random.nextInt(MAX_CURVES - MIN_CURVES + 1);
            for (int i = 0; i < curves; i++) {
                CubicCurve2D curve = new CubicCurve2D.Float(
                        -10, random.nextInt(height),
                        random.nextInt(width), random.nextInt(height),
                        random.nextInt(width), random.nextInt(height),
                        width + 10, random.nextInt(height));
                g.setColor(randomColor(60, 130));
                g.setStroke(new BasicStroke(1.5f + random.nextFloat()));
                g.draw(curve);
            }

            // 2. 随机噪点
            int noiseCount = (int) (width * height * NOISE_DENSITY);
            for (int i = 0; i < noiseCount; i++) {
                g.setColor(randomColor(80, 170));
                g.fillRect(random.nextInt(width), random.nextInt(height), 1, 1);
            }
        } finally {
            g.dispose();
        }
        return target;
    }

    private Color randomColor(int minAlpha, int maxAlpha) {
        return new Color(random.nextInt(200), random.nextInt(200), random.nextInt(200),
                minAlpha + random.nextInt(maxAlpha - minAlpha + 1));
    }

    private String encode(BufferedImage image, String format) throws Exception {
        String imageFormat = "jpeg".equalsIgnoreCase(format) || "jpg".equalsIgnoreCase(format) ? "jpeg" : "png";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, imageFormat, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }
}

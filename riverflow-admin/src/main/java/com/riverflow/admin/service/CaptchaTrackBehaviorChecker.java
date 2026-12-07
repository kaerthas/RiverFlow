package com.riverflow.admin.service;

import cloud.tianai.captcha.validator.common.constant.TrackTypeConstant;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 滑块验证码轨迹行为校验
 * <p>
 * tianai-captcha 自带校验只比对 left 是否命中缺口（位置容差）与参数格式，
 * 不校验轨迹的"人味"，导致等距线性轨迹脚本可以稳定通过。
 * 本类在校验缺口位置之前，先对轨迹做行为特征分析，拦截明显的程序化轨迹。
 * <p>
 * 校验维度：轨迹点数、耗时、时间戳单调性、声明时长一致性、
 * 回退比例、速度离散程度（匀速直线轨迹判定）、纵向抖动、完全等间隔时间戳。
 * <p>
 * 文字点选（WORD_IMAGE_CLICK）的轨迹为点击点序列，结构与滑动轨迹不同，
 * 由 {@link #validateClick(ImageCaptchaTrack)} 单独校验：
 * 点击点数、点击间隔下限（真人识字+移动鼠标不可能瞬间完成）、完全等间隔时间戳。
 * <p>
 * 注意：tac SDK 上报的 x/y 为 pageX/pageY 页面绝对坐标，t 为相对毫秒，
 * 因此坐标类校验一律基于位移/振幅（差值），不校验绝对值；
 * 缺口位置匹配由 tianai 自带校验负责。
 */
@Slf4j
@Component
public class CaptchaTrackBehaviorChecker {

    /** 最少轨迹点数（真人滑动通常 30 点以上，SDK 低帧率也不低于 15） */
    private static final int MIN_TRACK_POINTS = 15;

    /** 最多轨迹点数（防恶意大包） */
    private static final int MAX_TRACK_POINTS = 500;

    /** 最短滑动耗时（毫秒），低于此值不可能是真人 */
    private static final long MIN_DURATION_MS = 400;

    /** 最长滑动耗时（毫秒） */
    private static final long MAX_DURATION_MS = 60_000;

    /** 终点横向位移与 left 的允许误差（left 由前端 SDK 决定，可能为空） */
    private static final float END_X_TOLERANCE = 8f;

    /** 允许的回退（x 反向移动）段数比例 */
    private static final double MAX_BACKWARD_RATIO = 0.25;

    /**
     * 速度变异系数（标准差/均值）下限。
     * 真人滑动先快后慢、速度波动明显；匀速直线轨迹 CV≈0。
     */
    private static final double MIN_SPEED_CV = 0.25;

    /** 纵向抖动允许的最大振幅（y 为页面绝对坐标，只约束振幅） */
    private static final float MAX_ABS_Y = 100f;

    /** 声明时长（stopTime-startTime）允许比轨迹实际耗时短的容差 */
    private static final long TIME_DURATION_TOLERANCE_MS = 2_000;

    /** 点选验证码：相邻两次点击的最小间隔（毫秒），真人识字并移动鼠标点击不可能更快 */
    private static final long MIN_CLICK_INTERVAL_MS = 150;

    /** 点选验证码：最大点击点数（提示字数有限，防恶意大包） */
    private static final int MAX_CLICK_POINTS = 10;

    /**
     * 校验轨迹行为特征
     *
     * @param data 前端提交的轨迹数据
     * @return 校验不通过的原因；通过返回 null
     */
    public String validate(ImageCaptchaTrack data) {
        List<ImageCaptchaTrack.Track> tracks = data.getTrackList();
        if (tracks == null || tracks.size() < MIN_TRACK_POINTS) {
            return "滑动轨迹数据不足[轨迹点数=" + (tracks == null ? 0 : tracks.size()) + "]";
        }
        if (tracks.size() > MAX_TRACK_POINTS) {
            return "滑动轨迹数据异常";
        }

        // 1. 基础数据完整性、时间戳单调性
        for (int i = 0; i < tracks.size(); i++) {
            ImageCaptchaTrack.Track p = tracks.get(i);
            if (p.getX() == null || p.getY() == null || p.getT() == null) {
                return "滑动轨迹数据异常";
            }
            if (i > 0 && p.getT() < tracks.get(i - 1).getT()) {
                return "滑动轨迹时间戳异常";
            }
        }

        // 2. 总耗时
        long duration = (long) (tracks.get(tracks.size() - 1).getT() - tracks.get(0).getT());
        if (duration < MIN_DURATION_MS || duration > MAX_DURATION_MS) {
            return "滑动耗时异常[耗时=" + duration + "ms]";
        }

        // 3. startTime/stopTime 与轨迹耗时一致性
        // 注意：SDK 上报的轨迹 t 是相对毫秒（从按下开始），startTime/stopTime 是绝对时间戳，
        // 两者量纲不同，只能比较"时长"。且 startTime 通常早于按下时刻（含用户犹豫时间），
        // 所以只要求声明时长大致覆盖轨迹实际耗时，不做上限约束
        if (data.getStartTime() != null && data.getStopTime() != null) {
            long declaredDuration = data.getStopTime() - data.getStartTime();
            if (declaredDuration <= 0 || declaredDuration > 120_000) {
                return "滑动时间数据异常";
            }
            if (declaredDuration + TIME_DURATION_TOLERANCE_MS < duration) {
                return "滑动时间数据异常";
            }
        }

        // 4. 横向位移合理性
        // 注意：tac SDK 上报的 x/y 是 pageX/pageY 绝对页面坐标，不是相对滑块的位移，
        // 因此不能校验起点的绝对值，只能基于位移（差值）判断；
        // 缺口位置匹配由 tianai 自带校验按 (末点x-首点x)/背景宽 的百分比完成
        float displacementX = tracks.get(tracks.size() - 1).getX() - tracks.get(0).getX();
        if (displacementX <= 0) {
            return "滑动轨迹位移异常";
        }
        if (data.getLeft() != null && Math.abs(displacementX - data.getLeft()) > END_X_TOLERANCE) {
            return "滑动轨迹终点异常";
        }

        // 5. 回退比例：真人极少大幅反向拖动
        int backwardCount = 0;
        for (int i = 1; i < tracks.size(); i++) {
            if (tracks.get(i).getX() < tracks.get(i - 1).getX()) {
                backwardCount++;
            }
        }
        double backwardRatio = (double) backwardCount / (tracks.size() - 1);
        if (backwardRatio > MAX_BACKWARD_RATIO) {
            return String.format("滑动轨迹行为异常[回退比例=%.2f]", backwardRatio);
        }

        // 6. 纵向抖动：真人手部必有 y 方向抖动，但抖动幅度有限（y 为页面绝对坐标，只比较振幅）
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (ImageCaptchaTrack.Track p : tracks) {
            minY = Math.min(minY, p.getY());
            maxY = Math.max(maxY, p.getY());
        }
        if (maxY - minY <= 0) {
            return "滑动轨迹行为异常[纵向无抖动]";
        }
        if (maxY - minY > MAX_ABS_Y) {
            return String.format("滑动轨迹数据异常[纵向振幅=%.1f]", maxY - minY);
        }

        // 7. 横向有效位移：至少经过若干个不同的 x 位置
        Set<Integer> distinctX = new HashSet<>();
        for (ImageCaptchaTrack.Track p : tracks) {
            distinctX.add(Math.round(p.getX()));
        }
        if (distinctX.size() < 5) {
            return "滑动轨迹数据不足[横向采样点=" + distinctX.size() + "]";
        }

        // 8. 速度离散程度：匀速直线轨迹判定
        double[] speeds = new double[tracks.size() - 1];
        double sum = 0;
        int validSegments = 0;
        for (int i = 1; i < tracks.size(); i++) {
            float dt = tracks.get(i).getT() - tracks.get(i - 1).getT();
            if (dt <= 0) {
                speeds[i - 1] = -1;
                continue;
            }
            float dx = tracks.get(i).getX() - tracks.get(i - 1).getX();
            speeds[i - 1] = dx / dt;
            sum += speeds[i - 1];
            validSegments++;
        }
        if (validSegments < MIN_TRACK_POINTS / 2) {
            return "滑动轨迹时间戳异常[有效速度段=" + validSegments + "]";
        }
        double mean = sum / validSegments;
        if (mean <= 0) {
            return "滑动轨迹行为异常[平均速度非正]";
        }
        double varianceSum = 0;
        for (double speed : speeds) {
            if (speed < 0) {
                continue;
            }
            varianceSum += (speed - mean) * (speed - mean);
        }
        double cv = Math.sqrt(varianceSum / validSegments) / mean;
        if (cv < MIN_SPEED_CV) {
            return String.format("滑动轨迹行为异常[速度离散度cv=%.3f]", cv);
        }

        // 9. 完全等间隔时间戳判定：脚本生成轨迹的时间间隔往往是固定常量，
        // 真人鼠标事件间隔受事件循环调度影响必然存在波动
        if (validSegments >= MIN_TRACK_POINTS / 2) {
            Long firstDt = null;
            boolean allSame = true;
            for (int i = 1; i < tracks.size(); i++) {
                long dt = (long) (tracks.get(i).getT() - tracks.get(i - 1).getT());
                if (dt <= 0) {
                    continue;
                }
                if (firstDt == null) {
                    firstDt = dt;
                } else if (dt != firstDt) {
                    allSame = false;
                    break;
                }
            }
            if (allSame && firstDt != null) {
                return "滑动轨迹行为异常";
            }
        }

        return null;
    }

    /**
     * 校验文字点选轨迹的行为特征
     * <p>
     * 点选轨迹是点击点序列（tianai 自带校验负责比对点击坐标与文字位置），
     * 这里只拦截明显的程序化点击：瞬间连点、完全等间隔。
     *
     * @param data 前端提交的轨迹数据
     * @return 校验不通过的原因；通过返回 null
     */
    public String validateClick(ImageCaptchaTrack data) {
        List<ImageCaptchaTrack.Track> trackList = data.getTrackList();
        // 注意：TAC SDK 点选会把每次 mousemove 也以 type=move 写入 trackList，
        // 真人操作轨迹总量可达数百点，这里只对总包大小兜底（防恶意大包），点击数在过滤后单独校验
        if (trackList == null || trackList.isEmpty() || trackList.size() > MAX_TRACK_POINTS) {
            return "点选轨迹数据异常";
        }

        // 只取点击点（与 tianai 自带校验一致过滤 type=CLICK；无 type 的点兼容视为点击）
        List<ImageCaptchaTrack.Track> tracks = new ArrayList<>();
        for (ImageCaptchaTrack.Track p : trackList) {
            if (p.getType() == null || TrackTypeConstant.CLICK.equalsIgnoreCase(p.getType())) {
                tracks.add(p);
            }
        }
        if (tracks.isEmpty() || tracks.size() > MAX_CLICK_POINTS) {
            return "点选轨迹数据异常";
        }

        // 1. 基础数据完整性、时间戳单调性
        for (int i = 0; i < tracks.size(); i++) {
            ImageCaptchaTrack.Track p = tracks.get(i);
            if (p.getX() == null || p.getY() == null || p.getT() == null) {
                return "点选轨迹数据异常";
            }
            if (i > 0 && p.getT() < tracks.get(i - 1).getT()) {
                return "点选轨迹时间戳异常";
            }
        }

        // 2. 相邻点击间隔下限：真人需要识别文字、移动鼠标，不可能瞬间连点
        for (int i = 1; i < tracks.size(); i++) {
            long interval = (long) (tracks.get(i).getT() - tracks.get(i - 1).getT());
            if (interval < MIN_CLICK_INTERVAL_MS) {
                return "点选轨迹行为异常";
            }
        }

        // 3. 完全等间隔点击：脚本常量间隔特征（至少需要 2 个间隔样本才能判定）
        if (tracks.size() > 2) {
            Long firstInterval = null;
            boolean allSame = true;
            for (int i = 1; i < tracks.size(); i++) {
                long interval = (long) (tracks.get(i).getT() - tracks.get(i - 1).getT());
                if (firstInterval == null) {
                    firstInterval = interval;
                } else if (interval != firstInterval) {
                    allSame = false;
                    break;
                }
            }
            if (allSame && firstInterval != null) {
                return "点选轨迹行为异常";
            }
        }

        return null;
    }
}

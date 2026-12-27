package com.github.tvbox.osc.util;

import android.graphics.Color;
import android.text.TextUtils;

import com.github.tvbox.osc.player.danmu.DanmuStyle;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;

public class DanmuHelper {
    public static boolean isOpen() {
        return Hawk.get(HawkConfig.DANMU_OPEN, true);
    }

    public static void setOpen(boolean open) {
        Hawk.put(HawkConfig.DANMU_OPEN, open);
    }

    /** 逐帧渲染引擎（跟随屏幕刷新）；关掉则用旧的 DFM 引擎。下次打开播放器生效 */
    public static boolean useFrameEngine() {
        return Hawk.get(HawkConfig.DANMU_ENGINE, 0) == 0;
    }

    public static void setFrameEngine(boolean frame) {
        Hawk.put(HawkConfig.DANMU_ENGINE, frame ? 0 : 1);
    }

    public static int getMaxLine() {
        return Hawk.get(HawkConfig.DANMU_MAX_LINE, 3);
    }

    public static void setMaxLine(int line) {
        Hawk.put(HawkConfig.DANMU_MAX_LINE, clamp(line, 1, 15));
    }

    public static float getSpeed() {
        return Hawk.get(HawkConfig.DANMU_SPEED, 1.5f);
    }

    public static void setSpeed(float speed) {
        Hawk.put(HawkConfig.DANMU_SPEED, speed);
    }

    public static float getAlpha() {
        return Hawk.get(HawkConfig.DANMU_ALPHA, 0.9f);
    }

    public static void setAlpha(float alpha) {
        Hawk.put(HawkConfig.DANMU_ALPHA, Math.max(0.1f, Math.min(alpha, 1.0f)));
    }

    public static float getSizeScale() {
        return Hawk.get(HawkConfig.DANMU_SIZE_SCALE, 0.8f);
    }

    public static void setSizeScale(float scale) {
        Hawk.put(HawkConfig.DANMU_SIZE_SCALE, Math.max(0.6f, Math.min(scale, 2.0f)));
    }

    public static int getStroke() {
        return Hawk.get(HawkConfig.DANMU_STROKE, 3);
    }

    public static void setStroke(int width) {
        Hawk.put(HawkConfig.DANMU_STROKE, Math.max(0, Math.min(width, 8)));
    }

    public static int getMargin() {
        return Hawk.get(HawkConfig.DANMU_MARGIN, 8);
    }

    public static void setMargin(int margin) {
        Hawk.put(HawkConfig.DANMU_MARGIN, Math.max(0, Math.min(margin, 32)));
    }

    public static boolean useRandomColor() {
        return Hawk.get(HawkConfig.DANMU_RANDOM_COLOR, false);
    }

    /** 随机色与渐变色互斥：打开一个就关掉另一个 */
    public static void setRandomColor(boolean randomColor) {
        Hawk.put(HawkConfig.DANMU_RANDOM_COLOR, randomColor);
        if (randomColor) Hawk.put(HawkConfig.DANMU_GRADIENT_COLOR, false);
        DanmuStyle.invalidate();
    }

    public static boolean useGradientColor() {
        return Hawk.get(HawkConfig.DANMU_GRADIENT_COLOR, false);
    }

    public static void setGradientColor(boolean gradient) {
        Hawk.put(HawkConfig.DANMU_GRADIENT_COLOR, gradient);
        if (gradient) Hawk.put(HawkConfig.DANMU_RANDOM_COLOR, false);
        DanmuStyle.invalidate();
    }

    /** 只给默认白色弹幕换色，发送者自选的彩色弹幕保持原样 */
    public static boolean keepCustomColor() {
        return Hawk.get(HawkConfig.DANMU_KEEP_CUSTOM_COLOR, false);
    }

    public static void setKeepCustomColor(boolean keep) {
        Hawk.put(HawkConfig.DANMU_KEEP_CUSTOM_COLOR, keep);
        DanmuStyle.invalidate();
    }

    /** 随机色池，存为 "#RRGGBB,#RRGGBB"；未设置或解析为空时用默认色池 */
    public static int[] getColorPool() {
        int[] parsed = parseColors(Hawk.get(HawkConfig.DANMU_COLOR_POOL, ""));
        return parsed.length > 0 ? parsed : DanmuStyle.DEFAULT_COLORS.clone();
    }

    public static void setColorPool(int[] colors) {
        Hawk.put(HawkConfig.DANMU_COLOR_POOL, colors == null ? "" : joinColors(colors));
        DanmuStyle.invalidate();
    }

    /** 渐变色池，每组颜色用 "," 分隔、组与组用 ";" 分隔；每组至少 2 个颜色 */
    public static int[][] getGradientPool() {
        String raw = Hawk.get(HawkConfig.DANMU_GRADIENT_POOL, "");
        List<int[]> groups = new ArrayList<>();
        if (!TextUtils.isEmpty(raw)) {
            for (String group : raw.split(";")) {
                int[] stops = parseColors(group);
                if (stops.length >= 2) groups.add(stops);
            }
        }
        if (groups.isEmpty()) {
            int[][] copy = new int[DanmuStyle.DEFAULT_GRADIENTS.length][];
            for (int i = 0; i < copy.length; i++) copy[i] = DanmuStyle.DEFAULT_GRADIENTS[i].clone();
            return copy;
        }
        return groups.toArray(new int[0][]);
    }

    public static void setGradientPool(int[][] gradients) {
        StringBuilder sb = new StringBuilder();
        if (gradients != null) {
            for (int[] group : gradients) {
                if (group == null || group.length < 2) continue;
                if (sb.length() > 0) sb.append(';');
                sb.append(joinColors(group));
            }
        }
        Hawk.put(HawkConfig.DANMU_GRADIENT_POOL, sb.toString());
        DanmuStyle.invalidate();
    }

    public static int getGradientDirection() {
        return Hawk.get(HawkConfig.DANMU_GRADIENT_DIRECTION, DanmuStyle.GRADIENT_HORIZONTAL);
    }

    public static void setGradientDirection(int direction) {
        Hawk.put(HawkConfig.DANMU_GRADIENT_DIRECTION, direction);
        DanmuStyle.invalidate();
    }

    /** 字体键：空=系统默认，system:serif 等=系统字体族，file:/绝对路径=导入的字体文件 */
    public static String getFont() {
        return Hawk.get(HawkConfig.DANMU_FONT, DanmuStyle.FONT_DEFAULT);
    }

    public static void setFont(String font) {
        Hawk.put(HawkConfig.DANMU_FONT, font == null ? DanmuStyle.FONT_DEFAULT : font);
        DanmuStyle.invalidate();
    }

    public static boolean isBold() {
        return Hawk.get(HawkConfig.DANMU_BOLD, false);
    }

    public static void setBold(boolean bold) {
        Hawk.put(HawkConfig.DANMU_BOLD, bold);
        DanmuStyle.invalidate();
    }

    /** 描边样式：0 = 描边，1 = 阴影 */
    public static int getStrokeStyle() {
        return Hawk.get(HawkConfig.DANMU_STROKE_STYLE, DanmuStyle.STROKE_OUTLINE);
    }

    public static void setStrokeStyle(int style) {
        Hawk.put(HawkConfig.DANMU_STROKE_STYLE, style);
        DanmuStyle.invalidate();
    }

    /** 特效弹幕总开关：关掉后所有弹幕都按普通样式画 */
    public static boolean isEffectEnabled() {
        return false; // personal.35: 特效弹幕已去掉
    }

    public static void setEffectEnabled(boolean enabled) {
        Hawk.put(HawkConfig.DANMU_EFFECT_ENABLED, enabled);
        DanmuStyle.invalidate();
    }

    /** 每 step 条普通滚动弹幕挑一条带皮肤，按条数算，弹幕密集时特效也跟着密 */
    public static int getEffectStep() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_STEP, 4);
    }

    public static void setEffectStep(int step) {
        Hawk.put(HawkConfig.DANMU_EFFECT_STEP, clamp(step, 2, 12));
        DanmuStyle.invalidate();
    }

    public static boolean effectHeart() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_HEART, true);
    }

    public static void setEffectHeart(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_HEART, on);
        DanmuStyle.invalidate();
    }

    public static boolean effectBlossom() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_BLOSSOM, true);
    }

    public static void setEffectBlossom(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_BLOSSOM, on);
        DanmuStyle.invalidate();
    }

    public static boolean effectBadge() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_BADGE, true);
    }

    public static void setEffectBadge(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_BADGE, on);
        DanmuStyle.invalidate();
    }

    public static boolean effectAurora() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_AURORA, true);
    }

    public static void setEffectAurora(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_AURORA, on);
        DanmuStyle.invalidate();
    }

    public static boolean effectCandy() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_CANDY, true);
    }

    public static void setEffectCandy(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_CANDY, on);
        DanmuStyle.invalidate();
    }

    public static boolean effectSword() {
        return Hawk.get(HawkConfig.DANMU_EFFECT_SWORD, true);
    }

    public static void setEffectSword(boolean on) {
        Hawk.put(HawkConfig.DANMU_EFFECT_SWORD, on);
        DanmuStyle.invalidate();
    }

    public static void resetEffects() {
        setEffectEnabled(true);
        setEffectStep(4);
        setEffectHeart(true);
        setEffectBlossom(true);
        setEffectBadge(true);
        setEffectAurora(true);
        setEffectCandy(true);
        setEffectSword(true);
    }

    /** 恢复默认配色与字体（不动行数/速度等显示参数） */
    public static void resetStyle() {
        Hawk.put(HawkConfig.DANMU_RANDOM_COLOR, false);
        Hawk.put(HawkConfig.DANMU_GRADIENT_COLOR, false);
        Hawk.put(HawkConfig.DANMU_KEEP_CUSTOM_COLOR, false);
        Hawk.put(HawkConfig.DANMU_COLOR_POOL, "");
        Hawk.put(HawkConfig.DANMU_GRADIENT_POOL, "");
        Hawk.put(HawkConfig.DANMU_GRADIENT_DIRECTION, DanmuStyle.GRADIENT_HORIZONTAL);
        Hawk.put(HawkConfig.DANMU_FONT, DanmuStyle.FONT_DEFAULT);
        Hawk.put(HawkConfig.DANMU_BOLD, false);
        Hawk.put(HawkConfig.DANMU_STROKE_STYLE, DanmuStyle.STROKE_OUTLINE);
        DanmuStyle.invalidate();
    }

    private static int[] parseColors(String raw) {
        if (TextUtils.isEmpty(raw)) return new int[0];
        List<Integer> list = new ArrayList<>();
        for (String part : raw.split(",")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            try {
                list.add(Color.parseColor(text.startsWith("#") ? text : "#" + text) | 0xFF000000);
            } catch (IllegalArgumentException ignored) {
            }
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    private static String joinColors(int[] colors) {
        StringBuilder sb = new StringBuilder();
        for (int c : colors) {
            if (sb.length() > 0) sb.append(',');
            sb.append(String.format("#%06X", c & 0xFFFFFF));
        }
        return sb.toString();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}

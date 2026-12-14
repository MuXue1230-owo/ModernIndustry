package io.github.muxue1230.mi.core.config;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 客户端配置的运行时值（主规格 8.5）。平台实现把加载器的客户端配置文件绑定到这些字段；
 * 通用代码只读这里。只影响本机显示，不影响存档和服务端。
 */
public final class MiClientConfig {
    /** 温度显示单位。 */
    public enum TemperatureUnit { CELSIUS, KELVIN }

    /** 压力显示单位。 */
    public enum PressureUnit { BAR, KPA }

    /** 渲染细节：完整、精简（粒子减半）、最简（粒子最少，传动轴不转）。 */
    public enum RenderDetail { FULL, REDUCED, MINIMAL }

    /** 水体污染时水变色。 */
    public static volatile boolean waterTint = true;
    public static volatile TemperatureUnit temperatureUnit = TemperatureUnit.CELSIUS;
    public static volatile PressureUnit pressureUnit = PressureUnit.BAR;
    public static volatile RenderDetail renderDetail = RenderDetail.FULL;

    private MiClientConfig() {}

    /** 设施装饰效果一次放几团粒子（完整 4、精简 2、最简 1）。 */
    public static int effectPasses(int full) {
        return switch (renderDetail) {
            case FULL -> full;
            case REDUCED -> Math.max(1, full / 2);
            case MINIMAL -> 1;
        };
    }

    /** 小装置（排气口、水泵、鼓风机）这一次要不要放粒子：精简时一半，最简时不放。 */
    public static boolean smallParticles(net.minecraft.util.RandomSource r) {
        return switch (renderDetail) {
            case FULL -> true;
            case REDUCED -> r.nextBoolean();
            case MINIMAL -> false;
        };
    }

    /** 传动轴、机械臂这类动画要不要动。 */
    public static boolean animations() {
        return renderDetail != RenderDetail.MINIMAL;
    }

    /** 按设置的单位格式化温度；decimals 是摄氏时的小数位，开尔文同样位数。 */
    public static String temperature(double celsius, int decimals) {
        return temperatureUnit == TemperatureUnit.KELVIN
                ? String.format(Locale.ROOT, "%." + decimals + "f K", celsius + 273.15)
                : String.format(Locale.ROOT, "%." + decimals + "f °C", celsius);
    }

    /** 按设置的单位格式化压力（输入 bar）：bar 一位小数，kPa 取整。 */
    public static String pressure(double bar) {
        return pressureUnit == PressureUnit.KPA
                ? String.format(Locale.ROOT, "%.0f kPa", bar * 100)
                : String.format(Locale.ROOT, "%.1f bar", bar);
    }

    private static final Pattern CELSIUS = Pattern.compile("(-?\\d[\\d,]*(?:\\.(\\d+))?)\\s?°C");
    private static final Pattern BAR = Pattern.compile("(-?\\d[\\d,]*(?:\\.\\d+)?)\\s?bar\\b");

    /** 默认单位以外时，把服务端写好的「870 °C」「5.0 bar」换成设置的单位；默认单位原样返回。 */
    public static String convertUnits(String text) {
        if (text == null || text.isEmpty()) return text;
        String out = text;
        if (temperatureUnit == TemperatureUnit.KELVIN && out.contains("°C")) {
            Matcher m = CELSIUS.matcher(out);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                Double c = number(m.group(1));
                int decimals = m.group(2) == null ? 0 : m.group(2).length();
                m.appendReplacement(sb, Matcher.quoteReplacement(c == null ? m.group()
                        : String.format(Locale.ROOT, "%." + decimals + "f K", c + 273.15)));
            }
            m.appendTail(sb);
            out = sb.toString();
        }
        if (pressureUnit == PressureUnit.KPA && out.contains("bar")) {
            Matcher m = BAR.matcher(out);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                Double b = number(m.group(1));
                m.appendReplacement(sb, Matcher.quoteReplacement(b == null ? m.group() : String.format(Locale.ROOT, "%.0f kPa", b * 100)));
            }
            m.appendTail(sb);
            out = sb.toString();
        }
        return out;
    }

    /** 是否需要换单位（默认单位时界面直接用原文，不改样式）。 */
    public static boolean convertsUnits() {
        return temperatureUnit != TemperatureUnit.CELSIUS || pressureUnit != PressureUnit.BAR;
    }

    private static Double number(String s) {
        try {
            return Double.parseDouble(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

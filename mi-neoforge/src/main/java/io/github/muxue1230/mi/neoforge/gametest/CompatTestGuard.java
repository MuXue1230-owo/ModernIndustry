package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 兼容游戏测试门卫（G1）：
 * <ul>
 * <li>只有对方模组确实未安装、且本次运行也没有通过 {@code -Dmi.expectedCompat} 要求它时，才允许跳过，并显式打印 {@code [MI-COMPAT-SKIP]}；</li>
 * <li>只要对方已安装（或在 {@code -Dmi.expectedCompat} 里声明期望存在）但适配器未处于 {@code active}，直接 fail，禁止静默空跑；</li>
 * <li>真正执行时打印 {@code [MI-COMPAT-RUN]}，供本地与 CI 校验真实执行次数。</li>
 * </ul>
 */
public final class CompatTestGuard {
    private static final Set<String> EXPECTED = parseExpected();

    private CompatTestGuard() {}

    private static Set<String> parseExpected() {
        String raw = System.getProperty("mi.expectedCompat", "").trim();
        if (raw.isEmpty()) return Set.of();
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 检查目标兼容适配器是否就绪。
     *
     * @return {@code true} 表示可以继续执行测试；{@code false} 表示允许跳过（已自动调用 {@code h.succeed()} 并记录日志）。
     * 若模组已装或被期望但适配器未激活，则调用 {@code h.fail(...)} 抛出测试失败。
     */
    public static boolean requireAdapter(GameTestHelper h, String modId, String testName) {
        boolean loaded = MiCompat.loaded(modId);
        boolean expected = EXPECTED.contains(modId);
        if (!loaded && !expected) {
            MiCore.LOGGER.info("[MI-COMPAT-SKIP] {}: mod '{}' not loaded", testName, modId);
            h.succeed();
            return false;
        }
        if (!loaded) {
            h.fail("期望兼容模组 '" + modId + "' 已安装（mi.expectedCompat=" + EXPECTED + "），但 ModList 未加载");
            return false;
        }
        if (!MiCompat.active(modId)) {
            h.fail("兼容模组 '" + modId + "' 已安装但适配器未激活（enabled=" + MiCompat.enabled(modId)
                    + ", failed=" + MiCompat.failed(modId) + "）");
            return false;
        }
        MiCore.LOGGER.info("[MI-COMPAT-RUN] {} (mod '{}')", testName, modId);
        return true;
    }

    /** 检查纯运行时验证模组（如 C3 FE 模组，不在 MiCompat.ADAPTERS 中）。 */
    public static boolean requireModLoaded(GameTestHelper h, String modId, String testName) {
        boolean loaded = MiCompat.loaded(modId);
        boolean expected = EXPECTED.contains(modId);
        if (!loaded && !expected) {
            MiCore.LOGGER.info("[MI-COMPAT-SKIP] {}: mod '{}' not loaded", testName, modId);
            h.succeed();
            return false;
        }
        if (!loaded) {
            h.fail("期望验证模组 '" + modId + "' 已安装（mi.expectedCompat=" + EXPECTED + "），但 ModList 未加载");
            return false;
        }
        MiCore.LOGGER.info("[MI-COMPAT-RUN] {} (mod '{}')", testName, modId);
        return true;
    }
}

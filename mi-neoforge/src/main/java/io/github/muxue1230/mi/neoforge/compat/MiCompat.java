package io.github.muxue1230.mi.neoforge.compat;

import io.github.muxue1230.mi.core.MiCore;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 第三方兼容适配器总表（主规格 7.7）：每个外部模组一个独立 Adapter，对方没装时不加载对应代码。
 * <p>
 * 隔离原则：
 * <ul>
 * <li>注册方块/物品的适配器（{@code registersContent = true}）只按「对方是否安装」注册内容，与 {@code mi-common.toml} 开关脱钩，
 * 避免客户端与服务端配置不一致导致注册表不匹配；开关只停用行为；</li>
 * <li>所有适配器初始化与回调均包在 {@link #safeRun} 里，捕获 {@link LinkageError} 与 {@link RuntimeException} 后标为停用，不拖垮整局。</li>
 * </ul>
 * 平衡方式（原始 / MI 平衡 / 自定义）见 {@link io.github.muxue1230.mi.neoforge.compat.balance.CompatBalance}。
 */
public final class MiCompat {
    /** 兼容等级定义。 */
    public enum CompatLevel {
        /** 深度适配：有独立方块/能力逻辑与平衡包。 */
        C0,
        /** 只读或单向适配：数据读取、材料互通。 */
        C1,
        /** 纯数据适配：配方、标签、燃料。 */
        C2,
        /** 通用接口即可：只做验证，不写适配代码。 */
        C3
    }

    /**
     * 适配器元数据：对方模组 id、等级、实测版本范围、是否有平衡包内容、是否注册方块/物品。
     */
    public record Adapter(String modId, CompatLevel level, String testedRange, boolean hasBalance, boolean registersContent) {
        public boolean loaded() {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        }

        /** 对方装了、配置没关、且初始化未因异常停用。 */
        public boolean active() {
            return loaded() && enabled(modId) && !failed(modId);
        }

        public String displayName() {
            if (ModList.get() == null) return modId;
            return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getDisplayName()).orElse(modId);
        }
    }

    public static final List<Adapter> ADAPTERS = List.of(
            new Adapter("create", CompatLevel.C0, "[6.0.11,7)", true, true),
            new Adapter("mekanism", CompatLevel.C0, "[10.7.19,10.8)", true, false),
            new Adapter("immersiveengineering", CompatLevel.C0, "[12.4.2,13)", true, false),
            new Adapter("ae2", CompatLevel.C1, "[19.2.20,20)", false, false));

    public static final ModConfigSpec SPEC;
    private static final Map<String, ModConfigSpec.BooleanValue> ENABLED = new HashMap<>();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
    private static final Map<String, Boolean> TEST_ENABLED_OVERRIDE = new ConcurrentHashMap<>();

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Third-party compatibility adapters. An adapter only loads when its mod is installed; set false to turn off its behavior.",
                "第三方兼容适配器：对方装了才加载，设为 false 可单独停用行为（已注册的兼容方块仍保留以避免双端注册表不一致）。").push("compat");
        for (Adapter a : ADAPTERS) {
            ENABLED.put(a.modId(), b.comment(a.level() + " adapter for " + a.modId() + " (tested " + a.testedRange() + ")")
                    .define(a.modId(), true));
        }
        b.pop();
        SPEC = b.build();
    }

    private MiCompat() {}

    /** 模组构造时调用：按需加载各个适配器（内容注册与行为初始化解耦，异常自动隔离）。 */
    public static void initAdapters(IEventBus modBus) {
        // 1. 注册内容（方块/物品/方块实体）：只看对方装没装，不受配置开关影响，确保客户端和服务端注册表一致
        if (loaded("create")) {
            safeRun("create", "registerContent", () -> io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.registerContent(modBus));
        }

        // 2. 行为初始化：受配置开关控制，且跳过上面注册阶段已失败的适配器
        if (active("mekanism")) {
            safeRun("mekanism", "init", () -> io.github.muxue1230.mi.neoforge.compat.mekanism.MekanismCompat.init(modBus));
        }
        if (active("ae2")) {
            safeRun("ae2", "init", io.github.muxue1230.mi.neoforge.compat.ae2.Ae2Compat::init);
        }
        if (active("immersiveengineering")) {
            safeRun("immersiveengineering", "init", () -> {
                // 燃气轮机也能烧沉浸工程的生物柴油（36 kJ/mB，同 tools/gen_compat.py 的 BIODIESEL_J）；其余互通都在数据里
                io.github.muxue1230.mi.machines.logic.GasTurbineLogic.FUELS.put(
                        net.minecraft.resources.ResourceLocation.parse("immersiveengineering:biodiesel"), 36_000L);
            });
        }
    }

    /**
     * 异常隔离执行器：捕获 {@link LinkageError}（对方 API 变动）与 {@link RuntimeException}，
     * 记清对方版本与建议范围后标为停用，游戏照常启动。
     */
    public static boolean safeRun(String modId, String phase, Runnable action) {
        try {
            action.run();
            return true;
        } catch (LinkageError | RuntimeException e) {
            FAILED.add(modId);
            String range = adapter(modId).map(Adapter::testedRange).orElse("unknown");
            MiCore.LOGGER.error("兼容适配器 {}（已装版本 {}，实测范围 {}）在 {} 阶段失败，已自动停用：{}",
                    modId, installedVersion(modId), range, phase, e.toString(), e);
            return false;
        }
    }

    public static String installedVersion(String modId) {
        if (ModList.get() == null) return "unknown";
        return ModList.get().getModContainerById(modId)
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("not-loaded");
    }

    /**
     * 产物统一（开发规格 v1 §8.2）：装了 Mekanism 或沉浸工程时，现代工业炼出的铅锭改成对方的铅锭（Mekanism 优先），
     * 整合包里只有一种铅锭作为主产物。通用设置阶段调用，物品注册已完成。
     */
    public static void unifyOutputs() {
        java.util.List<net.minecraft.resources.ResourceLocation> lead = new java.util.ArrayList<>();
        if (active("mekanism")) lead.add(net.minecraft.resources.ResourceLocation.parse("mekanism:ingot_lead"));
        if (active("immersiveengineering")) lead.add(net.minecraft.resources.ResourceLocation.parse("immersiveengineering:ingot_lead"));
        io.github.muxue1230.mi.process.OutputUnification.prefer(io.github.muxue1230.mi.machines.MiItems.LEAD_INGOT.get(), lead);
    }

    public static Optional<Adapter> adapter(String modId) {
        return ADAPTERS.stream().filter(a -> a.modId().equals(modId)).findFirst();
    }

    public static boolean loaded(String modId) {
        return ModList.get() != null && ModList.get().isLoaded(modId);
    }

    public static boolean failed(String modId) {
        return FAILED.contains(modId);
    }

    public static boolean enabled(String modId) {
        Boolean override = TEST_ENABLED_OVERRIDE.get(modId);
        if (override != null) return override;
        var v = ENABLED.get(modId);
        if (v == null) return false;
        try {
            return v.get();
        } catch (IllegalStateException e) {
            return v.getDefault();  // 配置还没加载（极早期）时按默认
        }
    }

    public static boolean active(String modId) {
        return adapter(modId).map(Adapter::active).orElse(false);
    }

    public static List<Adapter> activeAdapters() {
        return ADAPTERS.stream().filter(Adapter::active).toList();
    }

    /** 当前活跃且真正包含平衡包的适配器（用于注册数据包和创建世界平衡设置界面）。 */
    public static List<Adapter> balanceAdapters() {
        return ADAPTERS.stream().filter(a -> a.active() && a.hasBalance()).toList();
    }

    /** 测试专用：临时覆盖适配器配置开关（传 null 恢复）。 */
    public static void setEnabledOverrideForTest(String modId, @Nullable Boolean enabled) {
        if (enabled == null) TEST_ENABLED_OVERRIDE.remove(modId);
        else TEST_ENABLED_OVERRIDE.put(modId, enabled);
    }

    /** 测试专用：清空某适配器的失败标记。 */
    public static void clearFailedForTest(String modId) {
        FAILED.remove(modId);
    }
}


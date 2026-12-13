package io.github.muxue1230.mi.neoforge.compat;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

/**
 * 第三方兼容适配器总表（主规格 7.7）：每个外部模组一个独立 Adapter，对方没装或在 mi-common.toml 里关掉时不加载对应代码。
 * 平衡方式（原始 / MI 平衡 / 自定义）见 {@link io.github.muxue1230.mi.neoforge.compat.balance.CompatBalance}。
 */
public final class MiCompat {
    /** 适配器：对方模组 id、等级（C0 / C1）。 */
    public record Adapter(String modId, String level) {
        public boolean loaded() {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        }

        /** 对方装了并且配置里没关。 */
        public boolean active() {
            return loaded() && enabled(modId);
        }

        public String displayName() {
            return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getDisplayName()).orElse(modId);
        }
    }

    public static final List<Adapter> ADAPTERS = List.of(
            new Adapter("create", "C0"),
            new Adapter("mekanism", "C0"),
            new Adapter("immersiveengineering", "C0"),
            new Adapter("ae2", "C1"));

    public static final ModConfigSpec SPEC;
    private static final java.util.Map<String, ModConfigSpec.BooleanValue> ENABLED = new java.util.HashMap<>();

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Third-party compatibility adapters. An adapter only loads when its mod is installed; set false to turn it off.",
                "第三方兼容适配器：对方装了才加载，设为 false 可单独关掉。改动重启游戏后生效。").push("compat");
        for (Adapter a : ADAPTERS) {
            ENABLED.put(a.modId(), b.comment(a.level() + " adapter for " + a.modId()).define(a.modId(), true));
        }
        b.pop();
        SPEC = b.build();
    }

    private MiCompat() {}

    /** 模组构造时调用：加载各个启用的适配器（各自注册方块、事件）。适配器类只在这里按需加载。 */
    public static void initAdapters(net.neoforged.bus.api.IEventBus modBus) {
        if (active("create")) io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.init(modBus);
        if (active("mekanism")) io.github.muxue1230.mi.neoforge.compat.mekanism.MekanismCompat.init(modBus);
        if (active("ae2")) io.github.muxue1230.mi.neoforge.compat.ae2.Ae2Compat.init();
        if (active("immersiveengineering")) {
            // 燃气轮机也能烧沉浸工程的生物柴油（36 kJ/mB，同 tools/gen_compat.py 的 BIODIESEL_J）；其余互通都在数据里
            io.github.muxue1230.mi.machines.logic.GasTurbineLogic.FUELS.put(
                    net.minecraft.resources.ResourceLocation.parse("immersiveengineering:biodiesel"), 36_000L);
        }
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

    public static boolean enabled(String modId) {
        var v = ENABLED.get(modId);
        if (v == null) return false;
        try {
            return v.get();
        } catch (IllegalStateException e) {
            return v.getDefault();  // 配置还没加载（极早期）时按默认
        }
    }

    public static boolean active(String modId) {
        return ADAPTERS.stream().anyMatch(a -> a.modId().equals(modId) && a.active());
    }

    public static List<Adapter> activeAdapters() {
        return ADAPTERS.stream().filter(Adapter::active).toList();
    }
}

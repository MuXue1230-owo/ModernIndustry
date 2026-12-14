package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.core.config.MiClientConfig;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端配置（主规格 8.5，mi-client.toml，只影响本机显示）。加载 / 重载时把值写入 {@link MiClientConfig}，通用代码只读后者。
 */
public final class MiNeoForgeClientConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<MiClientConfig.TemperatureUnit> TEMPERATURE_UNIT;
    private static final ModConfigSpec.EnumValue<MiClientConfig.PressureUnit> PRESSURE_UNIT;
    private static final ModConfigSpec.EnumValue<MiClientConfig.RenderDetail> RENDER_DETAIL;
    private static final ModConfigSpec.BooleanValue WATER_TINT;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Display units", "显示单位").push("units");
        TEMPERATURE_UNIT = b.comment("Temperature unit in screens, tooltips, JEI and Jade: CELSIUS or KELVIN.",
                "界面、悬停提示、JEI 和 Jade 里的温度单位：CELSIUS（°C）或 KELVIN（K）。").defineEnum("temperature", MiClientConfig.TemperatureUnit.CELSIUS);
        PRESSURE_UNIT = b.comment("Pressure unit: BAR or KPA.", "压力单位：BAR 或 KPA。").defineEnum("pressure", MiClientConfig.PressureUnit.BAR);
        b.pop();
        b.comment("Rendering", "渲染").push("render");
        RENDER_DETAIL = b.comment("Render detail: FULL, REDUCED (half the machine particles) or MINIMAL (fewest particles, shafts do not spin).",
                "渲染细节：FULL 完整，REDUCED 设施粒子减半，MINIMAL 粒子最少、传动轴不转。").defineEnum("detail", MiClientConfig.RenderDetail.FULL);
        WATER_TINT = b.comment("Tint water in chunks with water pollution.", "水体污染的区块里水变色。").define("waterTint", true);
        b.pop();
        SPEC = b.build();
    }

    private MiNeoForgeClientConfig() {}

    static void apply(ModConfig config) {
        if (config.getSpec() != SPEC) return;
        MiClientConfig.temperatureUnit = TEMPERATURE_UNIT.get();
        MiClientConfig.pressureUnit = PRESSURE_UNIT.get();
        MiClientConfig.renderDetail = RENDER_DETAIL.get();
        boolean tint = WATER_TINT.get();
        if (tint != MiClientConfig.waterTint) {
            MiClientConfig.waterTint = tint;
            // 水色在区块网格编译时读，改了要重建网格
            if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) ClientHooks.rebuildChunks();
        }
    }

    /** 只在客户端加载的类，避免服务端碰到客户端代码。 */
    private static final class ClientHooks {
        static void rebuildChunks() {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.levelRenderer != null && mc.level != null) mc.levelRenderer.allChanged();
            });
        }
    }
}

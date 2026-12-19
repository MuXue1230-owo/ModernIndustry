package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * PLC 硬件部件参数表（设计规格 §3.6.2 / D17–D19 / D27–D29）：
 * ROM（程序容量）、RAM（数据格数 / 栈深 / 后台任务上限）、CPU（架构 ISA / 扫描周期预算 / 动态功率）。
 */
public final class PlcHardware {
    public enum Isa {
        GENERIC(0, "generic"),
        RISC(1, "risc"),
        CISC(2, "cisc");

        public final int code;
        public final String id;

        Isa(int code, String id) {
            this.code = code;
            this.id = id;
        }
    }

    public record RomSpec(int tier, int capacity) {}

    public record RamSpec(int tier, int cells, int maxCallDepth, int maxTasks) {}

    public record CpuSpec(int tier, Isa isa, int plcBudget, int centralBudget, int idleWatts, int fullWatts) {
        public int budget(boolean central) {
            return central ? centralBudget : plcBudget;
        }

        /** 功率 = 待机功率 + (满载功率 - 待机功率) × clamp(lastUsed / budget, 0, 1)。 */
        public double watts(boolean central, int lastUsed) {
            int cap = Math.max(1, budget(central));
            double ratio = Math.clamp((double) lastUsed / cap, 0.0, 1.0);
            return idleWatts + (fullWatts - idleWatts) * ratio;
        }
    }

    public static final RomSpec ROM_1 = new RomSpec(1, 256);
    public static final RomSpec ROM_2 = new RomSpec(2, 1024);
    public static final RomSpec ROM_3 = new RomSpec(3, 4096);
    public static final RomSpec ROM_4 = new RomSpec(4, 16384);

    public static final RamSpec RAM_1 = new RamSpec(1, 512, 8, 1);
    public static final RamSpec RAM_2 = new RamSpec(2, 4096, 32, 4);
    public static final RamSpec RAM_3 = new RamSpec(3, 32768, 128, 16);

    public static final CpuSpec CPU_GENERIC_1 = new CpuSpec(1, Isa.GENERIC, 256, 1024, 100, 500);
    /** 现有高速处理器改归 CISC II（规格 §3.6.2 / D28）。 */
    public static final CpuSpec CPU_CISC_2 = new CpuSpec(2, Isa.CISC, 512, 2048, 400, 2000);
    public static final CpuSpec CPU_RISC_2 = new CpuSpec(2, Isa.RISC, 768, 3072, 200, 800);
    public static final CpuSpec CPU_CISC_3 = new CpuSpec(3, Isa.CISC, 2048, 8192, 1200, 8000);
    public static final CpuSpec CPU_RISC_3 = new CpuSpec(3, Isa.RISC, 3072, 12288, 600, 3000);

    private PlcHardware() {}

    public static @Nullable RomSpec romOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item it = stack.getItem();
        if (it instanceof PlcRomItem r) return r.spec();
        return null;
    }

    public static @Nullable RamSpec ramOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item it = stack.getItem();
        if (it == MiItems.RAM_1.get()) return RAM_1;
        if (it == MiItems.RAM_2.get()) return RAM_2;
        if (it == MiItems.RAM_3.get()) return RAM_3;
        return null;
    }

    public static @Nullable CpuSpec cpuOf(ItemStack stack) {
        return switch (modelOf(stack)) {
            case RISC_1 -> CPU_GENERIC_1;
            case CISC_2 -> CPU_CISC_2;
            case RISC_2 -> CPU_RISC_2;
            case CISC_3 -> CPU_CISC_3;
            case RISC_3 -> CPU_RISC_3;
            case null -> null;
        };
    }

    /** 同一物品映射供 M6 和机器码后端共用。通用 I 的新目标为 RISC I。 */
    public static @Nullable CpuModel modelOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item it = stack.getItem();
        if (it == MiItems.CPU_1.get()) return CpuModel.RISC_1;
        if (it == MiItems.HIGH_SPEED_PROCESSOR.get()) return CpuModel.CISC_2;
        if (it == MiItems.RISC_CPU_2.get()) return CpuModel.RISC_2;
        if (it == MiItems.CISC_CPU_3.get()) return CpuModel.CISC_3;
        if (it == MiItems.RISC_CPU_3.get()) return CpuModel.RISC_3;
        return null;
    }

    public static boolean isHardware(ItemStack stack) {
        return romOf(stack) != null || ramOf(stack) != null || cpuOf(stack) != null;
    }

    /** 根据所需指令数给出建议的最小 ROM 等级（1–4；超过 16384 返回 4）。 */
    public static int minRomTierFor(int cost) {
        if (cost <= ROM_1.capacity()) return 1;
        if (cost <= ROM_2.capacity()) return 2;
        if (cost <= ROM_3.capacity()) return 3;
        return 4;
    }
}

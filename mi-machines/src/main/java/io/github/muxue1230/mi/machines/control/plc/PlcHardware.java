package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Physical capacities are in bytes. Runtime budgets use the current server profile. */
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

    public record RamSpec(int tier, int bytes, int maxTasks) {}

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

    public static final RomSpec ROM_1 = new RomSpec(1, 16 * 1024);
    public static final RomSpec ROM_2 = new RomSpec(2, 32 * 1024);
    public static final RomSpec ROM_3 = new RomSpec(3, 64 * 1024);
    public static final RomSpec ROM_4 = new RomSpec(4, 128 * 1024);
    public static final RomSpec ROM_5 = new RomSpec(5, 256 * 1024);

    public static final RamSpec RAM_1 = new RamSpec(1, 16 * 1024, 1);
    public static final RamSpec RAM_32 = new RamSpec(1, 32 * 1024, 2);
    public static final RamSpec RAM_2 = new RamSpec(2, 64 * 1024, 4);
    public static final RamSpec RAM_128 = new RamSpec(2, 128 * 1024, 8);
    public static final RamSpec RAM_3 = new RamSpec(3, 256 * 1024, 16);
    public static final RamSpec RAM_1M = new RamSpec(4, 1 << 20, 16);
    public static final RamSpec RAM_8M = new RamSpec(5, 8 << 20, 16);
    public static final RamSpec RAM_64M = new RamSpec(6, 64 << 20, 16);

    public static CpuSpec describe(io.github.muxue1230.mi.plc.profile.CpuProfile profile) {
        var model = profile.model();
        return new CpuSpec(model.tier, Isa.valueOf(model.hardware.isa().name()), profile.plcBudget(),
                profile.centralBudget(), profile.idleWatts(), profile.fullWatts());
    }

    public static final CpuSpec CPU_RISC_1 = describe(CpuModel.RISC_1.defaults());
    public static final CpuSpec CPU_CISC_2 = describe(CpuModel.CISC_2.defaults());
    public static final CpuSpec CPU_RISC_2 = describe(CpuModel.RISC_2.defaults());
    public static final CpuSpec CPU_CISC_3 = describe(CpuModel.CISC_3.defaults());
    public static final CpuSpec CPU_RISC_3 = describe(CpuModel.RISC_3.defaults());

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
        if (it == MiItems.RAM_1M.get()) return RAM_1M;
        if (it == MiItems.RAM_8M.get()) return RAM_8M;
        if (it == MiItems.RAM_64M.get()) return RAM_64M;
        if (it == MiItems.RAM_32.get()) return RAM_32;
        if (it == MiItems.RAM_128.get()) return RAM_128;
        return null;
    }

    public static @Nullable CpuSpec cpuOf(ItemStack stack) {
        return switch (modelOf(stack)) {
            case RISC_1 -> CPU_RISC_1;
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
        return romOf(stack) != null || ramOf(stack) != null || cpuOf(stack) != null
                || stack.getItem() instanceof PlcNvramItem || stack.getItem() instanceof PlcUpsItem
                || stack.getItem() instanceof io.github.muxue1230.mi.api.plc.PlcExpansionItem
                || stack.is(MiItems.PLC_BACKPLANE.get());
    }

}

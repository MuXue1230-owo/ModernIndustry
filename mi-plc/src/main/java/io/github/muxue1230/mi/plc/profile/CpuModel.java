package io.github.muxue1230.mi.plc.profile;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscOp;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;
import io.github.muxue1230.mi.plc.risc.RiscOp;

import java.util.List;
import java.util.Locale;

import static io.github.muxue1230.mi.plc.Target.Isa.*;

/** 已有五个物品对应的物理 CPU。CISC Mode 0 只是一种执行模式。 */
public enum CpuModel {
    RISC_1("cpu_1", RISC, 1, 4096, 100, 500, 1),
    CISC_2("high_speed_processor", CISC, 2, 8192, 400, 2000, 2),
    RISC_2("risc_cpu_2", RISC, 2, 12288, 200, 800, 3),
    CISC_3("cisc_cpu_3", CISC, 3, 32768, 1200, 8000, 8),
    RISC_3("risc_cpu_3", RISC, 3, 49152, 600, 3000, 12);

    private static final CpuModel[] MODELS = values();
    public final String id, item;
    public final int tier;
    public final Target hardware;
    private final int plc, idle, full, worldMultiplier;

    CpuModel(String item, Target.Isa isa, int tier, int plc, int idle, int full, int worldMultiplier) {
        this.id = name().toLowerCase(Locale.ROOT);
        this.item = item;
        this.tier = tier;
        this.hardware = new Target(isa, 4 << tier, tier == 3);
        this.plc = plc;
        this.idle = idle;
        this.full = full;
        this.worldMultiplier = worldMultiplier;
    }

    /** Rated full-load oscillator. The tier limit is shared so both architectures can overclock. */
    public int ratedHz() { return ratedHz(hardware.isa(), hardware.bits()); }

    public static int ratedHz(Target.Isa isa, int bits) {
        return switch (bits) {
            case 8 -> 800_000;
            case 16 -> isa == CISC ? 3_000_000 : 3_500_000;
            case 32 -> isa == CISC ? 14_000_000 : 15_000_000;
            default -> throw new IllegalArgumentException("CPU width " + bits);
        };
    }

    public static CpuModel fromId(String id) {
        for (var model : MODELS) if (model.id.equals(id)) return model;
        throw new IllegalArgumentException("Unknown CPU model " + id);
    }

    public static CpuModel fromItem(String item) {
        for (var model : MODELS) if (model.item.equals(item)) return model;
        throw new IllegalArgumentException("Unknown CPU item " + item);
    }

    public static CpuModel installed(Target cpu) {
        for (var model : MODELS) if (model.hardware.equals(cpu)) return model;
        throw new IllegalArgumentException("Unlisted hardware " + cpu);
    }

    public List<? extends InstructionSpec> instructions() {
        return hardware.isa() == RISC ? List.of(RiscOp.values()) : CiscOp.all();
    }

    public CpuProfile defaults() {
        return new CpuProfile(this, plc, plc * 4, idle, full, CpuProfile.standardPrices(this));
    }

    /** 世界调用额度沿用 M6 型号倍率，和用户调节的逻辑周期预算独立。 */
    public int worldCalls(int base, boolean central) {
        if (base < 0) throw new IllegalArgumentException("Negative world call limit");
        return (int) Math.min(Integer.MAX_VALUE, (long) base * worldMultiplier * (central ? 4 : 1));
    }
}

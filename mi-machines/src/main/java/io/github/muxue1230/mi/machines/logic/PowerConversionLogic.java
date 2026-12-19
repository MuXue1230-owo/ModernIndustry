package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.unit.FixedMath;
import io.github.muxue1230.mi.machines.power.CurrentTyped;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 电力电子变换站（主规格 4.6）：整流站、跟网 / 构网逆变站、DC-DC 变换站、直流换流站共用。
 * 从能源进线口取电，按效率送到能源出线口；进出两侧的电流类型由参数 current_in / current_out 决定。
 * <ul>
 *   <li>same_tier（整流、逆变）：只在同电压等级的进出线口之间送电；DC-DC 可以跨等级；</li>
 *   <li>grid = following：跟网，所在交流系统没有构网电源时不输出（由电网求解处理）；</li>
 *   <li>reversible（直流换流站）：扳手右键在整流（交流进、直流出）和逆变（直流进、交流出）之间切换。</li>
 * </ul>
 */
public final class PowerConversionLogic implements StructureLogic, CurrentTyped, io.github.muxue1230.mi.machines.power.PhaseSource,
        io.github.muxue1230.mi.machines.control.ControlWritable {
    public static final ResourceLocation TYPE = MiConstants.id("power_conversion");
    public static final ReasonCode TIER_MISMATCH = ReasonCode.of("conversion_tier_mismatch");

    private final long capacity;
    private final double efficiency;
    private final long idleLoss;
    private final boolean sameTier;
    private final boolean reversible;
    private final boolean following;
    private final CurrentType in;
    private final CurrentType out;
    /** 直流换流站当前在逆变（交换进出两侧的类型）。 */
    private boolean inverting;
    /** 由 PLC 切换了整流/逆变后，下一次 tick 刷新端口电网拓扑。 */
    private boolean dirtyTopology;
    private double power;
    /** 构网型逆变站（主规格 4.6）：频率偏移（Hz，±1）与相位，PLC 写 FREQUENCY（Hz）、PHASE_OFFSET（度，相对移相）。 */
    private final io.github.muxue1230.mi.machines.power.PhaseSource.State phase = new io.github.muxue1230.mi.machines.power.PhaseSource.State(50);
    private double frequencyOffset;
    private long lockedAt = Long.MIN_VALUE / 2;

    public PowerConversionLogic(CompoundTag p) {
        capacity = p.contains("capacity") ? p.getLong("capacity") : 1_000_000;
        efficiency = p.contains("efficiency") ? p.getDouble("efficiency") : 0.96;
        idleLoss = p.getLong("idle_loss");
        sameTier = p.getBoolean("same_tier");
        reversible = p.getBoolean("reversible");
        following = "following".equals(p.getString("grid"));
        in = CurrentType.byName(p.getString("current_in"), CurrentType.AC);
        out = CurrentType.byName(p.getString("current_out"), CurrentType.DC);
    }

    @Override public CurrentType currentIn() { return inverting ? out : in; }
    @Override public CurrentType currentOut() { return inverting ? in : out; }
    @Override public boolean outputFormsGrid() { return !following; }
    /** 整流时交流侧接到直流上二极管直通，照常工作。 */
    @Override public boolean inputTolerant() { return currentIn() == CurrentType.AC && currentOut() == CurrentType.DC; }

    @Override public double frequency(long now) { return phase.frequency(); }
    @Override public double phase(long now) { return phase.phase(now); }
    @Override public double voltage(long now) { return power > 0 || !following ? 1 : 0; }
    @Override public long ratedPower() { return capacity; }

    @Override
    public void lockTo(io.github.muxue1230.mi.machines.power.PhaseSource ref, long now) {
        phase.set(ref.phase(now), ref.frequency(now), now);
        lockedAt = now;
    }

    @Override
    public boolean writeControl(String field, double value) {
        if ("INVERTING".equals(field)) {
            if (!reversible) return false;
            boolean next = value != 0;
            if (next != inverting) {
                inverting = next;
                dirtyTopology = true;
            }
            return true;
        }
        if (following || currentOut() != CurrentType.AC) return false;
        switch (field) {
            case "FREQUENCY" -> frequencyOffset = value <= 0 ? 0 : Math.clamp(value - Math.round(phase.frequency() - frequencyOffset), -1, 1);
            case "PHASE_OFFSET" -> phase.shift(value, lastNow);
            default -> {
                return false;
            }
        }
        return true;
    }

    private long lastNow;

    public double power() {
        return power;
    }

    public boolean inverting() {
        return inverting;
    }

    @Override
    public int tickInterval() {
        return 2;
    }

    /** IGBT 阀组（研究主题）占全部功率阀组的比例：全换上时损耗和空载损耗减半。 */
    private double igbtShare;
    static final double IGBT_SAVING = 0.5;

    public double igbtShare() {
        return igbtShare;
    }

    /** 当前效率：IGBT 阀组越多，损耗（1 − 效率）越小。 */
    public double efficiency() {
        return 1 - (1 - efficiency) * (1 - IGBT_SAVING * igbtShare);
    }

    @Override
    public void onFormed(StructureContext ctx) {
        int igbt = ctx.memberCount(io.github.muxue1230.mi.machines.MiBlocks.IGBT_VALVE.get());
        int thyristor = ctx.memberCount(io.github.muxue1230.mi.machines.MiBlocks.POWER_VALVE.get());
        igbtShare = igbt + thyristor == 0 ? 0 : igbt / (double) (igbt + thyristor);
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (dirtyTopology) {
            dirtyTopology = false;
            if (ctx.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                for (PortInfo p : ctx.ports()) io.github.muxue1230.mi.machines.power.LineNetworks.get(sl).invalidate(p.pos());
            }
        }
        List<EnergyPortBlockEntity> ins = new ArrayList<>(), outs = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            if (ctx.level().getBlockEntity(p.pos()) instanceof EnergyPortBlockEntity ep
                    && ep.medium().equals(io.github.muxue1230.mi.api.energy.EnergyMedium.ELECTRIC)) {
                (ep.isProducer() ? outs : ins).add(ep);
            }
        }
        lastNow = ctx.level().getGameTime();
        if (lastNow - lockedAt > 20) {
            phase.setFrequency(io.github.muxue1230.mi.machines.power.GridSync.ratedFrequency(ctx.level()) + frequencyOffset, lastNow);
        }
        int step = Math.min(dt, 20);
        long budget = FixedMath.mulDiv(capacity, step, 20);
        double eff = efficiency();
        long idle = Math.round(FixedMath.mulDiv(idleLoss, step, 20) * (1 - IGBT_SAVING * igbtShare));
        long moved = 0;
        boolean tierOk = false;
        for (EnergyPortBlockEntity src : ins) {
            for (EnergyPortBlockEntity dst : outs) {
                if (sameTier && src.tier() != dst.tier()) continue;
                tierOk = true;
                long room = dst.buffer().capacity() - dst.buffer().stored();
                long want = Math.min(budget - moved, Math.min(src.buffer().stored(), (long) Math.ceil(room / eff)));
                if (want <= 0) continue;
                long drawn = src.draw(want);
                long left = Math.round(drawn * eff);
                long put = dst.produce(left, 0);
                moved += drawn;
                if (put < left) src.buffer().insert(Math.round((left - put) / eff), false);
            }
        }
        if (moved > 0 && idle > 0) for (EnergyPortBlockEntity src : ins) idle -= src.draw(idle);
        power = moved * 20.0 / step;
        if (moved > 0) {
            ctx.running();
            ctx.setActive(true);
        } else {
            ctx.setActive(false);
            if (sameTier && !ins.isEmpty() && !outs.isEmpty() && !tierOk) ctx.fault(TIER_MISMATCH);
            else ctx.blocked(ReasonCode.NO_ENERGY);
        }
        ctx.markDirty();
    }

    /** 直流换流站：扳手右键切换整流 / 逆变。 */
    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        if (!reversible || !stack.is(io.github.muxue1230.mi.multiblock.MiMultiblock.WRENCH.get())) return false;
        inverting = !inverting;
        dirtyTopology = false;
        player.displayClientMessage(Component.translatable(inverting ? "mi.hvdc.inverting" : "mi.hvdc.rectifying"), true);
        for (PortInfo p : ctx.ports()) {
            if (ctx.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                io.github.muxue1230.mi.machines.power.LineNetworks.get(sl).invalidate(p.pos());
            }
        }
        ctx.markDirty();
        return true;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("power", Math.round(power));
        if (reversible) sink.put("inverting", inverting ? 1 : 0);
        if (!following && currentOut() == CurrentType.AC) sink.put("frequency", Math.round(phase.frequency() * 100) / 100.0);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("inverting", inverting);
        tag.putDouble("frequency_offset", frequencyOffset);
        phase.save(tag);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        inverting = tag.getBoolean("inverting");
        frequencyOffset = tag.getDouble("frequency_offset");
        phase.load(tag);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("inverting", inverting);
        tag.putDouble("frequency_offset", frequencyOffset);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("inverting")) writeControl("INVERTING", tag.getBoolean("inverting") ? 1 : 0);
        if (tag.contains("frequency_offset")) frequencyOffset = Math.clamp(tag.getDouble("frequency_offset"), -1.0, 1.0);
    }

}

package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;

/**
 * 小型蒸汽机 {@code mi:steam_engine}（MVP 规格附属结构：3×2×3，20 kW 机械功率，供电力之前的破碎机使用；
 * 主规格 4.1 机械能的典型来源；早期直流发电机由它带动）。
 * <ul>
 *   <li>往复式活塞机：低压蒸汽 1 mB = 2 kJ、高压过热蒸汽 1 mB = 3 kJ 可用焓降，效率 15%；
 *       满负荷 20 kW 时吃低压蒸汽约 67 mB/s，一台燃煤小锅炉（约 120 mB/s）带得动；</li>
 *   <li>轴口转速 120 rpm（和电动机一样，能直接带颚式破碎机、锻压机，或经齿轮箱变速）；</li>
 *   <li>轴口存满时自动减少进汽，不浪费蒸汽；</li>
 *   <li>乏汽 80% 冷凝成 60 °C 的水，从流体出口出（没有出口或满了就排到大气）。</li>
 * </ul>
 */
public final class SteamEngineLogic implements StructureLogic, io.github.muxue1230.mi.machines.control.ValveControlled,
        io.github.muxue1230.mi.machines.control.ControlWritable {
    public static final ResourceLocation TYPE = MiConstants.id("steam_engine");
    private static final long HP_JOULES_PER_MB = 3_000;
    private static final long LP_JOULES_PER_MB = 2_000;

    private final long ratedPower;
    private final double efficiency;
    private final double ratedRpm;
    private final double condensate;
    private final int tickInterval;

    private double power;
    private double flow;
    private boolean running;
    /** 进汽阀开度：-1 交给默认调速器（输出满自动减汽），0..100 手动固定开度（不自动减汽）。 */
    private int manual;
    /** 不足 1 mB 的进汽留到下次。 */
    private double steamCarry;

    public SteamEngineLogic(CompoundTag p) {
        this.ratedPower = p.contains("rated_power") ? p.getLong("rated_power") : 20_000;
        this.efficiency = p.contains("efficiency") ? p.getDouble("efficiency") : 0.15;
        this.ratedRpm = p.contains("rated_rpm") ? p.getDouble("rated_rpm") : 120;
        this.condensate = p.contains("condensate") ? p.getDouble("condensate") : 0.8;
        this.tickInterval = p.contains("tick_interval") ? p.getInt("tick_interval") : 4;
        this.manual = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
    }

    @Override
    public void setValveOpening(int percent) {
        manual = percent < 0 ? -1 : Math.min(100, percent);
    }

    @Override
    public int valveOpening() {
        return manual < 0 ? 100 : manual;
    }

    @Override
    public boolean writeControl(String field, double value) {
        if ("OPEN".equals(field)) {
            setValveOpening(value < 0 ? -1 : (int) Math.round(Math.clamp(value, 0.0, 100.0)));
            return true;
        }
        return false;
    }

    @Override
    public int tickInterval() {
        return tickInterval;
    }

    public double power() {
        return power;
    }

    public double rpm() {
        return running ? ratedRpm : 0;
    }

    /** 1 mB 蒸汽能出的轴功（J）。 */
    public double joulesPerMb(Fluid steam) {
        return (steam == MiFluids.HIGH_PRESSURE_STEAM.get() ? HP_JOULES_PER_MB : LP_JOULES_PER_MB) * efficiency;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        ServerLevel level = ctx.level();
        List<FluidPortBlockEntity> in = new ArrayList<>();
        List<FluidPortBlockEntity> out = new ArrayList<>();
        List<EnergyPortBlockEntity> shaft = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            var be = level.getBlockEntity(p.pos());
            if (be instanceof FluidPortBlockEntity fp) {
                if (p.role() == PortRole.INPUT) in.add(fp);
                else if (p.role() == PortRole.OUTPUT || p.role() == PortRole.BYPRODUCT) out.add(fp);
            } else if (be instanceof EnergyPortBlockEntity ep && ep.isProducer() && ep.medium().equals(EnergyMedium.MECHANICAL)) {
                shaft.add(ep);
            }
        }
        double seconds = Math.min(dt, 20) / 20.0;

        // 选进汽：高压优先
        Fluid steam = null;
        long available = 0;
        for (Fluid f : new Fluid[]{MiFluids.HIGH_PRESSURE_STEAM.get(), MiFluids.LOW_PRESSURE_STEAM.get()}) {
            long n = 0;
            for (FluidPortBlockEntity p : in) if (p.tank().fluid() == f) n += p.tank().amount();
            if (n > 0) {
                steam = f;
                available = n;
                break;
            }
        }
        double room = 0;
        for (EnergyPortBlockEntity p : shaft) room += p.buffer().capacity() - p.buffer().stored();
        if (manual == 0) {
            power = 0;
            flow = 0;
            running = false;
            ctx.idle();
            ctx.setActive(false);
            ctx.markDirty();
            return;
        }
        if (steam == null) {
            stop(ctx, ReasonCode.MISSING_INPUT);
            return;
        }
        if (manual < 0 && (shaft.isEmpty() || room < 1)) {
            stop(ctx, ReasonCode.OUTPUT_FULL);
            return;
        }
        double perMb = joulesPerMb(steam);
        double targetPower = manual < 0 ? Math.min(ratedPower * seconds, room) : ratedPower * (manual / 100.0) * seconds;
        double want = targetPower / perMb + steamCarry;
        long take = Math.min(available, (long) Math.floor(want));
        steamCarry = Math.min(1, Math.max(0, want - take));
        long left = take;
        for (FluidPortBlockEntity p : in) {
            if (left <= 0) break;
            if (p.tank().fluid() == steam) left -= p.tank().drain(steam, left, false).amount();
        }
        long used = take - left;
        double remaining = used * perMb;
        double before = remaining;
        for (EnergyPortBlockEntity p : shaft) {
            if (remaining < 1) break;
            remaining -= p.produce(Math.round(remaining), ratedRpm);
        }
        double delivered = before - Math.max(0, remaining);

        long water = Math.round(used * condensate);
        for (FluidPortBlockEntity p : out) {
            if (water <= 0) break;
            water -= p.tank().fill(Fluids.WATER, water, Temperature.ofCelsius(60), false);
        }
        for (FluidPortBlockEntity p : out) p.autoPush();

        flow = used / seconds;
        power = delivered / seconds;
        running = used > 0;
        if (running) {
            ctx.running();
            ctx.setActive(true);
        } else {
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            ctx.setActive(false);
        }
        ctx.markDirty();
    }

    private void stop(StructureContext ctx, ReasonCode reason) {
        power = 0;
        flow = 0;
        running = false;
        ctx.blocked(reason);
        ctx.setActive(false);
        ctx.markDirty();
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("rpm", Math.round(rpm()));
        sink.put("power", Math.round(power));
        sink.put("steam_flow", Math.round(flow));
        sink.put("rated_power", ratedPower);
        sink.put("open", manual);
        sink.put("auto", manual < 0 ? 1 : 0);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("steam_carry", steamCarry);
        tag.putBoolean("running", running);
        tag.putInt("manual", manual);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        steamCarry = tag.getDouble("steam_carry");
        running = tag.getBoolean("running");
        manual = tag.contains("manual") ? tag.getInt("manual") : -1;
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("manual", manual);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("manual")) setValveOpening(tag.getInt("manual"));
    }
}

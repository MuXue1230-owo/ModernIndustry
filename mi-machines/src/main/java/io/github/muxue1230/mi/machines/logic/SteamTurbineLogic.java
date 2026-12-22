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
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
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
 * 汽轮发电机组 {@code mi:steam_turbine}（设施规格 5.2）：蒸汽 → 轴功 → 电。
 * <ul>
 *   <li>每个叶片级每秒可通 100 mB 蒸汽；效率 24% + 2% × 级数，低压蒸汽再 ×0.8；发电机 95%；</li>
 *   <li>高压过热蒸汽 1 mB = 3 kJ，低压蒸汽 1 mB = 2 kJ（可用焓降）；</li>
 *   <li>输出口（MV 电或机械轴）存满时，内置调速阀自动减少进汽，不浪费蒸汽；</li>
 *   <li>冷凝水 90% 回到流体出口（满了就排掉）。</li>
 *   <li>转子有转动惯量（每级 5 kg·m²），额定 3000 rpm；发电机在 90% 额定转速以上才并网发电。
 *       内置调速阀按负载和转速误差调节进汽，每秒最多动 200%；负载突降时转速会先冲高再回落。</li>
 *   <li>调速阀可被基础控制器接管（VALVE 名字 开度，AUTO 交还）；转速超过 3300 rpm 紧急停机：
 *       关闭进汽、交还自动，转子惰转到 300 rpm 以下后自动复位。</li>
 *   <li>叶片运行中磨损（寿命 200 小时）；进汽低于 150 °C（蒸汽带水）时磨损 ×5。
 *       磨尽停机，手持涡轮叶片（每级 4 片）右键控制器更换。</li>
 * </ul>
 */
public final class SteamTurbineLogic implements StructureLogic, io.github.muxue1230.mi.machines.control.ValveControlled,
        io.github.muxue1230.mi.api.machine.WearView.Provider, io.github.muxue1230.mi.machines.power.PhaseSource,
        io.github.muxue1230.mi.machines.control.ControlWritable, io.github.muxue1230.mi.api.machine.MaintenanceTarget {
    private static final int SWAP_SECONDS = 120;
    private final MaintenanceSession maint = new MaintenanceSession();
    private final TurbineParts parts = new TurbineParts();
    public static final ReasonCode GENERATOR_FAULT = ReasonCode.of("generator_fault");
    public static final ReasonCode OVERSPEED = ReasonCode.of("overspeed");
    /** 并网后缺汽，被电网倒拖（没有发电机保护）。 */
    public static final ReasonCode REVERSE_POWER = ReasonCode.of("reverse_power");
    public static final double TRIP_RPM = 3300;
    private static final double RESET_RPM = 300;
    private static final double WET_STEAM_C = 150;
    public static final ResourceLocation TYPE = MiConstants.id("steam_turbine");
    private static final long HP_JOULES_PER_MB = 3_000;
    private static final long LP_JOULES_PER_MB = 2_000;

    private final double flowPerStage;
    private final double baseEfficiency;
    private final double stageEfficiency;
    private final double lowPressureFactor;
    private final double generatorEfficiency;
    private final double ratedRpm;
    private final double condensate;
    private final int tickInterval;

    private final double inertiaPerStage;
    private final double governorRate;
    private final io.github.muxue1230.mi.core.machine.WearState blades;

    private double rpm;
    private double power;
    private double flow;
    /** 调速阀开度 0..1；manual < 0 为自动调节，否则为控制器写入的开度。 */
    private double valve;
    private int manual;
    private double tripRpm = TRIP_RPM;
    private boolean tripped;
    /** 同期并网（主规格 4.6）：频率相位、发电机绕组、保护闭锁。 */
    private final GeneratorSync sync;
    private long ratedPowerW = 1;
    /** 不足 1 mB 的进汽留到下次。 */
    private double steamCarry;

    public SteamTurbineLogic(CompoundTag p) {
        this.flowPerStage = p.contains("flow_per_stage") ? p.getDouble("flow_per_stage") : 100;
        this.baseEfficiency = p.contains("base_efficiency") ? p.getDouble("base_efficiency") : 0.24;
        this.stageEfficiency = p.contains("stage_efficiency") ? p.getDouble("stage_efficiency") : 0.02;
        this.lowPressureFactor = p.contains("low_pressure_factor") ? p.getDouble("low_pressure_factor") : 0.8;
        this.generatorEfficiency = p.contains("generator_efficiency") ? p.getDouble("generator_efficiency") : 0.95;
        this.ratedRpm = p.contains("rated_rpm") ? p.getDouble("rated_rpm") : 3000;
        this.condensate = p.contains("condensate") ? p.getDouble("condensate") : 0.9;
        this.tickInterval = p.contains("tick_interval") ? p.getInt("tick_interval") : 4;
        this.inertiaPerStage = p.contains("inertia_per_stage") ? p.getDouble("inertia_per_stage") : 5;
        this.governorRate = p.contains("governor_rate") ? p.getDouble("governor_rate") : 2.0;
        double hours = p.contains("blade_life_hours") ? p.getDouble("blade_life_hours") : 200;
        this.blades = new io.github.muxue1230.mi.core.machine.WearState("blades", Math.max(1, Math.round(hours * 3600 * 20)))
                .withSwap(false, SWAP_SECONDS);
        this.sync = new GeneratorSync(ratedRpm);
        this.sync.generator().withSwap(false, SWAP_SECONDS);
        this.manual = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
    }

    public GeneratorSync sync() {
        return sync;
    }

    @Override public double frequency(long now) { return sync.frequency(); }
    @Override public double phase(long now) { return sync.phase(now); }
    @Override public double voltage(long now) { return sync.voltage(); }
    @Override public long ratedPower() { return ratedPowerW; }
    @Override public void lockTo(io.github.muxue1230.mi.machines.power.PhaseSource ref, long now) { sync.lockTo(ref, now); }

    @Override
    public void unsynchronizedClose(ServerLevel level, double phaseDiff) {
        sync.unsynchronizedClose(phaseDiff, () -> {
            tripped = true;
            valve = 0;
        }, blades);
    }

    @Override
    public boolean writeControl(String field, double value) {
        return switch (field) {
            case "SP" -> sync.write("SETPOINT_RPM", value);
            case "OPEN" -> {
                setValveOpening(value < 0 ? -1 : (int) Math.round(Math.clamp(value, 0.0, 100.0)));
                yield true;
            }
            case "OVERSPEED" -> {
                tripRpm = Math.clamp(value, ratedRpm * 1.02, TRIP_RPM);
                yield true;
            }
            default -> sync.write(field, value);
        };
    }

    private static double omega(double rpm) {
        return rpm * Math.PI / 30;
    }

    private static double rpmOf(double omega) {
        return omega * 30 / Math.PI;
    }

    public double rpm() {
        return rpm;
    }

    public boolean tripped() {
        return tripped;
    }

    public io.github.muxue1230.mi.core.machine.WearState blades() {
        return blades;
    }

    @Override
    public void setValveOpening(int percent) {
        manual = percent < 0 ? -1 : Math.min(100, percent);
    }

    @Override
    public int valveOpening() {
        return (int) Math.round(valve * 100);
    }

    @Override
    public java.util.List<? extends io.github.muxue1230.mi.api.machine.WearView> wearParts() {
        return java.util.List.of(blades, sync.generator());
    }

    @Override
    public List<String> maintenanceParts() {
        return List.of("blades", "generator");
    }

    @Override
    public boolean acceptsSpare(String part, net.minecraft.world.item.ItemStack stack) {
        if ("blades".equalsIgnoreCase(part)) return stack.is(io.github.muxue1230.mi.machines.MiItems.TURBINE_BLADE.get());
        if ("generator".equalsIgnoreCase(part)) return stack.is(io.github.muxue1230.mi.machines.MiBlocks.COPPER_COIL.get().asItem());
        return false;
    }

    @Override
    public int spareCount(StructureContext ctx, String part) {
        if ("blades".equalsIgnoreCase(part)) return 4 * Math.max(1, ctx.segmentCount());
        if ("generator".equalsIgnoreCase(part)) return GeneratorSync.COILS_TO_REPAIR;
        return 0;
    }

    @Override
    public @org.jetbrains.annotations.Nullable String canStartMaintenance(StructureContext ctx, String part) {
        if (!"blades".equalsIgnoreCase(part) && !"generator".equalsIgnoreCase(part)) return "unknown_part";
        if (maint.isSwapping()) return "swapping";
        if (rpm > RESET_RPM) return "rpm_high";
        if (ctx.status() == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING) return "running";
        return null;
    }

    @Override
    public int requestMaintenance(StructureContext ctx, String part, @org.jetbrains.annotations.Nullable ResourceLocation preferredItem) {
        String p = part.toLowerCase(java.util.Locale.ROOT);
        if (canStartMaintenance(ctx, p) != null) {
            maint.markStatus(STATUS_REJECTED);
            return STATUS_REJECTED;
        }
        var port = MaintenanceSession.findPort(ctx);
        if (port == null) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        int need = spareCount(ctx, p);
        net.minecraft.world.item.Item pref = preferredItem == null ? null
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(preferredItem)
                .filter(i -> i != net.minecraft.world.item.Items.AIR).orElse(null);
        var taken = port.consumeSpares(s -> acceptsSpare(p, s), need, pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        var scrap = "blades".equals(p) ? new net.minecraft.world.item.ItemStack(io.github.muxue1230.mi.machines.MiItems.WORN_TURBINE_BLADE.get(), need)
                : net.minecraft.world.item.ItemStack.EMPTY;
        maint.start(ctx, p, SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(taken),
                taken, scrap);
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    private void completeMaintenance(MaintenanceSession.Completed done) {
        parts.complete(done, blades, sync.generator());
    }

    /** 手持涡轮叶片（每级 4 片）或 8 个铜线圈右键控制器：遵守停机且转速 < 300 rpm 与 120 s 检修规则（D01）。 */
    @Override
    public boolean useItem(StructureContext ctx, net.minecraft.world.item.ItemStack stack, net.minecraft.world.entity.player.Player player) {
        if (stack.is(io.github.muxue1230.mi.machines.MiBlocks.COPPER_COIL.get().asItem()) && sync.generator().damage() > 0) {
            String deny = canStartMaintenance(ctx, "generator");
            if (deny != null) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.maint.denied." + deny), true);
                return true;
            }
            var sample = stack.copyWithCount(1);
            if (!player.getAbilities().instabuild) {
                if (stack.getCount() < GeneratorSync.COILS_TO_REPAIR) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.generator.coils_needed", GeneratorSync.COILS_TO_REPAIR), true);
                    return false;
                }
                stack.shrink(GeneratorSync.COILS_TO_REPAIR);
            }
            maint.start(ctx, "generator", SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(sample),
                    sample, net.minecraft.world.item.ItemStack.EMPTY);
            return true;
        }
        if (!stack.is(io.github.muxue1230.mi.machines.MiItems.TURBINE_BLADE.get()) || blades.damage() == 0) return false;
        String deny = canStartMaintenance(ctx, "blades");
        if (deny != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.maint.denied." + deny), true);
            return true;
        }
        int need = 4 * Math.max(1, ctx.segmentCount());
        var sample = stack.copyWithCount(1);
        if (!player.getAbilities().instabuild) {
            if (stack.getCount() < need) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.turbine.blades_needed", need), true);
                return false;
            }
            stack.shrink(need);
        }
        var scrap = new net.minecraft.world.item.ItemStack(io.github.muxue1230.mi.machines.MiItems.WORN_TURBINE_BLADE.get(), need);
        maint.start(ctx, "blades", SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(sample),
                sample, scrap);
        return true;
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        int step = Math.min(dt, 20);
        int stages = Math.max(1, ctx.segmentCount());
        double seconds = step / 20.0;
        double inertia = inertiaPerStage * stages;
        double maxShaftPower = flowPerStage * stages * rotorFactor() * HP_JOULES_PER_MB * efficiency(stages);
        if (rpm > 0) {
            double kinetic = 0.5 * inertia * omega(rpm) * omega(rpm);
            kinetic = Math.max(0, kinetic - 0.02 * maxShaftPower * Math.max(0.2, rpm / ratedRpm) * seconds);
            rpm = rpmOf(Math.sqrt(2 * kinetic / inertia));
            if (rpm < 1) rpm = 0;
            power = 0;
            flow = 0;
            ctx.markDirty();
        }
        maint.updateSpares(ctx, this);
        maint.tick(ctx, dt, this::completeMaintenance);
    }

    @Override
    public int tickInterval() {
        return tickInterval;
    }

    /** 当前效率（蒸汽 → 轴功，高压蒸汽）。 */
    public double efficiency(int stages) {
        return (baseEfficiency + stageEfficiency * stages) * parts.bladeEfficiency();
    }

    public double power() {
        return power;
    }

    /** 铁转子占全部转子的比例（0–1）：铁转子强度低，只能低转速、小通流量，每个铁转子按半个钢转子算。 */
    private double ironRotorShare;

    public double ironRotorShare() {
        return ironRotorShare;
    }

    /** 通流量折扣：全钢 1，全铁 0.5。 */
    public double rotorFactor() {
        return (1 - IRON_ROTOR_PENALTY * ironRotorShare) * parts.bladeFlow();
    }

    static final double IRON_ROTOR_PENALTY = 0.5;

    @Override
    public void onFormed(StructureContext ctx) {
        int iron = ctx.memberCount(io.github.muxue1230.mi.machines.MiBlocks.IRON_TURBINE_ROTOR.get());
        int steel = ctx.memberCount(io.github.muxue1230.mi.machines.MiBlocks.TURBINE_ROTOR.get());
        ironRotorShare = iron + steel == 0 ? 0 : iron / (double) (iron + steel);
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        maint.updateSpares(ctx, this);
        if (maint.tick(ctx, dt, this::completeMaintenance)) return;
        ServerLevel level = ctx.level();
        List<FluidPortBlockEntity> in = new ArrayList<>();
        List<FluidPortBlockEntity> out = new ArrayList<>();
        List<EnergyPortBlockEntity> electric = new ArrayList<>();
        List<EnergyPortBlockEntity> shaft = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            var be = level.getBlockEntity(p.pos());
            if (be instanceof FluidPortBlockEntity fp) {
                if (p.role() == PortRole.INPUT) in.add(fp);
                else if (p.role() == PortRole.OUTPUT || p.role() == PortRole.BYPRODUCT) out.add(fp);
            } else if (be instanceof EnergyPortBlockEntity ep && ep.isProducer()) {
                (ep.medium().equals(EnergyMedium.MECHANICAL) ? shaft : electric).add(ep);
            }
        }
        int step = Math.min(dt, 20);
        int stages = Math.max(1, ctx.segmentCount());
        double eff = efficiency(stages);
        double conversion = generatorEfficiency * parts.coilEfficiency();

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
        double shaftPerMb = steam == MiFluids.HIGH_PRESSURE_STEAM.get() ? HP_JOULES_PER_MB * eff : LP_JOULES_PER_MB * lowPressureFactor * eff;

        // 输出口还能收多少（电口按发电机效率折算回轴功）
        double room = 0;
        for (EnergyPortBlockEntity p : electric) room += (p.buffer().capacity() - p.buffer().stored()) / conversion;
        for (EnergyPortBlockEntity p : shaft) room += p.buffer().capacity() - p.buffer().stored();

        double seconds = step / 20.0;
        double inertia = inertiaPerStage * stages;
        double maxFlowRate = flowPerStage * stages * rotorFactor(); // mB/s
        double maxShaftPower = maxFlowRate * HP_JOULES_PER_MB * eff;
        double kinetic = 0.5 * inertia * omega(rpm) * omega(rpm);
        double ratedKinetic = 0.5 * inertia * omega(ratedRpm) * omega(ratedRpm);

        ratedPowerW = Math.max(1, Math.round(maxShaftPower * conversion));
        sync.tick(level, electric, rpm, step);
        boolean generatorBlocked = !sync.canGenerate() && !electric.isEmpty();
        if (!sync.canGenerate()) electric.clear();
        if (electric.isEmpty() && shaft.isEmpty()) {
            coast(ctx, seconds, inertia, maxShaftPower, generatorBlocked ? GENERATOR_FAULT : ReasonCode.OUTPUT_FULL);
            // 保护闭锁（逆功率、非同期合闸）到时自动解除，只是阻塞；发电机线圈坏了才是要检修的故障
            if (generatorBlocked && sync.generator().isWornOut()) ctx.fault(GENERATOR_FAULT);
            return;
        }
        if (blades.isWornOut()) {
            coast(ctx, seconds, inertia, maxShaftPower, ReasonCode.WORN_OUT);
            ctx.fault(ReasonCode.WORN_OUT);
            return;
        }
        // 紧急停机：关阀惰转，转速降到 300 rpm 以下后复位（调速阀交还自动）
        if (tripped) {
            valve = 0;
            coast(ctx, seconds, inertia, maxShaftPower, OVERSPEED);
            // 惰转期间是阻塞（逻辑照常走，转速才降得下来）；故障会锁住整台机组，就永远复位不了
            if (rpm < RESET_RPM) {
                tripped = false;
                manual = -1;
            }
            return;
        }

        // 调速阀：自动时按「负载 + 转速误差」定目标开度，限速移动；被控制器接管时直接用写入的开度
        double loadPower = room / seconds;
        double target;
        if (manual >= 0) {
            target = manual / 100.0;
            valve = target;
        } else {
            target = Math.clamp(loadPower / Math.max(1, maxShaftPower) + 5 * (sync.setpointRpm() - rpm) / ratedRpm, 0, 1);
            double maxMove = governorRate * seconds;
            valve += Math.clamp(target - valve, -maxMove, maxMove);
        }

        double want = maxFlowRate * valve * seconds + steamCarry;
        long take = steam == null ? 0 : Math.min(available, (long) Math.floor(want));
        steamCarry = steam == null ? 0 : Math.min(1, Math.max(0, want - take));
        long left = take;
        for (FluidPortBlockEntity p : in) {
            if (left <= 0) break;
            if (p.tank().fluid() == steam) left -= p.tank().drain(steam, left, false).amount();
        }
        long used = take - left;
        double shaftJoules = used * shaftPerMb;
        // 风阻与轴承损耗：满功率的 0.5% × (转速 / 额定)²
        double loss = 0.005 * maxShaftPower * (rpm / ratedRpm) * (rpm / ratedRpm) * seconds;
        // 逆功率：已并网（锁在系统上）而进汽连损耗都补不上，电网会倒拖机组
        long now = level.getGameTime();
        boolean motoring = false;
        boolean starved = steam == null || take < Math.floor(want); // 缺汽，不是调速阀自己关小
        if (starved && sync.gridLocked(now) && !electric.isEmpty() && shaftJoules < loss && rpm > ratedRpm * 0.9) {
            if (sync.hasProtection()) {
                sync.reversePowerTrip();
                sync.stopMotoring(electric);
                valve = 0;
                ctx.blocked(GENERATOR_FAULT); // 闭锁 30 s 后自动解除
                ctx.markDirty();
                return;
            }
            motoring = true;
            kinetic += sync.motor(electric, (loss - shaftJoules) + Math.max(0, ratedKinetic - kinetic), seconds);
            blades.apply(step, 5.0); // 重度超限 ×5
        } else {
            sync.stopMotoring(electric);
        }
        kinetic = Math.max(0, kinetic + shaftJoules - loss);

        // 发电机 90% 额定转速以上并网：从转子动能里取，最多到负载能收的量，转速不低于并网转速
        double delivered = 0;
        double gridKinetic = ratedKinetic * 0.81;
        if (kinetic > gridKinetic) {
            // 发电机出力上限随转速：满负荷时 P = 最大轴功 × 转速 / 额定，所以满进汽时转子稳定在额定转速
            double remaining = Math.min(Math.min(kinetic - gridKinetic, room), maxShaftPower * seconds * rpm / ratedRpm);
            double before = remaining;
            for (EnergyPortBlockEntity p : electric) {
                if (remaining <= 0) break;
                long accepted = p.produce(Math.round(remaining * conversion), ratedRpm);
                remaining -= accepted / conversion;
                parts.generated(sync.generator(), accepted, ratedPowerW);
            }
            for (EnergyPortBlockEntity p : shaft) {
                if (remaining <= 0) break;
                remaining -= p.produce(Math.round(remaining), ratedRpm);
            }
            delivered = before - Math.max(0, remaining);
            kinetic -= delivered;
        }
        rpm = rpmOf(Math.sqrt(2 * kinetic / inertia));

        if (used > 0) {
            // 叶片磨损：运行中每 tick 1，蒸汽带水（进汽低于 150 °C）×5
            boolean wet = steamTemperature(in, steam) < Temperature.ofCelsius(WET_STEAM_C);
            blades.apply(step, wet ? 5.0 : 1.0);
        }
        long water = Math.round(used * condensate);
        for (FluidPortBlockEntity p : out) {
            if (water <= 0) break;
            water -= p.tank().fill(Fluids.WATER, water, Temperature.ofCelsius(40), false);
        }
        for (FluidPortBlockEntity p : out) p.autoPush();

        flow = used / seconds;
        power = delivered / seconds;
        if (rpm > tripRpm) {
            tripped = true;
            valve = 0;
            ctx.blocked(OVERSPEED);
            ctx.setActive(false);
        } else if (motoring) {
            ctx.blocked(REVERSE_POWER);
            ctx.setActive(true);
        } else if (delivered > 0 || (used > 0 && rpm < ratedRpm * 0.9)) {
            ctx.running();
            ctx.setActive(true);
        } else if (steam == null) {
            ctx.blocked(ReasonCode.MISSING_INPUT);
            ctx.setActive(rpm > RESET_RPM);
            if (rpm < 1) ctx.idle();
        } else {
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            ctx.setActive(rpm > RESET_RPM);
        }
        ctx.markDirty();
    }

    private int steamTemperature(List<FluidPortBlockEntity> in, @org.jetbrains.annotations.Nullable Fluid steam) {
        int t = Temperature.ofCelsius(1000);
        for (FluidPortBlockEntity p : in) if (!p.tank().isEmpty() && p.tank().fluid() == steam) t = Math.min(t, p.tank().temperature());
        return t;
    }

    /** 不进汽：转子按风阻惰转减速。 */
    private void coast(StructureContext ctx, double seconds, double inertia, double maxShaftPower, ReasonCode reason) {
        double kinetic = 0.5 * inertia * omega(rpm) * omega(rpm);
        // 惰转时损耗按满功率的 2% 计（含发电机空载），几十秒内停下
        kinetic = Math.max(0, kinetic - 0.02 * maxShaftPower * Math.max(0.2, rpm / ratedRpm) * seconds);
        rpm = rpmOf(Math.sqrt(2 * kinetic / inertia));
        if (rpm < 1) rpm = 0;
        power = 0;
        flow = 0;
        ctx.blocked(reason);
        ctx.setActive(rpm > RESET_RPM);
        ctx.markDirty();
    }

    private void stop(StructureContext ctx, ReasonCode reason) {
        rpm = 0;
        power = 0;
        flow = 0;
        ctx.blocked(reason);
        ctx.setActive(false);
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("rpm", Math.round(rpm));
        sink.put("valve", valveOpening());
        sink.put("governor", manual < 0 ? "auto" : "manual");
        sink.put("sp", Math.round(sync.setpointRpm()));
        sink.put("auto", manual < 0 ? 1 : 0);
        sink.put("overspeed", Math.round(tripRpm));
        if (tripped) sink.put("tripped", true);
        blades.writeDataPoints(sink);
        sink.put("power", Math.round(power));
        sink.put("steam_flow", Math.round(flow));
        if (ironRotorShare > 0) sink.put("iron_rotors", Math.round(ironRotorShare * 100));
        sync.writeDataPoints(sink);
        parts.report(sink);
        maint.writeDataPoints(sink, maintenanceParts());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        sync.save(tag);
        tag.putDouble("rpm", rpm);
        tag.putDouble("steam_carry", steamCarry);
        tag.putDouble("valve", valve);
        tag.putInt("manual", manual);
        tag.putDouble("trip_rpm", tripRpm);
        tag.putBoolean("tripped", tripped);
        tag.putDouble("iron_rotor_share", ironRotorShare);
        CompoundTag w = new CompoundTag();
        blades.save(w);
        tag.put("blades", w);
        parts.save(tag);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        sync.load(tag);
        rpm = tag.getDouble("rpm");
        steamCarry = tag.getDouble("steam_carry");
        valve = tag.getDouble("valve");
        manual = tag.contains("manual") ? tag.getInt("manual") : -1;
        tripRpm = tag.contains("trip_rpm") ? Math.clamp(tag.getDouble("trip_rpm"), ratedRpm * 1.02, TRIP_RPM) : TRIP_RPM;
        tripped = tag.getBoolean("tripped");
        ironRotorShare = tag.getDouble("iron_rotor_share");
        blades.load(tag.getCompound("blades"));
        parts.load(tag);
        maint.load(tag, registries);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("manual", manual);
        tag.putDouble("trip_rpm", tripRpm);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("manual")) setValveOpening(tag.getInt("manual"));
        if (tag.contains("trip_rpm")) tripRpm = Math.clamp(tag.getDouble("trip_rpm"), ratedRpm * 1.02, TRIP_RPM);
    }
}

package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.machine.WearState;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 燃气轮机 {@code mi:gas_turbine}（主规格 T5）：燃料直接在燃烧室里烧，热 → 电，效率 35%。
 * <ul>
 *   <li>每级透平每秒最多烧 {@code heat_per_segment} W 的燃料（默认 800 kW）；燃料热值见 {@link #FUELS}；</li>
 *   <li>按电能输出口能收的量调节燃料，不浪费燃料；</li>
 *   <li>排气（550 °C 高温烟气，每 800 J 热 1 mB）送流体出料口，接余热锅炉做联合循环；没有出口就放空；</li>
 *   <li>透平叶片要用高温合金（寿命 400 小时），磨尽停机，手持高温合金叶片（每级 4 片）右键控制器更换。</li>
 * </ul>
 */
public final class GasTurbineLogic implements StructureLogic, io.github.muxue1230.mi.api.machine.WearView.Provider,
        io.github.muxue1230.mi.machines.power.PhaseSource, io.github.muxue1230.mi.machines.control.ControlWritable,
        io.github.muxue1230.mi.api.machine.MaintenanceTarget {
    private static final int SWAP_SECONDS = 120;
    private final MaintenanceSession maint = new MaintenanceSession();
    private final TurbineParts parts = new TurbineParts();
    public static final ResourceLocation TYPE = MiConstants.id("gas_turbine");
    /** 燃料每 mB 的热值 J（按精确流体 ID）。 */
    public static final Map<ResourceLocation, Long> FUELS = new LinkedHashMap<>();
    /** 燃料每 mB 的热值 J（按 c: 流体标签，兼容沉浸原油、Create 柴油发电机、TFMG、气动工艺等衍生模组）。 */
    public static final Map<net.minecraft.tags.TagKey<Fluid>, Long> FUEL_TAGS = new LinkedHashMap<>();

    static {
        FUELS.put(MiConstants.id("natural_gas"), 8_000L);
        FUELS.put(MiConstants.id("fuel_gas"), 4_000L);
        FUELS.put(MiConstants.id("refinery_gas"), 4_000L);
        FUELS.put(MiConstants.id("hydrogen"), 3_000L);
        FUELS.put(MiConstants.id("diesel"), 40_000L);
        FUELS.put(MiConstants.id("fuel_oil"), 40_000L);

        FUEL_TAGS.put(fluidTag("c:gasoline"), 42_000L);
        FUEL_TAGS.put(fluidTag("c:diesel_sulfur"), 36_000L);
        FUEL_TAGS.put(fluidTag("c:diesel"), 40_000L);
        FUEL_TAGS.put(fluidTag("c:kerosene"), 40_000L);
        FUEL_TAGS.put(fluidTag("c:fuel_oil"), 40_000L);
        FUEL_TAGS.put(fluidTag("c:biodiesel"), 36_000L);
        FUEL_TAGS.put(fluidTag("c:biofuel"), 32_000L);
        FUEL_TAGS.put(fluidTag("c:lpg"), 24_000L);
        FUEL_TAGS.put(fluidTag("c:natural_gas"), 8_000L);
        FUEL_TAGS.put(fluidTag("c:petroleum_gas"), 6_000L);
        FUEL_TAGS.put(fluidTag("c:refinery_gas"), 4_000L);
        FUEL_TAGS.put(fluidTag("c:fuel_gas"), 4_000L);
        FUEL_TAGS.put(fluidTag("c:fuels/hydrogen"), 3_000L);
    }

    private static net.minecraft.tags.TagKey<Fluid> fluidTag(String id) {
        return net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.FLUID, ResourceLocation.parse(id));
    }

    private final long heatPerSegment;
    private final double efficiency;
    private final double joulesPerExhaustMb;
    private final int exhaustCelsius;
    private final int tickInterval;
    private final WearState blades;
    private double fuelCarry;
    private double exhaustCarry;
    private double power;
    private double heatRate;
    /** 燃料执行量：-1 交给默认控制器（按输出口空间负荷跟随），0..100 手动固定燃料供给比例。 */
    private double manualFuel;
    /** 同期并网（主规格 4.6）：燃气轮机没有转子模型，运行时转速 = 转速设定。 */
    private final GeneratorSync sync = new GeneratorSync(3000);
    private long ratedPowerW = 1;
    private boolean running;

    public GasTurbineLogic(CompoundTag p) {
        heatPerSegment = p.contains("heat_per_segment") ? p.getLong("heat_per_segment") : 800_000;
        efficiency = p.contains("efficiency") ? p.getDouble("efficiency") : 0.35;
        joulesPerExhaustMb = p.contains("joules_per_exhaust_mb") ? p.getDouble("joules_per_exhaust_mb") : 800;
        exhaustCelsius = p.contains("exhaust_celsius") ? p.getInt("exhaust_celsius") : 550;
        tickInterval = p.contains("tick_interval") ? p.getInt("tick_interval") : 4;
        double hours = p.contains("blade_life_hours") ? p.getDouble("blade_life_hours") : 400;
        blades = new WearState("blades", Math.max(1, Math.round(hours * 3600 * 20))).withSwap(false, SWAP_SECONDS);
        sync.generator().withSwap(false, SWAP_SECONDS);
        manualFuel = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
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
    public void unsynchronizedClose(net.minecraft.server.level.ServerLevel level, double phaseDiff) {
        sync.unsynchronizedClose(phaseDiff, () -> running = false, blades);
    }

    @Override
    public boolean writeControl(String field, double value) {
        return switch (field) {
            case "FUEL" -> {
                manualFuel = value < 0 ? -1 : Math.clamp(value, 0.0, 100.0);
                yield true;
            }
            case "SP" -> sync.write("SETPOINT_RPM", value);
            default -> sync.write(field, value);
        };
    }

    @Override
    public int tickInterval() {
        return tickInterval;
    }

    public double power() {
        return power;
    }

    public WearState blades() {
        return blades;
    }

    @Override
    public List<? extends io.github.muxue1230.mi.api.machine.WearView> wearParts() {
        return List.of(blades, sync.generator());
    }

    /** 查询某流体在燃气轮机里的热值（J/mB），优先精确表、其次 c: 流体标签。 */
    public static long heatValueFor(Fluid f) {
        return heatValue(f);
    }

    private static long heatValue(Fluid f) {
        if (f == null || f == net.minecraft.world.level.material.Fluids.EMPTY) return 0;
        Long v = FUELS.get(BuiltInRegistries.FLUID.getKey(f));
        if (v != null) return v;
        var holder = f.builtInRegistryHolder();
        for (var e : FUEL_TAGS.entrySet()) {
            if (holder.is(e.getKey())) return e.getValue();
        }
        return 0;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        maint.updateSpares(ctx, this);
        if (maint.tick(ctx, dt, this::completeMaintenance)) return;
        List<FluidPortBlockEntity> in = new ArrayList<>(), out = new ArrayList<>();
        List<EnergyPortBlockEntity> electric = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            var be = ctx.level().getBlockEntity(p.pos());
            if (be instanceof FluidPortBlockEntity fp) {
                if (p.role() == PortRole.INPUT) in.add(fp);
                else out.add(fp);
            } else if (be instanceof EnergyPortBlockEntity ep && ep.isProducer() && ep.tier() != null) {
                electric.add(ep);
            }
        }
        int step = Math.min(dt, 20);
        double seconds = step / 20.0;
        power = 0;
        heatRate = 0;
        double conversion = efficiency * parts.bladeEfficiency() * parts.coilEfficiency();
        double thermalRating = heatPerSegment * Math.max(1, ctx.segmentCount()) * parts.bladeFlow();
        ratedPowerW = Math.max(1, Math.round(thermalRating * conversion));
        sync.tick(ctx.level(), electric, running ? sync.setpointRpm() : 0, step);
        running = false;
        if (!sync.canGenerate()) {
            // 保护闭锁到时自动解除（阻塞）；发电机线圈坏了才是要检修的故障
            if (sync.generator().isWornOut()) ctx.fault(SteamTurbineLogic.GENERATOR_FAULT);
            else ctx.blocked(SteamTurbineLogic.GENERATOR_FAULT);
            ctx.setActive(false);
            return;
        }
        if (blades.isWornOut()) {
            ctx.fault(ReasonCode.WORN_OUT);
            ctx.setActive(false);
            return;
        }
        if (electric.isEmpty()) {
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            ctx.setActive(false);
            return;
        }
        if (manualFuel == 0) {
            sync.stopMotoring(electric);
            ctx.idle();
            ctx.setActive(false);
            ctx.markDirty();
            return;
        }
        // 燃料：第一种有存量的可燃流体
        Fluid fuel = null;
        long available = 0;
        for (FluidPortBlockEntity p : in) {
            if (p.tank().isEmpty() || heatValue(p.tank().fluid()) <= 0) continue;
            if (fuel == null) fuel = p.tank().fluid();
            if (p.tank().fluid() == fuel) available += p.tank().amount();
        }
        if (fuel == null) {
            // 逆功率：已并网却断了燃料，电网倒拖机组（空载损耗约额定 2%）。有发电机保护就跳闸
            long now = ctx.level().getGameTime();
            if (sync.gridLocked(now)) {
                if (sync.hasProtection()) {
                    sync.reversePowerTrip();
                    sync.stopMotoring(electric);
                    ctx.blocked(SteamTurbineLogic.GENERATOR_FAULT); // 闭锁 30 s 后自动解除
                    ctx.setActive(false);
                    return;
                }
                sync.motor(electric, ratedPowerW * 0.02 * seconds, seconds);
                running = true; // 仍按同步转速转着
                blades.apply(step, 5.0);
                ctx.blocked(SteamTurbineLogic.REVERSE_POWER);
                ctx.setActive(true);
                return;
            }
            sync.stopMotoring(electric);
            ctx.blocked(ReasonCode.MISSING_INPUT);
            ctx.setActive(false);
            return;
        }
        sync.stopMotoring(electric);
        double room = 0;
        for (EnergyPortBlockEntity p : electric) room += p.buffer().capacity() - p.buffer().stored();
        double maxHeat = thermalRating * seconds;
        double wantHeat = manualFuel < 0 ? Math.min(maxHeat, room / conversion) : maxHeat * (manualFuel / 100.0);
        long value = heatValue(fuel);
        double wantMb = wantHeat / value + fuelCarry;
        long take = Math.min(available, (long) Math.floor(wantMb));
        fuelCarry = take < available ? Math.max(0, Math.min(1, wantMb - take)) : 0;
        long left = take;
        for (FluidPortBlockEntity p : in) {
            if (left <= 0) break;
            if (!p.tank().isEmpty() && p.tank().fluid() == fuel) left -= p.tank().drain(fuel, left, false).amount();
        }
        long burnt = take - left;
        double heat = burnt * (double) value;
        if (heat <= 0) {
            ctx.blocked(room < 1 ? ReasonCode.OUTPUT_FULL : ReasonCode.MISSING_INPUT);
            ctx.setActive(false);
            return;
        }
        long electricJ = Math.round(heat * conversion);
        long sent = 0;
        for (EnergyPortBlockEntity p : electric) {
            if (sent >= electricJ) break;
            sent += p.produce(electricJ - sent, 3000);
        }
        // 排气：送出料口，满了放空
        double exhaust = heat / joulesPerExhaustMb + exhaustCarry;
        long ex = (long) Math.floor(exhaust);
        exhaustCarry = exhaust - ex;
        for (FluidPortBlockEntity p : out) {
            if (ex <= 0) break;
            ex -= p.tank().fill(MiFluids.HOT_EXHAUST.get(), ex, Temperature.ofCelsius(exhaustCelsius), false);
        }
        for (FluidPortBlockEntity p : out) p.autoPush();
        blades.apply(step, 1.0);
        parts.generated(sync.generator(), sent, ratedPowerW);
        power = sent / seconds;
        heatRate = heat / seconds;
        running = true;
        ctx.running();
        ctx.setActive(true);
        ctx.markDirty();
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        running = false;
        power = 0;
        heatRate = 0;
        maint.updateSpares(ctx, this);
        maint.tick(ctx, dt, this::completeMaintenance);
    }

    private void completeMaintenance(MaintenanceSession.Completed done) {
        parts.complete(done, blades, sync.generator());
    }

    @Override
    public List<String> maintenanceParts() {
        return List.of("blades", "generator");
    }

    @Override
    public boolean acceptsSpare(String part, ItemStack stack) {
        if ("blades".equalsIgnoreCase(part)) return stack.is(MiItems.SUPERALLOY_TURBINE_BLADE.get());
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
        if (running || ctx.status() == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING) return "running";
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
                : BuiltInRegistries.ITEM.getOptional(preferredItem)
                .filter(i -> i != net.minecraft.world.item.Items.AIR).orElse(null);
        ItemStack taken = port.consumeSpares(s -> acceptsSpare(p, s), need, pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        ItemStack scrap = "blades".equals(p) ? new ItemStack(MiItems.WORN_TURBINE_BLADE.get(), need) : ItemStack.EMPTY;
        maint.start(ctx, p, SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(taken),
                taken, scrap);
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    /** 手持高温合金透平叶片（每级 4 片）或 8 个铜线圈右键控制器：遵守停机与 120 s 检修规则（D01）。 */
    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        if (stack.is(io.github.muxue1230.mi.machines.MiBlocks.COPPER_COIL.get().asItem()) && sync.generator().damage() > 0) {
            String deny = canStartMaintenance(ctx, "generator");
            if (deny != null) {
                player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
                return true;
            }
            var sample = stack.copyWithCount(1);
            if (!player.getAbilities().instabuild) {
                if (stack.getCount() < GeneratorSync.COILS_TO_REPAIR) {
                    player.displayClientMessage(Component.translatable("mi.generator.coils_needed", GeneratorSync.COILS_TO_REPAIR), true);
                    return false;
                }
                stack.shrink(GeneratorSync.COILS_TO_REPAIR);
            }
            maint.start(ctx, "generator", SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(sample),
                    sample, ItemStack.EMPTY);
            return true;
        }
        if (!stack.is(MiItems.SUPERALLOY_TURBINE_BLADE.get()) || blades.damage() == 0) return false;
        String deny = canStartMaintenance(ctx, "blades");
        if (deny != null) {
            player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
            return true;
        }
        int need = 4 * Math.max(1, ctx.segmentCount());
        var sample = stack.copyWithCount(1);
        if (!player.getAbilities().instabuild) {
            if (stack.getCount() < need) {
                player.displayClientMessage(Component.translatable("mi.turbine.blades_needed", need), true);
                return false;
            }
            stack.shrink(need);
        }
        maint.start(ctx, "blades", SWAP_SECONDS, false, io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(sample),
                sample, new ItemStack(MiItems.WORN_TURBINE_BLADE.get(), need));
        return true;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("power", Math.round(power));
        sink.put("heat_input", Math.round(heatRate));
        sink.put("fuel", manualFuel < 0 ? -1 : Math.round(manualFuel));
        sink.put("sp", Math.round(sync.setpointRpm()));
        sink.put("auto", manualFuel < 0 ? 1 : 0);
        blades.writeDataPoints(sink);
        sync.writeDataPoints(sink);
        parts.report(sink);
        maint.writeDataPoints(sink, maintenanceParts());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        sync.save(tag);
        tag.putBoolean("running", running);
        tag.putDouble("fuel_carry", fuelCarry);
        tag.putDouble("exhaust_carry", exhaustCarry);
        tag.putDouble("manual_fuel", manualFuel);
        CompoundTag w = new CompoundTag();
        blades.save(w);
        tag.put("blades", w);
        parts.save(tag);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        sync.load(tag);
        running = tag.getBoolean("running");
        fuelCarry = tag.getDouble("fuel_carry");
        exhaustCarry = tag.getDouble("exhaust_carry");
        manualFuel = tag.contains("manual_fuel") ? tag.getDouble("manual_fuel") : -1;
        blades.load(tag.getCompound("blades"));
        parts.load(tag);
        maint.load(tag, registries);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("manual_fuel", manualFuel);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("manual_fuel")) writeControl("FUEL", tag.getDouble("manual_fuel"));
    }
}

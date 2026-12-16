package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.MergeRule;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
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
 * 变电站 {@code mi:substation}（设施规格 5.3）：MV ↔ LV；高压变电站用同一逻辑做 HV ↔ MV（参数 high_tier / low_tier）。
 * <ul>
 *   <li>方向自动：MV 进线口有电就降压送到 LV 出线口，LV 进线口有电就升压送到 MV 出线口，两个方向共用 500 kW 容量；</li>
 *   <li>效率 98%，有电时空载损耗 1 kW；</li>
 *   <li>2 个模块槽：断路器（过载跳闸，扳手右键控制器合闸）、电能计量表（公开功率与累计电量，基础控制器可读功率）；</li>
 *   <li>负载需求超过容量 120% 持续 10 s：有断路器则跳闸，没有则线圈烧毁，手持 4 个铜线圈右键控制器更换。</li>
 * </ul>
 */
public final class SubstationLogic implements StructureLogic, io.github.muxue1230.mi.machines.control.ControlReadable,
        io.github.muxue1230.mi.machines.control.ControlWritable, io.github.muxue1230.mi.machines.power.PhaseSource,
        io.github.muxue1230.mi.machines.power.GridSync.TransformerDamageable,
        io.github.muxue1230.mi.api.machine.WearView.Provider, io.github.muxue1230.mi.api.machine.MaintenanceTarget {
    private static final int COIL_COUNT = 4;
    private static final int COIL_SWAP_SECONDS = 120;
    private final MaintenanceSession maint = new MaintenanceSession();
    public static final ResourceLocation TYPE = MiConstants.id("substation");
    public static final StructureCapability BREAKER = StructureCapability.register(MiConstants.id("protection/breaker"), MergeRule.SUM);
    public static final StructureCapability METER = StructureCapability.register(MiConstants.id("metering"), MergeRule.SUM);
    public static final ReasonCode TRIPPED = ReasonCode.of("breaker_tripped");
    public static final ReasonCode COIL_BURNT = ReasonCode.of("coil_burnt");
    private static final int OVERLOAD_TICKS = 200;

    private final long capacity;
    private final double efficiency;
    private final long idleLoss;
    private final int tickInterval;
    /** 高压侧与低压侧电压等级；参数 high_tier / low_tier，默认 MV / LV（高压变电站是 HV / MV）。 */
    private final VoltageTier high;
    private final VoltageTier low;
    private double power;
    private double demand;
    private int overloadTicks;
    private boolean tripped;
    private boolean burnt;
    private boolean metered;
    /** 进线口位置（相位从进线一侧的电网转过来）。 */
    private final List<net.minecraft.core.BlockPos> feeders = new ArrayList<>();
    private net.minecraft.server.level.@org.jetbrains.annotations.Nullable ServerLevel level;
    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);
    /** 计量表累计的送出电量 J。 */
    private long energyTotal;

    public SubstationLogic(CompoundTag p) {
        this.capacity = p.contains("capacity") ? p.getLong("capacity") : 500_000;
        this.efficiency = p.contains("efficiency") ? p.getDouble("efficiency") : 0.98;
        this.idleLoss = p.contains("idle_loss") ? p.getLong("idle_loss") : 1_000;
        this.tickInterval = p.contains("tick_interval") ? p.getInt("tick_interval") : 2;
        this.high = tier(p, "high_tier", VoltageTier.MV);
        this.low = tier(p, "low_tier", VoltageTier.LV);
    }

    private static VoltageTier tier(CompoundTag p, String key, VoltageTier fallback) {
        if (!p.contains(key)) return fallback;
        for (VoltageTier t : VoltageTier.values()) if (t.getSerializedName().equals(p.getString(key))) return t;
        return fallback;
    }

    // ---- 同期：变压器把进线侧的频率、相位原样转到出线侧 ----

    @Override
    public io.github.muxue1230.mi.machines.power.@org.jetbrains.annotations.Nullable PhaseSource root() {
        if (level == null || DEPTH.get() > 8) return null;
        DEPTH.set(DEPTH.get() + 1);
        try {
            var nets = io.github.muxue1230.mi.machines.power.LineNetworks.get(level);
            for (var pos : feeders) {
                for (var d : net.minecraft.core.Direction.values()) {
                    var net = nets.netAt(pos.relative(d));
                    if (net == null || net.reference() == null || net.reference() == this) continue;
                    var r = net.reference().root();
                    if (r != null) return r;
                }
            }
            return null;
        } finally {
            DEPTH.set(DEPTH.get() - 1);
        }
    }

    @Override
    public double frequency(long now) {
        var r = root();
        return r == null ? 0 : r.frequency(now);
    }

    @Override
    public double phase(long now) {
        var r = root();
        return r == null ? 0 : r.phase(now);
    }

    @Override
    public double voltage(long now) {
        var r = root();
        return r == null ? 0 : r.voltage(now);
    }

    @Override
    public long ratedPower() {
        return capacity;
    }

    @Override
    public void lockTo(io.github.muxue1230.mi.machines.power.PhaseSource reference, long now) {}

    /** 非同期合闸 90–180°：线圈烧毁。 */
    @Override
    public void burnCoils(net.minecraft.server.level.ServerLevel level) {
        burnt = true;
    }

    public VoltageTier highTier() {
        return high;
    }

    public VoltageTier lowTier() {
        return low;
    }

    @Override
    public int tickInterval() {
        return tickInterval;
    }

    public boolean tripped() {
        return tripped;
    }

    public boolean burnt() {
        return burnt;
    }

    public double power() {
        return power;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        metered = ctx.capabilities().getOrZero(METER) > 0;
        if (burnt) {
            maint.updateSpares(ctx, this);
            maint.tick(ctx, dt, done -> { burnt = false; });
            if (!burnt) return;
            power = 0;
            demand = 0;
            ctx.fault(COIL_BURNT);
            ctx.setActive(false);
            return;
        }
        maint.updateSpares(ctx, this);
        if (maint.tick(ctx, dt, done -> { burnt = false; })) return;
        // 跳闸是阻塞不是故障：等扳手或 PLC（RECLOSE）合闸，现实里的远方合闸 / 重合闸
        if (tripped) {
            power = 0;
            demand = 0;
            ctx.blocked(TRIPPED);
            ctx.setActive(false);
            return;
        }
        List<EnergyPortBlockEntity> mvIn = new ArrayList<>(), mvOut = new ArrayList<>();
        List<EnergyPortBlockEntity> lvIn = new ArrayList<>(), lvOut = new ArrayList<>();
        level = ctx.level();
        feeders.clear();
        for (PortInfo p : ctx.ports()) {
            if (!(ctx.level().getBlockEntity(p.pos()) instanceof EnergyPortBlockEntity ep)) continue;
            if (!ep.isProducer()) feeders.add(p.pos());
            if (ep.tier() == high) (ep.isProducer() ? mvOut : mvIn).add(ep);
            else if (ep.tier() == low) (ep.isProducer() ? lvOut : lvIn).add(ep);
        }
        int step = Math.min(dt, 20);
        long budget = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(capacity, step, 20);
        long down = stored(mvIn), up = stored(lvIn);
        if (down + up <= 0) {
            power = 0;
            demand = 0;
            overloadTicks = 0;
            ctx.blocked(ReasonCode.NO_ENERGY);
            ctx.setActive(false);
            return;
        }
        // 负载需求：两个方向「进线能给」与「出线能收」中的较小者，不受容量限制
        double wantDown = Math.min(down, room(lvOut) / efficiency);
        double wantUp = Math.min(up, room(mvOut) / efficiency);
        demand = (wantDown + wantUp) * 20.0 / step;
        overloadTicks = demand > capacity * 1.2 ? overloadTicks + step : 0;
        if (overloadTicks >= OVERLOAD_TICKS) {
            overloadTicks = 0;
            if (ctx.capabilities().getOrZero(BREAKER) > 0) {
                tripped = true;
                ctx.blocked(TRIPPED);
            } else {
                burnt = true;
                ctx.fault(COIL_BURNT);
                ctx.level().playSound(null, ctx.controllerPos(), net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                        net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.6f);
            }
            power = 0;
            ctx.setActive(false);
            ctx.markDirty();
            return;
        }
        // 容量按需求比例分给两个方向；空载损耗从有电的一侧扣
        long idle = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(idleLoss, step, 20);
        double total = Math.max(1, wantDown + wantUp);
        long outDown = transfer(mvIn, lvOut, Math.round(Math.min(wantDown, budget * wantDown / total)), down >= up ? idle : 0);
        long outUp = transfer(lvIn, mvOut, Math.round(Math.min(wantUp, budget * wantUp / total)), down >= up ? 0 : idle);
        long out = outDown + outUp;
        if (metered) energyTotal += out;
        power = out * 20.0 / step;
        if (power > 0) {
            ctx.running();
            ctx.setActive(true);
        } else {
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            ctx.setActive(false);
        }
        ctx.markDirty();
    }

    /** 从 from 取 joules（另扣 idle 空载损耗），按效率送进 to；返回送出的 J。 */
    private long transfer(List<EnergyPortBlockEntity> from, List<EnergyPortBlockEntity> to, long joules, long idle) {
        if (joules <= 0 && idle <= 0) return 0;
        long drawn = draw(from, joules + idle);
        long useful = Math.max(0, drawn - idle);
        long left = Math.round(useful * efficiency);
        long out = left;
        for (EnergyPortBlockEntity p : to) {
            if (left <= 0) break;
            left -= p.produce(left, 0);
        }
        return out - left;
    }

    private static long stored(List<EnergyPortBlockEntity> ports) {
        long n = 0;
        for (EnergyPortBlockEntity p : ports) n += p.buffer().stored();
        return n;
    }

    private static long room(List<EnergyPortBlockEntity> ports) {
        long n = 0;
        for (EnergyPortBlockEntity p : ports) n += p.buffer().capacity() - p.buffer().stored();
        return n;
    }

    private static long draw(List<EnergyPortBlockEntity> ports, long joules) {
        long left = joules;
        for (EnergyPortBlockEntity p : ports) {
            if (left <= 0) break;
            left -= p.draw(left);
        }
        return joules - left;
    }

    /** PLC 写 RECLOSE（非零）：跳闸后远方合闸。过载没消除的话 10 s 后会再跳。 */
    @Override
    public boolean writeControl(String field, double value) {
        if (!field.equals("RECLOSE") || value <= 0) return false;
        tripped = false;
        overloadTicks = 0;
        return true;
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        maint.updateSpares(ctx, this);
        maint.tick(ctx, dt, done -> { burnt = false; });
    }

    @Override
    public List<? extends io.github.muxue1230.mi.api.machine.WearView> wearParts() {
        return List.of(new io.github.muxue1230.mi.api.machine.WearView() {
            @Override public String name() { return "coils"; }
            @Override public long capacity() { return 1; }
            @Override public long damage() { return burnt ? 1 : 0; }
            @Override public int swapSeconds() { return COIL_SWAP_SECONDS; }
        });
    }

    @Override
    public List<String> maintenanceParts() {
        return List.of("coils");
    }

    @Override
    public boolean acceptsSpare(String part, ItemStack stack) {
        return "coils".equalsIgnoreCase(part) && stack.is(io.github.muxue1230.mi.machines.MiBlocks.COPPER_COIL.get().asItem());
    }

    @Override
    public int spareCount(StructureContext ctx, String part) {
        return "coils".equalsIgnoreCase(part) ? COIL_COUNT : 0;
    }

    @Override
    public @org.jetbrains.annotations.Nullable String canStartMaintenance(StructureContext ctx, String part) {
        if (!"coils".equalsIgnoreCase(part)) return "unknown_part";
        if (maint.isSwapping()) return "swapping";
        if (!burnt && !tripped && ctx.status() == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING) return "running";
        return null;
    }

    @Override
    public int requestMaintenance(StructureContext ctx, String part, @org.jetbrains.annotations.Nullable ResourceLocation preferredItem) {
        if (canStartMaintenance(ctx, part) != null) {
            maint.markStatus(STATUS_REJECTED);
            return STATUS_REJECTED;
        }
        var port = MaintenanceSession.findPort(ctx);
        if (port == null) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        net.minecraft.world.item.Item pref = preferredItem == null ? null
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(preferredItem)
                .filter(i -> i != net.minecraft.world.item.Items.AIR).orElse(null);
        ItemStack taken = port.consumeSpares(s -> acceptsSpare("coils", s), COIL_COUNT, pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        maint.start(ctx, "coils", COIL_SWAP_SECONDS, false, 1.0, ItemStack.EMPTY, ItemStack.EMPTY);
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    /** 扳手右键合闸（断路器跳闸后）；手持 4 个铜线圈右键更换烧毁的线圈（遵守 120 s 停机检修规则）。 */
    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        if (tripped && stack.is(io.github.muxue1230.mi.multiblock.MiMultiblock.WRENCH.get())) {
            tripped = false;
            ctx.clearFault();
            player.displayClientMessage(Component.translatable("mi.substation.reclosed"), true);
            ctx.markDirty();
            return true;
        }
        if (burnt && stack.is(io.github.muxue1230.mi.machines.MiBlocks.COPPER_COIL.get().asItem())) {
            String deny = canStartMaintenance(ctx, "coils");
            if (deny != null) {
                player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
                return true;
            }
            if (!player.getAbilities().instabuild) {
                if (stack.getCount() < COIL_COUNT) {
                    player.displayClientMessage(Component.translatable("mi.substation.coils_needed", COIL_COUNT), true);
                    return false;
                }
                stack.shrink(COIL_COUNT);
            }
            maint.start(ctx, "coils", COIL_SWAP_SECONDS, false, 1.0, ItemStack.EMPTY, ItemStack.EMPTY);
            return true;
        }
        return false;
    }

    /** 基础控制器读数：装了电能计量表时为当前功率 W，否则为运行状态。 */
    @Override
    public double controlValue() {
        return metered ? power : Double.NaN;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("power", Math.round(power));
        if (metered) {
            sink.put("demand", Math.round(demand));
            sink.put("energy_total", energyTotal);
        }
        if (overloadTicks > 0) sink.put("overload_seconds", overloadTicks / 20);
        sink.put("breaker_open", tripped ? 1 : 0);
        sink.put("coils.remaining", burnt ? 0.0 : 1.0);
        sink.put("coils.worn_out", burnt);
        maint.writeDataPoints(sink, maintenanceParts());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("tripped", tripped);
        tag.putBoolean("burnt", burnt);
        tag.putInt("overload_ticks", overloadTicks);
        tag.putLong("energy_total", energyTotal);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        tripped = tag.getBoolean("tripped");
        burnt = tag.getBoolean("burnt");
        overloadTicks = tag.getInt("overload_ticks");
        energyTotal = tag.getLong("energy_total");
        maint.load(tag, registries);
    }
}

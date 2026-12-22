package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.DropSink;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.multiblock.SuspendReason;
import io.github.muxue1230.mi.api.process.ProcessEnvironment;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.machine.WearState;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessEvaluator;
import io.github.muxue1230.mi.process.ProcessProgress;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jetbrains.annotations.Nullable;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Comparator;
import java.util.List;

/**
 * 通用加工设施逻辑 {@code mi:process_machine}（主规格 6.3）：大多数「按配方加工」的设施只写结构 JSON 和配方，
 * 不写代码。
 * <ul>
 *   <li>从输入端口取料，按 {@code mi:process} 配方加工，产物放进输出端口，输出口自动推给相邻容器；</li>
 *   <li>可选热模型（见 {@link ThermalModel}）：燃料预热、放热反应维持炉温、超温磨损内衬；</li>
 *   <li>模块化结构可按段数并行（例如焦炉每个炉室一批）。</li>
 * </ul>
 * 结构 JSON 的 parameters：
 * <pre>{@code
 * "parameters": {
 *   "process": "mi:blast_furnace",
 *   "parallel": 1,                  // 每次最多同时做几批
 *   "parallel_per_segment": false,  // true 时并行批数 = 段数
 *   "batch_capabilities": ["mi:separation/flotation"], // 配方要求其中某项能力时，并行批数不超过该能力的数量
 *                                   //（例如每段一个分选模块槽：浮选配方只用装了浮选模块的段）
 *   "tick_interval": 10,
 *   "rated_rpm": 60,                // 机械轴口：额定转速，转速越高越快
 *   "max_rpm": 240,                 // 超过这个转速不再加快
 *   "thermal": { ... }
 * }
 * }</pre>
 * 配方的 {@code energy} 从能源口取用：电或机械能不足时按比例减速（欠压），完全没有时停在「缺能源」。
 * 投料在一批开始时扣除；产物在完成时放入输出口，放不下则停在「出料满」等待（不丢产物、不再进料）。
 */
public final class ProcessMachineLogic implements StructureLogic, io.github.muxue1230.mi.api.machine.WearView.Provider, io.github.muxue1230.mi.machines.gui.GuiProgress,
        io.github.muxue1230.mi.machines.control.RecipeSelectable, io.github.muxue1230.mi.machines.control.ControlWritable,
        io.github.muxue1230.mi.api.machine.MaintenanceTarget {
    /** 结构的段数（模块化结构），供配方条件使用。 */
    public static final io.github.muxue1230.mi.api.capability.StructureCapability SEGMENTS =
            io.github.muxue1230.mi.api.capability.StructureCapability.register(MiConstants.id("segments"),
                    io.github.muxue1230.mi.api.capability.MergeRule.MAX);
    /** 洁净度：洁净过滤单元每台 +1（求和，配方 conditions.cleanliness 要求的等级，上限 10）。 */
    public static final io.github.muxue1230.mi.api.capability.StructureCapability CLEANLINESS =
            io.github.muxue1230.mi.api.capability.StructureCapability.register(MiConstants.id("cleanliness"),
                    io.github.muxue1230.mi.api.capability.MergeRule.SUM);
    public static final ResourceLocation TYPE = MiConstants.id("process_machine");
    public static final ReasonCode PREHEATING = ReasonCode.of("preheating");
    /** 进料压力超过安全阀整定值：安全阀起跳，超压的流体被泄放掉，设施不投料。 */
    public static final ReasonCode PRESSURE_RELIEF = ReasonCode.of("pressure_relief");
    /** 堆存满了（尾矿库）：等沉淀固结腾出库容。 */
    public static final ReasonCode STORAGE_FULL = ReasonCode.of("storage_full");
    /** 安全阀泄放速率 mB/s。 */
    static final long RELIEF_RATE = 200;
    private static final long AMBIENT_PRESSURE = Units.bar(1.01325);

    private final ResourceLocation process;
    private final @Nullable PressQuality pressQuality;
    private final ProductionQuality quality = new ProductionQuality();
    private @Nullable ProductionLot lot;
    private final int parallel;
    private final boolean parallelPerSegment;
    private final java.util.Set<ResourceLocation> batchCapabilities = new java.util.HashSet<>();
    private final int tickInterval;
    private final @Nullable ThermalModel thermal;
    private final List<WearPart> wear = new ArrayList<>();
    private final MaintenanceSession maint = new MaintenanceSession();
    private final double ratedRpm;
    private final double maxRpm;

    private final ProcessProgress progress = new ProcessProgress();
    private int batches;
    private boolean finished;
    private double kelvin = ThermalModel.AMBIENT_K;
    private double heatBuffer;
    /** 恒温器设定温度 K（默认取结构 JSON thermal.target，可由 .sp 修改）。 */
    private double setpointK;
    /** 加热执行量：-1 交给默认恒温器，0..100 手动按比例给热功率上限（可由 .heat 修改）。 */
    private double manualHeat;
    /** 本批投料时进料流体的压力 Pa。 */
    private long batchPressure;
    private double lastRpm;
    /** 当前超温倍数（1 = 未超温），用于超限加速磨损。 */
    private double overheat = 1.0;
    /** 安全阀设计上限压力 Pa；0 = 没有安全阀（不限压）。 */
    private final long reliefPressure;
    /** 当前安全阀整定压力 Pa（可由 .relief 写 bar，不超过设计上限）。 */
    private long reliefSetting;
    private long vented;
    private final io.github.muxue1230.mi.machines.env.ReliefVent relief = new io.github.muxue1230.mi.machines.env.ReliefVent();
    private int lastDuration;
    /** 堆存库容（件）；0 = 不堆存。投进去的物品按件计入，只出不进。 */
    private final long storageCapacity;
    /** 沉淀固结每分钟腾出的库容（件）。 */
    private final double storageReleasePerMinute;
    private double stored;
    /** 按配比投料（合金熔炉）；null = 只做固定配方。 */
    private final @Nullable AlloyFurnace alloyFurnace;
    /** 正在炼的这一炉合金（按配比投料时由炉料现算出来的配方）。 */
    private @Nullable ProcessRecipe chargeRecipe;

    @Override
    public double guiProgress() {
        if (progress.recipeId() == null || lastDuration <= 0) return -1;
        return finished ? 1 : Math.min(1, progress.progress() / lastDuration);
    }

    public ProcessMachineLogic(CompoundTag p) {
        ResourceLocation proc = ResourceLocation.tryParse(p.getString("process"));
        this.process = proc != null ? proc : MiConstants.id("none");
        this.pressQuality = PressQuality.forProcess(process);
        this.parallel = Math.max(1, p.contains("parallel") ? p.getInt("parallel") : 1);
        this.parallelPerSegment = p.getBoolean("parallel_per_segment");
        for (net.minecraft.nbt.Tag t : p.getList("batch_capabilities", net.minecraft.nbt.Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(t.getAsString());
            if (id != null) batchCapabilities.add(id);
        }
        this.tickInterval = p.contains("tick_interval") ? p.getInt("tick_interval") : 4;
        this.reliefPressure = p.contains("relief_pressure_bar") ? Units.bar(p.getDouble("relief_pressure_bar")) : 0;
        this.reliefSetting = this.reliefPressure;
        this.thermal = p.contains("thermal") ? ThermalModel.parse(p.getCompound("thermal")) : null;
        this.setpointK = this.thermal != null ? this.thermal.target() : ThermalModel.AMBIENT_K;
        this.manualHeat = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
        this.ratedRpm = p.contains("rated_rpm") ? p.getDouble("rated_rpm") : 60;
        this.maxRpm = p.contains("max_rpm") ? p.getDouble("max_rpm") : 240;
        this.storageCapacity = Math.max(0, p.getLong("storage_capacity"));
        this.storageReleasePerMinute = Math.max(0, p.getDouble("storage_release_per_minute"));
        this.alloyFurnace = AlloyFurnace.parse(p);
        for (net.minecraft.nbt.Tag t : p.getList("wear", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            wear.add(WearPart.parse((CompoundTag) t));
        }
    }

    @Override
    public int tickInterval() {
        return tickInterval;
    }

    public int temperature() {
        return Temperature.ofKelvin(kelvin);
    }

    /** 测试与调试用：直接设定炉温。 */
    public void setTemperature(int deciKelvin) {
        kelvin = Temperature.toKelvin(deciKelvin);
    }

    public ProcessProgress progress() {
        return progress;
    }

    private int maxBatches(StructureContext ctx) {
        return parallelPerSegment ? Math.max(1, ctx.segmentCount()) : parallel;
    }

    /** 这条配方最多并行几批：配方要求 batch_capabilities 里的能力时，不超过结构里该能力的数量。 */
    private int maxBatches(StructureContext ctx, ProcessRecipe r, int k) {
        if (batchCapabilities.isEmpty()) return k;
        for (var e : r.conditions().requiredCapabilities().keySet()) {
            if (batchCapabilities.contains(e.id())) k = (int) Math.min(k, Math.max(1, ctx.capabilities().getOrZero(e)));
        }
        return k;
    }

    // ---------------- tick ----------------

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            if (maint.tick(ctx, dt, this::completeMaintenance)) return;
        }
        if (wornOut() != null) {
            ctx.fault(ReasonCode.WORN_OUT);
            ctx.setActive(false);
            return;
        }
        PortSet ports = PortSet.of(ctx);
        lastRpm = ports.rpm();
        if (reliefPressure > 0 && relieve(ctx, ports, dt)) {
            ctx.blocked(PRESSURE_RELIEF);
            ctx.setActive(false);
            ctx.markDirty();
            ports.autoPush();
            return;
        }
        RecipeManager rm = ctx.level().getRecipeManager();
        int k = maxBatches(ctx);
        double seconds = dt / 20.0;
        if (storageCapacity > 0 && stored > 0) stored = Math.max(0, stored - storageReleasePerMinute * seconds / 60.0);

        ProcessRecipe current = currentRecipe(rm);
        if (progress.recipeId() != null && current == null) resetBatch(); // 配方被数据包删除

        // 没有在做的批次：找一条投料齐全的配方
        ProcessRecipe startable = null;
        int startBatches = 0;
        ReasonCode blockReason = null;
        boolean wantHeat = current != null;
        if (current == null && quota != 0) {
            for (RecipeHolder<ProcessRecipe> h : recipes(rm)) {
                ProcessRecipe r = h.value();
                int n = availableBatches(r, ports, maxBatches(ctx, r, k));
                if (n <= 0) {
                    // 料是有的，只是纯度不在配方范围内（例如未精馏的三氯氢硅）：报纯度不足，而不是缺料
                    if (blockReason == null && r.fluidInputs().stream().anyMatch(ports::hasFluidBelowPurity))
                        blockReason = ProcessEvaluator.PURITY_LOW;
                    continue;
                }
                if (storageCapacity > 0) {
                    long per = storedPerBatch(r);
                    if (per > 0) n = (int) Math.min(n, (long) Math.floor((storageCapacity - stored) / per));
                    if (n <= 0) {
                        if (blockReason == null) blockReason = STORAGE_FULL;
                        continue;
                    }
                }
                wantHeat = true;
                ProcessEvaluator.Check check = ProcessEvaluator.check(r, env(ctx, ports, r, n, Math.min(dt, tickInterval)));
                if (!check.ok()) {
                    if (blockReason == null) blockReason = check.reason();
                    continue;
                }
                startable = r;
                startBatches = n;
                progress.select(h.id());
                break;
            }
        }
        // 没有固定配方可做：按配比投料炼合金（主规格 2.5）
        AlloyFurnace.Charge charge = null;
        if (current == null && startable == null && quota != 0 && alloyFurnace != null && pinnedRecipe == 0) {
            charge = alloyFurnace.plan(ports, process);
            if (charge != null) {
                wantHeat = true;
                ProcessEvaluator.Check check = ProcessEvaluator.check(charge.recipe(), env(ctx, ports, charge.recipe(), 1, Math.min(dt, tickInterval)));
                if (check.ok()) {
                    startable = charge.recipe();
                    startBatches = 1;
                    chargeRecipe = charge.recipe();
                    progress.select(AlloyFurnace.RECIPE_ID);
                } else {
                    if (blockReason == null) blockReason = check.reason();
                    charge = null;
                }
            }
        }

        if (startable != null) {
            batchPressure = ports.inputPressure(); // 投料后进料口可能空了：本批的工艺压力按投料时算
            if (pressQuality != null) pressQuality.admit(startable, startBatches, ports);
            lot = ProductionLot.begin(process);
            if (charge != null) AlloyFurnace.take(ports, charge, lot);
            else consumeInputs(startable, ports, startBatches, lot);
            if (storageCapacity > 0) stored = Math.min(storageCapacity, stored + storedPerBatch(startable) * startBatches);
            batches = startBatches;
            if (quota > 0) quota--;
            started++;
            finished = false;
            current = startable;
            ctx.markDirty();
        }

        if (current != null) lastDuration = current.duration();
        // 先投料再烧燃料：同一种物品既是原料又是燃料时（高炉的焦炭），优先保证配方用量
        double scale = thermal != null && thermal.scaleWithSegments() ? k : 1;
        if (thermal != null) heat(ports, seconds, scale, wantHeat);

        if (current == null) {
            ctx.setActive(false);
            if (blockReason != null) ctx.blocked(blockReason == ReasonCode.TEMPERATURE_LOW && thermal != null ? PREHEATING : blockReason);
            else if (thermal != null && kelvin > ThermalModel.AMBIENT_K + 1) ctx.blocked(ReasonCode.MISSING_INPUT);
            else ctx.idle();
            ports.autoPush();
            return;
        }

        if (!finished) {
            // 机械负载扭矩 = 额定功率 / 额定角速度：轴网据此判断过载降速或堵转（堵转时配方还在，负载照报）
            double torque = 0;
            for (ProcessRecipe.EnergyUse use : current.energy()) {
                if (use.medium().equals(EnergyMedium.MECHANICAL)) {
                    torque += use.power() * batches / io.github.muxue1230.mi.machines.power.EnergyEndpoint.radPerSecond(ratedRpm);
                }
            }
            if (torque > 0) ports.setShaftLoad(torque);
            // 用能源的配方每次最多推进一个周期，避免空闲后累积的 dt 一次透支能源口
            int step = current.energy().isEmpty() ? dt : Math.min(dt, tickInterval);
            Env actual = env(ctx, ports, current, batches, step);
            ProcessEvaluator.Check check = ProcessEvaluator.check(current, actual);
            if (!check.ok()) {
                ctx.blocked(check.reason());
                ctx.setActive(false);
                ports.autoPush();
                return;
            }
            double before = progress.progress();
            double rpmRatio = rpmFactor(current, ports);
            double speed = check.speed() * rpmRatio;
            int done = progress.advance(step, speed, current.duration());
            for (ProcessRecipe.EnergyUse use : current.energy()) {
                ports.drawEnergy(use.medium(), Math.round(use.power() * batches * step / 20.0 * speed));
            }
            double advanced = done > 0 ? current.duration() - before : progress.progress() - before;
            if (pressQuality != null) pressQuality.measure(advanced, rpmRatio, check.speed());
            if (lot != null) lot.observe(advanced, rpmRatio, check.speed(), ProductionLot.wear(wear),
                    actual.temperature(), actual.pressure(), actual.cleanliness(), current.conditions());
            if (thermal != null && current.heat() > 0) {
                kelvin += current.heat() * batches * Math.min(1.0, advanced / current.duration()) / (thermal.heatCapacity() * scale);
            }
            for (WearPart w : wear) if (!w.perBatch()) w.state().apply(step, w.overheat() ? overheat : 1.0);
            if (done > 0) finished = true;
            ctx.running();
            ctx.setActive(true);
        }

        if (finished) {
            if (output(current, ports, ctx.level().getRandom())) {
                if (pressQuality != null) pressQuality.commit();
                quality.commit(lot);
                for (WearPart w : wear) if (w.perBatch()) w.state().apply(batches, w.overheat() ? overheat : 1.0);
                resetBatch();
                ctx.running();
            } else {
                ctx.blocked(ReasonCode.OUTPUT_FULL);
            }
        }
        ctx.markDirty();
        ports.autoPush();
    }

    @Override
    public boolean writeControl(String field, double value) {
        switch (field) {
            case "SP" -> {
                if (thermal == null) return false;
                double targetC = Temperature.toCelsius(Temperature.ofKelvin(thermal.target()));
                double maxC = thermal.overheat() < Double.MAX_VALUE
                        ? Math.max(targetC, Temperature.toCelsius(Temperature.ofKelvin(thermal.overheat())) + 200)
                        : Math.max(2500, targetC * 1.5);
                setpointK = Temperature.toKelvin(Temperature.ofCelsius(Math.clamp(value, 20.0, maxC)));
                return true;
            }
            case "HEAT" -> {
                if (thermal == null) return false;
                manualHeat = value < 0 ? -1 : Math.clamp(value, 0.0, 100.0);
                return true;
            }
            case "RELIEF" -> {
                if (reliefPressure <= 0) return false;
                reliefSetting = Math.clamp(Units.bar(value), Units.bar(1), reliefPressure);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** 安全阀：进料口里压力超过整定值的流体按 {@value #RELIEF_RATE} mB/s 泄放，计入环境排放。@return 是否在泄放 */
    private boolean relieve(StructureContext ctx, PortSet ports, int dt) {
        boolean any = false;
        for (io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity fp : ports.fluidIn) {
            if (fp.tank().isEmpty() || fp.tank().content().pressure() <= reliefSetting) continue;
            long n = Math.min(fp.tank().amount(), Math.max(1, RELIEF_RATE * dt / 20));
            var fluid = fp.tank().fluid();
            fp.tank().drain(fluid, n, false);
            vented += n;
            relief.vent(ctx.level(), fp.getBlockPos(), fluid, n);
            any = true;
        }
        return any;
    }

    public long vented() {
        return vented;
    }

    private @Nullable WearPart wornOut() {
        for (WearPart w : wear) if (w.state().isWornOut()) return w;
        return null;
    }

    /** 某个耗损部件（测试与调试用）。 */
    public @Nullable WearState wear(String part) {
        for (WearPart w : wear) if (w.name().equals(part)) return w.state();
        return null;
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        if (thermal != null) {
            double scale = thermal.scaleWithSegments() ? maxBatches(ctx) : 1;
            kelvin = thermal.cool(kelvin, dt / 20.0, scale);
            overheat = WearState.acceleration(Math.round(kelvin * 10), Math.round(thermal.overheat() * 10));
        }
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            maint.tick(ctx, dt, this::completeMaintenance);
        }
    }

    private void completeMaintenance(MaintenanceSession.Completed done) {
        WearPart w = findWear(done.part());
        if (w != null) w.state().repair(done.lifeFactor());
    }

    private @Nullable WearPart findWear(String part) {
        for (WearPart w : wear) if (w.name().equalsIgnoreCase(part)) return w;
        return null;
    }

    @Override
    public List<String> maintenanceParts() {
        List<String> out = new ArrayList<>(wear.size());
        for (WearPart w : wear) out.add(w.name());
        return out;
    }

    @Override
    public boolean acceptsSpare(String part, ItemStack stack) {
        WearPart w = findWear(part);
        return w != null && w.accepts(stack);
    }

    @Override
    public int spareCount(StructureContext ctx, String part) {
        WearPart w = findWear(part);
        return w == null ? 0 : w.replaceCount();
    }

    @Override
    public @Nullable String canStartMaintenance(StructureContext ctx, String part) {
        WearPart w = findWear(part);
        if (w == null) return "unknown_part";
        if (maint.isSwapping()) return "swapping";
        if (!w.swap().hot()) {
            var st = ctx.status();
            if (st == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING
                    || (st != io.github.muxue1230.mi.api.machine.MachineStatus.OFF
                    && st != io.github.muxue1230.mi.api.machine.MachineStatus.FAULT && batches > 0)) {
                return "running";
            }
            if (w.swap().maxTempC() > 0 && thermal != null && Temperature.toCelsius(temperature()) > w.swap().maxTempC()) return "too_hot";
        }
        return null;
    }

    @Override
    public int requestMaintenance(StructureContext ctx, String part, @Nullable ResourceLocation preferredItem) {
        WearPart w = findWear(part);
        if (w == null || canStartMaintenance(ctx, part) != null) {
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
        ItemStack taken = port.consumeSpares(w::accepts, w.replaceCount(), pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        double life = w.lifeFor(taken);
        maint.start(ctx, w.name(), w.swap().seconds(), w.swap().hot(), life, ItemStack.EMPTY, w.swap().scrapStack());
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    /** 手持替换件右键控制器：更换最磨损的、能用这个物品更换的部件（遵守与自动换件相同的停机与时长规则，D01）。 */
    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, net.minecraft.world.entity.player.Player player) {
        WearPart target = null;
        for (WearPart w : wear) {
            if (w.lifeFor(stack) < 0 || w.state().damage() == 0) continue;
            if (target == null || w.state().remaining() < target.state().remaining()) target = w;
        }
        if (target == null) return false;
        String deny = canStartMaintenance(ctx, target.name());
        if (deny != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.maint.denied." + deny), true);
            return true;
        }
        double life = target.lifeFor(stack);
        if (!player.getAbilities().instabuild) {
            if (stack.getCount() < target.replaceCount()) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.wear.need_items",
                        target.replaceCount(), stack.getHoverName()), true);
                return true;
            }
            stack.shrink(target.replaceCount());
        }
        maint.start(ctx, target.name(), target.swap().seconds(), target.swap().hot(), life, ItemStack.EMPTY, target.swap().scrapStack());
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.wear.replaced",
                net.minecraft.network.chat.Component.translatable("mi.datapoint." + target.name())), true);
        return true;
    }

    private void resetBatch() {
        if (pressQuality != null) pressQuality.clear();
        lot = null;
        progress.reset();
        batches = 0;
        finished = false;
        chargeRecipe = null;
    }

    private @Nullable ProcessRecipe currentRecipe(RecipeManager rm) {
        ResourceLocation id = progress.recipeId();
        if (id == null || batches <= 0) return null;
        if (id.equals(AlloyFurnace.RECIPE_ID)) return chargeRecipe;
        return rm.byKey(id).map(h -> h.value() instanceof ProcessRecipe pr ? pr : null).orElse(null);
    }

    private List<RecipeHolder<ProcessRecipe>> recipes(RecipeManager rm) {
        List<RecipeHolder<ProcessRecipe>> out = new ArrayList<>();
        for (RecipeHolder<ProcessRecipe> h : rm.getAllRecipesFor(MiProcess.TYPE.get())) {
            if (h.value().process().equals(process)) out.add(h);
        }
        // Pinned indices use the same priority/id order as the selector and PLC. In auto
        // mode only, try supplied dossiers before an ordinary recipe can eat their inputs.
        Comparator<RecipeHolder<ProcessRecipe>> order = Comparator
                .comparingInt((RecipeHolder<ProcessRecipe> h) -> h.value().priority()).reversed()
                .thenComparing(h -> h.id().toString());
        if (pinnedRecipe == 0) order = Comparator.comparing(ProcessMachineLogic::usesDossier).reversed().thenComparing(order);
        out.sort(order);
        if (pinnedRecipe > 0) return pinnedRecipe <= out.size() ? List.of(out.get(pinnedRecipe - 1)) : List.of();
        return out;
    }

    private static boolean usesDossier(RecipeHolder<ProcessRecipe> recipe) {
        for (var input : recipe.value().itemInputs()) {
            if (input.consumed()) continue;
            for (var stack : input.ingredient().getItems()) {
                if (stack.is(MiItems.TECHNICAL_DOSSIER.get())) return true;
            }
        }
        return false;
    }

    /** 控制器指定的配方序号（0 = 自动）。 */
    private int pinnedRecipe;
    /** 控制器下发的剩余批数（-1 不限）与累计开批数。 */
    private int quota = -1;
    private long started;

    @Override
    public int quota() {
        return quota;
    }

    @Override
    public void setQuota(int batches) {
        quota = Math.max(-1, batches);
    }

    @Override
    public long batchesDone() {
        return started;
    }

    @Override
    public int selectedRecipe() {
        return pinnedRecipe;
    }

    @Override
    public void selectRecipe(int index) {
        pinnedRecipe = Math.max(0, index);
    }

    // ---------------- 投料 ----------------

    /** 投料够做几批（≤ max）。 */
    static int availableBatches(ProcessRecipe r, PortSet ports, int max) {
        int n = max;
        for (ProcessRecipe.ItemInput in : r.itemInputs()) {
            int have = ports.countItems(in.ingredient());
            if (!in.consumed()) {
                if (have < in.count()) return 0;
                continue;
            }
            n = Math.min(n, have / in.count());
            if (n <= 0) return 0;
        }
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) {
            n = (int) Math.min(n, ports.countFluid(in) / in.amount());
            if (n <= 0) return 0;
        }
        return n;
    }

    /** 一批投进堆存的件数：消耗掉的物品原料总数。 */
    static long storedPerBatch(ProcessRecipe r) {
        long n = 0;
        for (ProcessRecipe.ItemInput in : r.itemInputs()) if (in.consumed()) n += in.count();
        return n;
    }

    /** 已堆存的件数（没有库容时为 0）。 */
    public long stored() {
        return (long) Math.ceil(stored);
    }

    public long storageCapacity() {
        return storageCapacity;
    }

    /** 测试与命令用：直接设定堆存量。 */
    public void setStored(long amount) {
        stored = Math.max(0, Math.min(storageCapacity, amount));
    }

    private static void consumeInputs(ProcessRecipe r, PortSet ports, int n, @Nullable ProductionLot lot) {
        for (ProcessRecipe.ItemInput in : r.itemInputs()) if (in.consumed()) ports.extractItems(in.ingredient(), in.count() * n, lot);
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) ports.extractFluid(in, in.amount() * n, lot);
    }

    // ---------------- 出料 ----------------

    private boolean output(ProcessRecipe r, PortSet ports, RandomSource random) {
        List<ItemStack> main = new ArrayList<>();
        List<ItemStack> by = new ArrayList<>();
        ProductionLot.items(lot, r, batches, random, main, by);
        if (pressQuality != null) pressQuality.grade(r, batches, main);
        List<TemperedFluid> fMain = new ArrayList<>();
        List<TemperedFluid> fBy = new ArrayList<>();
        for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
            (o.byproduct() ? fBy : fMain).add(new TemperedFluid(o.fluid(), o.amount() * batches, o.temperature(), o.pressure(), r.fluidPurity(o)));
        }
        if (!main.isEmpty()) quality.grade(lot, main);
        else if (r.outputPurity().isEmpty() && r.fluidOutputs().stream()
                .noneMatch(o -> !o.byproduct() && o.purity().isPresent())) quality.melt(lot, fMain);
        // 主产物与副产物可能共用出料口：合并后一起模拟
        if (!ports.outputsFit(main, by)) return false;
        boolean sharedFluids = ports.fluidTargets(true) == ports.fluidTargets(false);
        if (sharedFluids) {
            List<TemperedFluid> all = new ArrayList<>(fMain);
            all.addAll(fBy);
            if (!PortSet.fluidsFit(ports.fluidTargets(false), all)) return false;
        } else if (!PortSet.fluidsFit(ports.fluidTargets(false), fMain) || !PortSet.fluidsFit(ports.fluidTargets(true), fBy)) {
            return false;
        }
        for (ItemStack s : main) PortSet.insertItem(ports.itemTargets(false), s);
        for (ItemStack s : by) PortSet.insertItem(ports.itemTargets(true), s);
        for (TemperedFluid f : fMain) PortSet.insertFluid(ports.fluidTargets(false), f);
        for (TemperedFluid f : fBy) PortSet.insertFluid(ports.fluidTargets(true), f);
        return true;
    }

    // ---------------- 热 ----------------

    private void heat(PortSet ports, double seconds, double scale, boolean wantHeat) {
        ThermalModel t = thermal;
        if (t == null) return;
        kelvin = t.cool(kelvin, seconds, scale);
        if (t.maxHeating() > 0) {
            double capacity = t.heatCapacity() * scale;
            double want;
            if (manualHeat >= 0) {
                want = t.maxHeating() * scale * (manualHeat / 100.0) * seconds;
            } else if (wantHeat && kelvin < setpointK) {
                double need = (setpointK - kelvin) * capacity;
                double budget = t.maxHeating() * scale * seconds;
                want = Math.min(need, budget);
            } else {
                want = 0;
            }
            if (want > 0) {
                while (heatBuffer < want && burnOneFuel(ports, t)) {
                    // 一次烧一个燃料，多余的热量留在缓冲里
                }
                // 热网：缺的热量先从热口（热管送来的热）取
                if (heatBuffer < want) heatBuffer += ports.drawEnergy(EnergyMedium.HEAT, (long) Math.ceil(want - heatBuffer));
                // 电加热（铝电解槽预热、保温）：缺的热量从电能口取
                if (t.electric() && heatBuffer < want) heatBuffer += ports.drawEnergy(EnergyMedium.ELECTRIC, (long) Math.ceil(want - heatBuffer));
                double used = Math.min(want, heatBuffer);
                heatBuffer -= used;
                kelvin += used / capacity;
            }
        }
        overheat = WearState.acceleration(Math.round(kelvin * 10), Math.round(t.overheat() * 10));
    }

    private static final long FLUID_FUEL_CHUNK = 1_000_000;

    private boolean burnOneFuel(PortSet ports, ThermalModel t) {
        for (var e : t.fuels().entrySet()) {
            if (ports.extractItems(s -> s.is(e.getKey()), 1) == 1) {
                heatBuffer += e.getValue();
                return true;
            }
        }
        // 液体 / 气体燃料：每次烧够 1 MJ 的量（燃料油 25 mB、煤气 250 mB 左右）
        for (var e : t.fluidFuels().entrySet()) {
            long perMb = Math.max(1, e.getValue());
            long amount = Math.max(1, FLUID_FUEL_CHUNK / perMb);
            TemperedFluid got = ports.extractFuel(e.getKey(), amount);
            if (got != null && got.amount() > 0) {
                heatBuffer += got.amount() * perMb;
                return true;
            }
        }
        return false;
    }

    // ---------------- 环境 ----------------

    /** 转速倍率：配方用机械能时 = min(转速, 上限) / 额定转速；不用机械能时为 1。 */
    private double rpmFactor(ProcessRecipe r, PortSet ports) {
        for (ProcessRecipe.EnergyUse use : r.energy()) {
            if (use.medium().equals(EnergyMedium.MECHANICAL)) return Math.min(ports.rpm(), maxRpm) / ratedRpm;
        }
        return 1;
    }

    /**
     * 每批可用功率：能源口存量折算成本次步长内的功率，按批数平分；转速高于额定时做得更快，
     * 每秒耗能也按同一倍率增加，所以可用功率再除以转速倍率。
     */
    private Env env(StructureContext ctx, PortSet ports, ProcessRecipe r, int batches, int step) {
        Map<EnergyMedium, Long> power = new HashMap<>();
        double factor = rpmFactor(r, ports);
        for (ProcessRecipe.EnergyUse use : r.energy()) {
            long stored = ports.storedEnergy(use.medium());
            long w = factor <= 0 ? 0 : Math.round(stored * 20.0 / Math.max(1, step) / Math.max(1, batches) / factor);
            power.put(use.medium(), w);
        }
        // 段数作为一项能力（mi:segments），配方可以要求「至少 N 段」（例如蒸馏塔 5 层以上才能完全分馏）
        CapabilitySet caps = ctx.capabilities().merge(CapabilitySet.builder().add(SEGMENTS, ctx.segmentCount()).build());
        // 设施在封闭的房间里（房间框架）：房间的洁净度属性与设施自己的过滤单元相加
        int clean = (int) Math.min(10, caps.getOrZero(CLEANLINESS)
                + (long) io.github.muxue1230.mi.api.MiApi.rooms().property(ctx.level(), ctx.controllerPos(),
                        io.github.muxue1230.mi.api.room.RoomApi.CLEANLINESS));
        PurityGrade purity = r.conditions().minInputPurity().isPresent() ? inputPurity(r, ports) : PurityGrade.CRUDE;
        return new Env(thermal != null ? temperature() : Temperature.AMBIENT, caps, power,
                Math.max(ports.inputPressure(), batches > 0 && progress.recipeId() != null ? batchPressure : 0), clean, purity);
    }

    /** 进料口里配方原料的最低纯度：没带纯度组件的物品按粗制算。 */
    /** 耗材（石英坩埚、金刚石线锯、金键合线）不参与「输入纯度」：它们按电子级标准另行生产，不带纯度等级。 */
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> PURITY_EXEMPT = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mi", "purity_exempt"));

    private static PurityGrade inputPurity(ProcessRecipe r, PortSet ports) {
        PurityGrade min = PurityGrade.ELECTRONIC;
        for (var in : r.itemInputs()) {
            if (java.util.Arrays.stream(in.ingredient().getItems()).allMatch(st -> st.is(PURITY_EXEMPT))) continue;
            for (PurityGrade g : PurityGrade.values()) {
                if (g.ordinal() >= min.ordinal()) break;
                if (ports.countItems(st -> in.ingredient().test(st) && purityOf(st) == g) > 0) {
                    min = g;
                    break;
                }
            }
        }
        return min;
    }

    private static PurityGrade purityOf(net.minecraft.world.item.ItemStack st) {
        PurityGrade g = st.get(io.github.muxue1230.mi.core.registry.MiDataComponents.PURITY.get());
        return g == null ? PurityGrade.CRUDE : g;
    }

    /**
     * @param pressure    工艺压力：进料流体（例如蒸汽）的最高压力，至少一个大气压
     * @param cleanliness 洁净度：结构里过滤单元提供的 mi:cleanliness 能力之和，上限 10
     */
    private record Env(int temperature, CapabilitySet capabilities, Map<EnergyMedium, Long> power, long pressure,
                       int cleanliness, PurityGrade inputPurity) implements ProcessEnvironment {
        @Override public long availablePower() { return 0; }
        @Override public long availablePower(EnergyMedium medium) { return power.getOrDefault(medium, 0L); }
    }

    // ---------------- 生命周期 ----------------

    @Override
    public void onSuspended(StructureContext ctx, SuspendReason reason) {
        ctx.setActive(false);
    }

    @Override
    public void onDismantled(StructureContext ctx, DropSink drops) {
        // 进行中的批次投料已经扣除，拆除时随设施损失；端口缓冲留在端口方块里
        resetBatch();
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("recipe", progress.recipeId() == null ? "" : progress.recipeId().toString());
        sink.put("batches", batches);
        sink.put("recipe_select", pinnedRecipe);
        sink.put("quota", quota);
        sink.put("batches_done", started);
        if (pressQuality != null) pressQuality.data(sink);
        quality.data(sink);
        if (thermal != null) {
            sink.put("temperature", Temperature.toCelsius(temperature()));
            sink.put("sp", Math.round(Temperature.toCelsius(Temperature.ofKelvin(setpointK))));
            sink.put("heat", manualHeat < 0 ? -1 : Math.round(manualHeat));
            sink.put("auto", manualHeat < 0 ? 1 : 0);
        }
        if (lastRpm > 0) sink.put("rpm", Math.round(lastRpm));
        if (reliefPressure > 0) {
            sink.put("vented", vented);
            sink.put("relief", Math.round(reliefSetting / 1000.0) / 100.0);
        }
        if (storageCapacity > 0) {
            sink.put("stored", stored());
            sink.put("storage_capacity", storageCapacity);
            sink.put("fill", Math.round(stored * 100.0 / storageCapacity));
        }
        for (WearPart w : wear) w.state().writeDataPoints(sink);
        if (!wear.isEmpty()) maint.writeDataPoints(sink, maintenanceParts());
    }

    /** 进度 0..1（无批次时为 0）。 */
    public double fraction(RecipeManager rm) {
        ProcessRecipe r = currentRecipe(rm);
        return r == null ? 0 : finished ? 1 : progress.fraction(r.duration());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("progress", progress.save());
        if (pressQuality != null) pressQuality.save(tag, registries);
        quality.save(tag);
        if (lot != null) lot.save(tag);
        tag.putInt("batches", batches);
        tag.putBoolean("finished", finished);
        tag.putDouble("kelvin", kelvin);
        tag.putDouble("heat_buffer", heatBuffer);
        if (thermal != null) {
            tag.putDouble("setpoint_k", setpointK);
            tag.putDouble("manual_heat", manualHeat);
        }
        if (reliefPressure > 0) tag.putLong("relief_setting", reliefSetting);
        tag.putLong("batch_pressure", batchPressure);
        if (pinnedRecipe > 0) tag.putInt("pinned_recipe", pinnedRecipe);
        if (quota >= 0) tag.putInt("quota", quota);
        tag.putLong("started", started);
        if (stored > 0) tag.putDouble("stored", stored);
        if (chargeRecipe != null) {
            ProcessRecipe.CODEC.codec().encodeStart(net.minecraft.resources.RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, registries), chargeRecipe)
                    .ifSuccess(t -> tag.put("alloy_charge", t));
        }
        CompoundTag w = new CompoundTag();
        for (WearPart part : wear) part.state().save(w);
        tag.put("wear", w);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        progress.load(tag.getCompound("progress"));
        if (pressQuality != null) pressQuality.load(tag, registries);
        quality.load(tag);
        lot = ProductionLot.load(tag);
        batches = tag.getInt("batches");
        finished = tag.getBoolean("finished");
        kelvin = tag.contains("kelvin") ? tag.getDouble("kelvin") : ThermalModel.AMBIENT_K;
        heatBuffer = tag.getDouble("heat_buffer");
        setpointK = thermal != null && tag.contains("setpoint_k") ? tag.getDouble("setpoint_k") : (thermal != null ? thermal.target() : ThermalModel.AMBIENT_K);
        manualHeat = tag.contains("manual_heat") ? tag.getDouble("manual_heat") : -1;
        reliefSetting = reliefPressure > 0 && tag.contains("relief_setting") ? Math.clamp(tag.getLong("relief_setting"), Units.bar(1), reliefPressure) : reliefPressure;
        batchPressure = tag.getLong("batch_pressure");
        pinnedRecipe = tag.getInt("pinned_recipe");
        quota = tag.contains("quota") ? tag.getInt("quota") : -1;
        started = tag.getLong("started");
        stored = tag.getDouble("stored");
        chargeRecipe = tag.contains("alloy_charge")
                ? ProcessRecipe.CODEC.codec().parse(net.minecraft.resources.RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, registries), tag.get("alloy_charge")).result().orElse(null)
                : null;
        CompoundTag w = tag.contains("wear") ? tag.getCompound("wear") : tag.getCompound("lining");
        for (WearPart part : wear) part.state().load(w);
        maint.load(tag, registries);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (thermal != null) {
            tag.putDouble("setpoint_k", setpointK);
            tag.putDouble("manual_heat", manualHeat);
        }
        if (reliefPressure > 0) tag.putLong("relief_setting", reliefSetting);
        tag.putInt("pinned_recipe", pinnedRecipe);
        tag.putInt("quota", quota);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("setpoint_k")) writeControl("SP", Temperature.toCelsius(Temperature.ofKelvin(tag.getDouble("setpoint_k"))));
        if (tag.contains("manual_heat")) writeControl("HEAT", tag.getDouble("manual_heat"));
        if (reliefPressure > 0 && tag.contains("relief_setting")) {
            reliefSetting = Math.clamp(tag.getLong("relief_setting"), Units.bar(1), reliefPressure);
        }
        if (tag.contains("pinned_recipe")) selectRecipe(tag.getInt("pinned_recipe"));
        if (tag.contains("quota")) setQuota(tag.getInt("quota"));
    }

    @Override
    public List<io.github.muxue1230.mi.core.machine.WearState> wearParts() {
        List<io.github.muxue1230.mi.core.machine.WearState> out = new ArrayList<>(wear.size());
        for (WearPart w : wear) out.add(w.state());
        return out;
    }
}

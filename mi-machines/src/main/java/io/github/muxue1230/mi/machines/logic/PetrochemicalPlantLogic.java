package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.machines.control.ControlReadable;
import io.github.muxue1230.mi.machines.control.ValveControlled;
import io.github.muxue1230.mi.process.MiProcess;
import net.minecraft.world.item.ItemStack;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 基础石化装置 {@code mi:petrochemical_plant}（设施规格 8.2）：常压蒸馏塔和裂解炉合在一座模块化设施里。
 * <ol>
 *   <li>常压炉 + 蒸馏塔（每段一层塔板，5 层以上完全分馏）：原油做 {@code mi:distillation} 配方；
 *       裂解原料（石脑油、轻质混合油）进厂内原料罐，柴油、燃料油、重油出料；</li>
 *   <li>裂解炉（结构头部）：原料罐里的油（不够再从进料口取）+ 进料口的蒸汽做 {@code mi:cracking} 配方。
 *       收率随炉管温度变化（{@link CrackingYield}），按本批的平均炉温算；</li>
 *   <li>炼厂气、裂解燃料气进厂内燃料气罐，两座炉子先烧自产燃料气，不够再烧进料口的燃料和煤；</li>
 *   <li>聚合釜（原来单独的反应釜做的聚合并进来）：进料口有聚合催化剂时，裂解出的乙烯先进厂内单体罐，
 *       做 {@code mi:polymerization} 配方（乙烯 + 催化剂 → 聚乙烯），产物从物品出料口（或设施存储）出。</li>
 * </ol>
 * 裂解炉的燃料阀可由基础控制器接管（VALVE 指令写开度，调炉温）；控制器读数为炉管温度 °C。
 * 原料罐、燃料气罐满了，多出的从出料口送出。
 */
public final class PetrochemicalPlantLogic implements StructureLogic, ValveControlled, ControlReadable,
        io.github.muxue1230.mi.machines.control.ControlWritable {
    public static final ResourceLocation TYPE = MiConstants.id("petrochemical_plant");
    static final ResourceLocation DISTILL = MiConstants.id("distillation");
    static final ResourceLocation CRACK = MiConstants.id("cracking");
    static final ResourceLocation POLYMERIZE = MiConstants.id("polymerization");
    static final ResourceLocation SEGMENTS = MiConstants.id("segments");
    static final long TANK_CAP = 4000;
    static final long FUEL_CHUNK = 1_000_000;

    private final ThermalModel towerHeater;
    private final ThermalModel coilHeater;
    private final Set<Fluid> internalFuels = new HashSet<>();
    private double towerK = ThermalModel.AMBIENT_K;
    private double coilK = ThermalModel.AMBIENT_K;
    private double towerBuf;
    private double coilBuf;
    private double towerSpK;
    private double coilSpK;
    private int towerHeat;
    private int opening;
    private @Nullable ResourceLocation distill;
    private int distillProgress;
    private @Nullable ResourceLocation crack;
    private int crackProgress;
    /** 本批炉温（°C）× tick 的累计，出料时求平均。 */
    private double crackTempSum;
    private final Map<Fluid, Long> tanks = new LinkedHashMap<>();
    private double lastYield;
    private @Nullable ResourceLocation polymer;
    private int polymerProgress;
    private final ProductionQuality quality = new ProductionQuality();
    private @Nullable ProductionLot polymerLot;
    /** Mean squared cracking-temperature deviation in each mixed monomer tank. */
    private final Map<Fluid, Double> monomerErrors = new LinkedHashMap<>();

    public PetrochemicalPlantLogic(CompoundTag p) {
        towerHeater = ThermalModel.parse(p.getCompound("tower_heater"));
        coilHeater = ThermalModel.parse(p.getCompound("coil_heater"));
        towerSpK = towerHeater.target();
        coilSpK = coilHeater.target();
        int initMode = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
        towerHeat = initMode;
        opening = initMode;
        for (Tag t : p.getList("internal_fuels", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(t.getAsString());
            if (id != null) BuiltInRegistries.FLUID.getOptional(id).ifPresent(internalFuels::add);
        }
    }

    @Override
    public int tickInterval() {
        return 10;
    }

    public double towerCelsius() {
        return Temperature.toCelsius(Temperature.ofKelvin(towerK));
    }

    public double coilCelsius() {
        return coilK - 273.15;
    }

    /** 测试用：直接设两座炉子的温度 °C。 */
    public void setTemperatures(double towerC, double coilC) {
        towerK = towerC + 273.15;
        coilK = coilC + 273.15;
    }

    public long tank(Fluid f) {
        return tanks.getOrDefault(f, 0L);
    }

    @Override
    public void setValveOpening(int percent) {
        opening = percent < 0 ? -1 : Math.min(100, percent);
    }

    @Override
    public int valveOpening() {
        return opening < 0 ? 100 : opening;
    }

    @Override
    public double controlValue() {
        return Math.round(coilCelsius());
    }

    @Override
    public boolean writeControl(String field, double value) {
        switch (field) {
            case "SP", "COIL_SP" -> coilSpK = Temperature.toKelvin(Temperature.ofCelsius(Math.clamp(value, 20.0, 1100.0)));
            case "TOWER_SP" -> towerSpK = Temperature.toKelvin(Temperature.ofCelsius(Math.clamp(value, 20.0, 1100.0)));
            case "TOWER_HEAT", "TOWER_OPEN" -> towerHeat = value < 0 ? -1 : (int) Math.round(Math.clamp(value, 0.0, 100.0));
            case "HEAT", "COIL_HEAT", "OPEN" -> setValveOpening(value < 0 ? -1 : (int) Math.round(Math.clamp(value, 0.0, 100.0)));
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---------------- 炉子 ----------------

    private double heat(double kelvin, double[] buf, ThermalModel m, double spK, PortSet ports, double seconds, boolean want, double factor, boolean thermostat) {
        kelvin = m.cool(kelvin, seconds, 1);
        if (!want || m.maxHeating() <= 0 || factor <= 0) return kelvin;
        double need = thermostat ? (spK - kelvin) * m.heatCapacity() : Double.MAX_VALUE;
        if (need <= 0) return kelvin;
        double want2 = Math.min(need, m.maxHeating() * factor * seconds);
        while (buf[0] < want2 && burn(buf, m, ports)) {
            // 一次烧一份
        }
        double used = Math.min(want2, buf[0]);
        buf[0] -= used;
        return kelvin + used / m.heatCapacity();
    }

    private boolean burn(double[] buf, ThermalModel m, PortSet ports) {
        // 先烧自产燃料气
        for (Fluid f : internalFuels) {
            long have = tanks.getOrDefault(f, 0L);
            long perMb = Math.max(1, m.fluidFuels().getOrDefault(f, 4000L));
            if (have <= 0) continue;
            long n = Math.min(have, Math.max(1, FUEL_CHUNK / perMb));
            take(f, n);
            buf[0] += n * perMb;
            return true;
        }
        for (var e : m.fluidFuels().entrySet()) {
            long perMb = Math.max(1, e.getValue());
            TemperedFluid got = ports.extractFuel(e.getKey(), Math.max(1, FUEL_CHUNK / perMb));
            if (got != null && got.amount() > 0) {
                buf[0] += got.amount() * perMb;
                return true;
            }
        }
        for (var e : m.fuels().entrySet()) {
            if (ports.extractItems(s -> s.is(e.getKey()), 1) == 1) {
                buf[0] += e.getValue();
                return true;
            }
        }
        return false;
    }

    // ---------------- 料源 ----------------

    private void take(Fluid f, long n) {
        long have = tanks.getOrDefault(f, 0L);
        if (have <= n) {
            tanks.remove(f);
            monomerErrors.remove(f);
        } else tanks.put(f, have - n);
    }

    private long count(ProcessRecipe.FluidInput in, PortSet ports) {
        // 厂内暂存的料不记纯度，按工业级算
        long own = 0;
        if (in.acceptsPurity(TemperedFluid.DEFAULT_PURITY)) {
            for (var e : tanks.entrySet()) {
                if (in.matches(e.getKey())) own += e.getValue();
            }
        }
        return own + ports.countFluid(in);
    }

    private boolean available(ProcessRecipe r, PortSet ports) {
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) if (count(in, ports) < in.amount()) return false;
        for (ProcessRecipe.ItemInput in : r.itemInputs()) if (ports.countItems(in.ingredient()) < in.count()) return false;
        return true;
    }

    private void consume(ProcessRecipe r, PortSet ports) { consume(r, ports, null); }

    private void consume(ProcessRecipe r, PortSet ports, @Nullable ProductionLot lot) {
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) {
            long left = in.amount();
            if (in.acceptsPurity(TemperedFluid.DEFAULT_PURITY)) {
                for (Fluid f : List.copyOf(tanks.keySet())) {
                    if (left <= 0) break;
                    if (!in.matches(f)) continue;
                    long have = tanks.getOrDefault(f, 0L);
                    long n = Math.min(have, left);
                    if (n > 0) {
                        if (lot != null) lot.sampleMonomer(new TemperedFluid(f, n, Temperature.AMBIENT),
                                monomerErrors.getOrDefault(f, 0.0));
                        take(f, n);
                        left -= n;
                    }
                }
            }
            if (left > 0) ports.extractFluid(in, left, lot);
        }
        for (var in : r.itemInputs()) if (in.consumed()) ports.extractItems(in.ingredient(), in.count(), lot);
    }

    private static List<RecipeHolder<ProcessRecipe>> recipes(RecipeManager rm, ResourceLocation process) {
        List<RecipeHolder<ProcessRecipe>> out = new ArrayList<>();
        for (RecipeHolder<ProcessRecipe> h : rm.getAllRecipesFor(MiProcess.TYPE.get())) {
            if (h.value().process().equals(process)) out.add(h);
        }
        out.sort(Comparator.comparingInt((RecipeHolder<ProcessRecipe> h) -> -h.value().priority()).thenComparing(h -> h.id().toString()));
        return out;
    }

    private static @Nullable ProcessRecipe byId(RecipeManager rm, @Nullable ResourceLocation id) {
        if (id == null) return null;
        return rm.byKey(id).map(h -> h.value() instanceof ProcessRecipe pr ? pr : null).orElse(null);
    }

    private static boolean hot(ProcessRecipe r, double kelvin) {
        return r.conditions().minTemperature().map(t -> kelvin * 10 >= t).orElse(true);
    }

    /** 裂解原料：任一裂解配方的流体输入（蒸汽除外）。 */
    private static Set<Fluid> crackFeeds(List<RecipeHolder<ProcessRecipe>> crackRecipes) {
        Set<Fluid> out = new HashSet<>();
        for (RecipeHolder<ProcessRecipe> h : crackRecipes) {
            if (!h.value().fluidInputs().isEmpty()) out.add(h.value().fluidInputs().getFirst().fluid());
        }
        return out;
    }

    // ---------------- 主循环 ----------------

    @Override
    public void tick(StructureContext ctx, int dt) {
        RecipeManager rm = ctx.level().getRecipeManager();
        PortSet ports = PortSet.of(ctx);
        double seconds = dt / 20.0;
        int trays = ctx.segmentCount();
        List<RecipeHolder<ProcessRecipe>> distillRecipes = recipes(rm, DISTILL);
        List<RecipeHolder<ProcessRecipe>> crackRecipes = recipes(rm, CRACK);
        Set<Fluid> feeds = crackFeeds(crackRecipes);
        ReasonCode why = null;
        boolean active = false;

        if (distill != null && byId(rm, distill) == null) distill = null;
        if (crack != null && byId(rm, crack) == null) crack = null;
        if (polymer != null && byId(rm, polymer) == null) {
            polymer = null;
            polymerLot = null;
        }
        List<RecipeHolder<ProcessRecipe>> polyRecipes = recipes(rm, POLYMERIZE);
        // 有催化剂（聚合配方的物品料齐）时，裂解出的单体留在厂内给聚合釜用
        Set<Fluid> monomers = new HashSet<>();
        for (RecipeHolder<ProcessRecipe> h : polyRecipes) {
            ProcessRecipe r = h.value();
            boolean catalyst = true;
            for (ProcessRecipe.ItemInput in : r.itemInputs()) if (ports.countItems(in.ingredient()) < in.count()) catalyst = false;
            if (catalyst) for (ProcessRecipe.FluidInput in : r.fluidInputs()) monomers.add(in.fluid());
        }

        // 有活干（或有料可做）才点火
        boolean towerWant = distill != null;
        for (RecipeHolder<ProcessRecipe> h : distillRecipes) towerWant |= available(h.value(), ports);
        boolean coilWant = crack != null;
        for (RecipeHolder<ProcessRecipe> h : crackRecipes) coilWant |= available(h.value(), ports);
        double[] b = {towerBuf};
        towerK = Math.min(heat(towerK, b, towerHeater, towerSpK, ports, seconds,
                towerHeat < 0 ? towerWant : towerHeat > 0,
                towerHeat < 0 ? 1 : towerHeat / 100.0,
                towerHeat < 0),
                Temperature.toKelvin(Temperature.ofCelsius(1100)));
        towerBuf = b[0];
        b[0] = coilBuf;
        coilK = Math.min(heat(coilK, b, coilHeater, coilSpK, ports, seconds,
                opening < 0 ? coilWant : opening > 0,
                opening < 0 ? 1 : opening / 100.0,
                opening < 0),
                Temperature.toKelvin(Temperature.ofCelsius(1100)));
        coilBuf = b[0];

        // 1. 蒸馏
        ProcessRecipe d = byId(rm, distill);
        if (d == null) {
            for (RecipeHolder<ProcessRecipe> h : distillRecipes) {
                ProcessRecipe r = h.value();
                if (r.conditions().capabilities().getOrDefault(SEGMENTS, 0L) > trays || !available(r, ports)) continue;
                if (!hot(r, towerK)) {
                    why = ProcessMachineLogic.PREHEATING;
                    continue;
                }
                consume(r, ports);
                distill = h.id();
                distillProgress = 0;
                d = r;
                break;
            }
        }
        if (d != null) {
            if (distillProgress < d.duration()) {
                if (hot(d, towerK)) {
                    distillProgress += dt;
                    active = true;
                } else why = ReasonCode.TEMPERATURE_LOW;
            }
            if (distillProgress >= d.duration()) {
                List<TemperedFluid> out = new ArrayList<>();
                for (ProcessRecipe.FluidOutput o : d.fluidOutputs()) out.add(new TemperedFluid(o.fluid(), o.amount(), o.temperature(), o.pressure(), d.fluidPurity(o)));
                if (store(out, feeds, ports, 0)) {
                    distill = null;
                    distillProgress = 0;
                } else why = ReasonCode.OUTPUT_FULL;
            }
        }

        // 2. 裂解
        ProcessRecipe c = byId(rm, crack);
        double coilC = coilCelsius();
        if (c == null) {
            for (RecipeHolder<ProcessRecipe> h : crackRecipes) {
                ProcessRecipe r = h.value();
                if (!available(r, ports)) continue;
                if (coilC < CrackingYield.MIN_CELSIUS) {
                    if (why == null) why = ProcessMachineLogic.PREHEATING;
                    break;
                }
                consume(r, ports);
                crack = h.id();
                crackProgress = 0;
                crackTempSum = 0;
                c = r;
                break;
            }
        }
        if (c != null) {
            if (crackProgress < c.duration()) {
                if (coilC >= CrackingYield.MIN_CELSIUS) {
                    int step = Math.min(dt, c.duration() - crackProgress);
                    crackProgress += step;
                    crackTempSum += coilC * step;
                    active = true;
                } else if (why == null) why = ReasonCode.TEMPERATURE_LOW;
            }
            if (crackProgress >= c.duration()) {
                double avg = crackTempSum / Math.max(1, crackProgress);
                List<ProcessRecipe.FluidOutput> outs = c.fluidOutputs();
                List<TemperedFluid> out = new ArrayList<>();
                if (outs.size() == 3) {
                    long[] split = CrackingYield.split(new long[]{outs.get(0).amount(), outs.get(1).amount(), outs.get(2).amount()}, avg);
                    for (int i = 0; i < 3; i++) {
                        ProcessRecipe.FluidOutput o = outs.get(i);
                        if (split[i] > 0) out.add(new TemperedFluid(o.fluid(), split[i], o.temperature(), o.pressure(), c.fluidPurity(o)));
                    }
                    lastYield = CrackingYield.ethylene(avg);
                } else {
                    for (ProcessRecipe.FluidOutput o : outs) out.add(new TemperedFluid(o.fluid(), o.amount(), o.temperature(), o.pressure(), c.fluidPurity(o)));
                }
                // 850 °C is the recipe reference temperature used in CrackingYield.
                double deviation = (avg - 850) / 120;
                if (store(out, monomers, ports, deviation * deviation)) {
                    crack = null;
                    crackProgress = 0;
                    crackTempSum = 0;
                } else if (why == null) why = ReasonCode.OUTPUT_FULL;
            }
        }

        // 3. 聚合
        ProcessRecipe pr = byId(rm, polymer);
        if (pr == null) {
            for (RecipeHolder<ProcessRecipe> h : polyRecipes) {
                if (!available(h.value(), ports)) continue;
                polymerLot = ProductionLot.begin(POLYMERIZE);
                consume(h.value(), ports, polymerLot);
                polymer = h.id();
                polymerProgress = 0;
                pr = h.value();
                break;
            }
        }
        if (pr != null) {
            if (polymerProgress < pr.duration()) {
                if (polymerLot != null) polymerLot.measure(Math.min(dt, pr.duration() - polymerProgress), 1, 1, 0, 1);
                polymerProgress += dt;
                active = true;
            }
            if (polymerProgress >= pr.duration()) {
                List<ItemStack> main = new ArrayList<>(), side = new ArrayList<>();
                ProductionLot.items(polymerLot, pr, 1, ctx.level().random, main, side);
                quality.grade(polymerLot, main);
                if (ports.outputsFit(main, side)) {
                    for (ItemStack st : main) PortSet.insertItem(ports.itemTargets(false), st);
                    for (ItemStack st : side) PortSet.insertItem(ports.itemTargets(true), st);
                    quality.commit(polymerLot);
                    polymerLot = null;
                    polymer = null;
                    polymerProgress = 0;
                } else if (why == null) why = ReasonCode.OUTPUT_FULL;
            }
        }

        ports.autoPush();
        ctx.markDirty();
        if (active) {
            ctx.running();
            ctx.setActive(true);
        } else {
            if (why != null) ctx.blocked(why);
            else ctx.idle();
            ctx.setActive(false);
        }
    }

    /** 产物入库：裂解原料、自产燃料气进厂内罐（罐满再出料），其余出料。@return 是否全部放下 */
    private boolean store(List<TemperedFluid> out, Set<Fluid> feeds, PortSet ports, double errorSquared) {
        List<TemperedFluid> external = new ArrayList<>();
        Map<Fluid, Long> internal = new LinkedHashMap<>();
        for (TemperedFluid f : out) {
            long room = feeds.contains(f.fluid()) || internalFuels.contains(f.fluid())
                    ? Math.max(0, TANK_CAP - tanks.getOrDefault(f.fluid(), 0L)) : 0;
            long in = Math.min(room, f.amount());
            if (in > 0) internal.merge(f.fluid(), in, Long::sum);
            if (f.amount() > in) external.add(new TemperedFluid(f.fluid(), f.amount() - in, f.temperature(), f.pressure(), f.purity()));
        }
        if (!PortSet.fluidsFit(ports.fluidTargets(false), external)) return false;
        for (TemperedFluid f : external) PortSet.insertFluid(ports.fluidTargets(false), f);
        for (var e : internal.entrySet()) {
            Fluid f = e.getKey();
            long old = tanks.getOrDefault(f, 0L);
            long total = tanks.merge(f, e.getValue(), Long::sum);
            if (ProductionQuality.enabled() && feeds.contains(f)) {
                double prior = monomerErrors.getOrDefault(f, 0.0);
                monomerErrors.put(f, (old * prior + e.getValue() * errorSquared) / total);
            }
        }
        return true;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        quality.data(sink);
        sink.put("tower_temperature", Math.round(towerCelsius()));
        sink.put("coil_temperature", Math.round(coilCelsius()));
        sink.put("valve", valveOpening());
        sink.put("sp", Math.round(coilSpK - 273.15));
        sink.put("coil_sp", Math.round(coilSpK - 273.15));
        sink.put("tower_sp", Math.round(towerSpK - 273.15));
        sink.put("heat", opening);
        sink.put("tower_heat", towerHeat);
        sink.put("auto", opening < 0 ? 1 : 0);
        sink.put("coil_auto", opening < 0 ? 1 : 0);
        sink.put("tower_auto", towerHeat < 0 ? 1 : 0);
        sink.put("ethylene_yield", Math.round(lastYield * 100));
        for (var e : tanks.entrySet()) sink.put("tank." + BuiltInRegistries.FLUID.getKey(e.getKey()).getPath(), e.getValue());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("tower_k", towerK);
        tag.putDouble("coil_k", coilK);
        tag.putDouble("tower_buf", towerBuf);
        tag.putDouble("coil_buf", coilBuf);
        tag.putDouble("tower_sp_k", towerSpK);
        tag.putDouble("coil_sp_k", coilSpK);
        tag.putInt("tower_heat", towerHeat);
        tag.putInt("opening", opening);
        if (distill != null) tag.putString("distill", distill.toString());
        tag.putInt("distill_progress", distillProgress);
        if (crack != null) tag.putString("crack", crack.toString());
        tag.putInt("crack_progress", crackProgress);
        if (polymer != null) tag.putString("polymer", polymer.toString());
        tag.putInt("polymer_progress", polymerProgress);
        quality.save(tag);
        if (polymerLot != null) polymerLot.save(tag);
        if (!monomerErrors.isEmpty()) {
            var errors = new CompoundTag();
            monomerErrors.forEach((fluid, error) -> errors.putDouble(BuiltInRegistries.FLUID.getKey(fluid).toString(), error));
            tag.put("monomer_errors", errors);
        }
        tag.putDouble("crack_temp_sum", crackTempSum);
        CompoundTag t = new CompoundTag();
        for (var e : tanks.entrySet()) t.putLong(BuiltInRegistries.FLUID.getKey(e.getKey()).toString(), e.getValue());
        tag.put("tanks", t);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        towerK = tag.contains("tower_k") ? tag.getDouble("tower_k") : ThermalModel.AMBIENT_K;
        coilK = tag.contains("coil_k") ? tag.getDouble("coil_k") : ThermalModel.AMBIENT_K;
        towerBuf = tag.getDouble("tower_buf");
        coilBuf = tag.getDouble("coil_buf");
        towerSpK = tag.contains("tower_sp_k") ? tag.getDouble("tower_sp_k") : towerHeater.target();
        coilSpK = tag.contains("coil_sp_k") ? tag.getDouble("coil_sp_k") : coilHeater.target();
        towerHeat = tag.contains("tower_heat") ? tag.getInt("tower_heat") : -1;
        opening = tag.contains("opening") ? tag.getInt("opening") : -1;
        distill = tag.contains("distill") ? ResourceLocation.tryParse(tag.getString("distill")) : null;
        distillProgress = tag.getInt("distill_progress");
        crack = tag.contains("crack") ? ResourceLocation.tryParse(tag.getString("crack")) : null;
        crackProgress = tag.getInt("crack_progress");
        polymer = tag.contains("polymer") ? ResourceLocation.tryParse(tag.getString("polymer")) : null;
        polymerProgress = tag.getInt("polymer_progress");
        quality.load(tag);
        polymerLot = polymer == null ? null : ProductionLot.load(tag);
        monomerErrors.clear();
        var errors = tag.getCompound("monomer_errors");
        crackTempSum = tag.getDouble("crack_temp_sum");
        tanks.clear();
        CompoundTag t = tag.getCompound("tanks");
        for (String k : t.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(k);
            if (id != null && BuiltInRegistries.FLUID.containsKey(id)) {
                Fluid f = BuiltInRegistries.FLUID.get(id);
                tanks.put(f, t.getLong(k));
                double error = errors.getDouble(k);
                if (error > 0 && Double.isFinite(error)) monomerErrors.put(f, error);
            }
        }
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("tower_sp_k", towerSpK);
        tag.putDouble("coil_sp_k", coilSpK);
        tag.putInt("tower_heat", towerHeat);
        tag.putInt("opening", opening);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("tower_sp_k")) writeControl("TOWER_SP", Temperature.toCelsius(Temperature.ofKelvin(tag.getDouble("tower_sp_k"))));
        if (tag.contains("coil_sp_k")) writeControl("COIL_SP", Temperature.toCelsius(Temperature.ofKelvin(tag.getDouble("coil_sp_k"))));
        if (tag.contains("tower_heat")) writeControl("TOWER_HEAT", tag.getInt("tower_heat"));
        if (tag.contains("opening")) setValveOpening(tag.getInt("opening"));
    }
}

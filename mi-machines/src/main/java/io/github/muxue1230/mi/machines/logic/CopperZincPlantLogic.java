package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 铜锌冶炼厂 {@code mi:copper_zinc_plant}（设施规格 3.3）：冶炼炉、制酸塔、电解槽合在一座模块化设施里。
 * <ol>
 *   <li>冶炼炉（结构头部，燃煤）：做 {@code mi:copper_smelter} 配方，一次一批。电解要用的中间品（粗铜阳极板、锌焙砂）
 *       留在厂内料仓，炉渣等其他产物出料；烟气二氧化硫进厂内气柜；</li>
 *   <li>制酸塔（头部的催化床槽，可选）：气柜里的二氧化硫 + 进料口的压缩空气做 {@code mi:acid_plant} 配方，硫酸进厂内酸罐，
 *       罐满（{@value #ACID_CAP} mB）后多出的硫酸出料。没装催化床时二氧化硫直接从流体副产口排出；</li>
 *   <li>电解槽（每段一个，1–8）：各自独立做 {@code mi:electrolysis} 配方，原料先用料仓和酸罐里的，不够再从进料口取。</li>
 * </ol>
 * 中间品不进出端口，所以一座厂从精矿直接出高纯铜 / 锌；料仓或气柜满了冶炼炉就停下等。
 * <p>
 * 冶炼炉有炉温：配方写了温度窗口（例如钠化焙烧 800–850 °C）时，炉子先升 / 降到窗口中点（每 tick {@value #FURNACE_RATE} °C），
 * 不在窗口里不计进度；没写温度的配方（铜冶炼、锌焙烧）不受炉温限制。空闲时炉子慢慢冷却。
 */
public final class CopperZincPlantLogic implements StructureLogic, io.github.muxue1230.mi.machines.control.ControlWritable {
    public static final ResourceLocation TYPE = MiConstants.id("copper_zinc_plant");
    static final ResourceLocation SMELT = MiConstants.id("copper_smelter");
    static final ResourceLocation ACID = MiConstants.id("acid_plant");
    static final ResourceLocation CELL = MiConstants.id("electrolysis");
    static final int ITEM_CAP = 64;
    static final long GAS_CAP = 4000;
    static final long ACID_CAP = 1000;
    public static final ReasonCode BUFFER_FULL = ReasonCode.of("buffer_full");
    static final double FURNACE_RATE = 15;
    static final double FURNACE_COOL = 2;
    static final double AMBIENT_C = 20;

    /** 一道工段：当前配方 + 进度（tick）。 */
    static final class Unit {
        @Nullable ResourceLocation recipe;
        int progress;
        boolean done;
        @Nullable ProductionLot lot;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (recipe != null) t.putString("recipe", recipe.toString());
            t.putInt("progress", progress);
            t.putBoolean("done", done);
            if (lot != null) lot.save(t);
            return t;
        }

        void load(CompoundTag t) {
            recipe = t.contains("recipe") ? ResourceLocation.tryParse(t.getString("recipe")) : null;
            progress = t.getInt("progress");
            done = t.getBoolean("done");
            lot = recipe == null ? null : ProductionLot.load(t);
        }
    }

    private final Unit furnace = new Unit();
    private final Unit tower = new Unit();
    private final List<Unit> cells = new ArrayList<>();
    /** 厂内料仓（中间品）与流体罐（二氧化硫、硫酸）。 */
    private final Map<Item, Integer> bin = new LinkedHashMap<>();
    // The original count stays authoritative. Untagged old stock and grade 8 need no extra storage.
    private final Map<Item, int[]> binGrades = new LinkedHashMap<>();
    private final ProductionQuality furnaceQuality = new ProductionQuality();
    private final ProductionQuality cellQuality = new ProductionQuality();
    private final Map<Fluid, Long> tanks = new LinkedHashMap<>();
    private int working;
    /** 冶炼炉炉温 °C。 */
    private double furnaceC = AMBIENT_C;
    /** 炉温设定值 °C（< 0 自动跟踪配方窗口中点，否则跟踪设定值）。 */
    private double furnaceSp = -1;
    /** 炉温加热执行量（-1 默认控制器，0..100 手动按比例加热）。 */
    private double manualHeat;

    public CopperZincPlantLogic(CompoundTag p) {
        this.manualHeat = io.github.muxue1230.mi.core.config.MiServerConfig.defaultControllerOff() ? 0 : -1;
    }

    @Override
    public boolean writeControl(String field, double value) {
        switch (field) {
            case "SP" -> furnaceSp = value < 0 ? -1 : Math.clamp(value, AMBIENT_C, 1500.0);
            case "HEAT" -> manualHeat = value < 0 ? -1 : Math.clamp(value, 0.0, 100.0);
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public int tickInterval() {
        return 10;
    }

    // ---------------- 料源：厂内优先，再取进料口 ----------------

    private int countItem(ProcessRecipe.ItemInput in, PortSet ports) {
        int n = 0;
        for (var e : bin.entrySet()) if (in.ingredient().test(new ItemStack(e.getKey()))) n += e.getValue();
        return n + ports.countItems(in.ingredient());
    }

    private void store(ItemStack stock) {
        bin.merge(stock.getItem(), stock.getCount(), Integer::sum);
        int band = MiDataComponents.workmanship(stock);
        if (band < 8) binGrades.computeIfAbsent(stock.getItem(), k -> new int[8])[band] += stock.getCount();
    }

    private void sampleBin(Item item, int amount, @Nullable ProductionLot lot) {
        // Drain lower grades first. Removing MI-P must still retire any outstanding grade counts.
        var grades = binGrades.get(item);
        if (grades != null) {
            for (int i = 0; i < 8 && amount > 0; i++) {
                int n = Math.min(grades[i], amount);
                if (n <= 0) continue;
                if (lot != null) {
                    var stock = new ItemStack(item);
                    stock.set(MiDataComponents.WORKMANSHIP.get(), i);
                    lot.sample(stock, n);
                }
                grades[i] -= n;
                amount -= n;
            }
            if (java.util.Arrays.stream(grades).sum() == 0) binGrades.remove(item);
        }
        if (lot != null && amount > 0) lot.sample(new ItemStack(item), amount);
    }

    private void takeItem(ProcessRecipe.ItemInput in, PortSet ports, @Nullable ProductionLot lot) {
        int left = in.count();
        for (var it = bin.entrySet().iterator(); it.hasNext() && left > 0; ) {
            var e = it.next();
            if (!in.ingredient().test(new ItemStack(e.getKey()))) continue;
            int take = Math.min(left, e.getValue());
            sampleBin(e.getKey(), take, lot);
            left -= take;
            if (e.getValue() == take) it.remove();
            else e.setValue(e.getValue() - take);
        }
        if (left > 0) ports.extractItems(in.ingredient(), left, lot);
    }

    private long countFluid(ProcessRecipe.FluidInput in, PortSet ports) {
        long own = 0;
        if (in.acceptsPurity(TemperedFluid.DEFAULT_PURITY)) {
            for (var e : tanks.entrySet()) {
                if (in.matches(e.getKey())) own += e.getValue();
            }
        }
        return own + ports.countFluid(in);
    }

    private void takeFluid(ProcessRecipe.FluidInput in, PortSet ports, @Nullable ProductionLot lot) {
        long left = in.amount();
        if (in.acceptsPurity(TemperedFluid.DEFAULT_PURITY)) {
            for (Fluid f : List.copyOf(tanks.keySet())) {
                if (left <= 0) break;
                if (!in.matches(f)) continue;
                long have = tanks.getOrDefault(f, 0L);
                long take = Math.min(have, left);
                if (take > 0) {
                    if (lot != null) lot.sample(new TemperedFluid(f, take, Temperature.AMBIENT));
                    if (have == take) tanks.remove(f);
                    else tanks.put(f, have - take);
                    left -= take;
                }
            }
        }
        if (left > 0) ports.extractFluid(in, left, lot);
    }

    private boolean available(ProcessRecipe r, PortSet ports) {
        for (ProcessRecipe.ItemInput in : r.itemInputs()) if (countItem(in, ports) < in.count()) return false;
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) if (countFluid(in, ports) < in.amount()) return false;
        return true;
    }

    private void consume(ProcessRecipe r, PortSet ports, @Nullable ProductionLot lot) {
        for (ProcessRecipe.ItemInput in : r.itemInputs()) if (in.consumed()) takeItem(in, ports, lot);
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) takeFluid(in, ports, lot);
    }

    private static boolean capsOk(ProcessRecipe r, StructureContext ctx) {
        for (var e : r.conditions().capabilities().entrySet()) {
            if (ctx.capabilities().getOrZero(StructureCapability.byId(e.getKey())) < e.getValue()) return false;
        }
        return true;
    }

    private static long power(ProcessRecipe r) {
        long w = 0;
        for (ProcessRecipe.EnergyUse u : r.energy()) w += u.power();
        return w;
    }

    private List<RecipeHolder<ProcessRecipe>> recipes(RecipeManager rm, ResourceLocation process) {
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

    /** 电解槽要用的物品（留在厂内料仓）。 */
    private boolean cellInput(ItemStack s, List<RecipeHolder<ProcessRecipe>> cellRecipes) {
        if (cells.isEmpty()) return false;
        for (RecipeHolder<ProcessRecipe> h : cellRecipes) {
            for (ProcessRecipe.ItemInput in : h.value().itemInputs()) if (in.ingredient().test(s)) return true;
        }
        return false;
    }

    // ---------------- 主循环 ----------------

    @Override
    public void tick(StructureContext ctx, int dt) {
        RecipeManager rm = ctx.level().getRecipeManager();
        PortSet ports = PortSet.of(ctx);
        RandomSource random = ctx.level().getRandom();
        int n = Math.max(1, ctx.segmentCount());
        while (cells.size() < n) cells.add(new Unit());
        while (cells.size() > n) cells.removeLast();
        List<RecipeHolder<ProcessRecipe>> cellRecipes = recipes(rm, CELL);
        boolean acidTower = ctx.capabilities().getOrZero(StructureCapability.catalyst(MiConstants.id("vanadium_pentoxide"))) > 0;
        ReasonCode[] why = {null};
        working = 0;
        boolean active = false;

        // 1. 冶炼炉（手动模式按执行量升降温；自动模式空闲时冷却）
        if (manualHeat >= 0) {
            furnaceC = Math.clamp(furnaceC - FURNACE_COOL * dt + FURNACE_RATE * (manualHeat / 100.0) * dt, AMBIENT_C, 1500.0);
        } else if (furnace.recipe == null) {
            furnaceC = Math.max(AMBIENT_C, furnaceC - FURNACE_COOL * dt);
        }
        active |= runUnit(furnace, recipes(rm, SMELT), ctx, ports, dt, why, (r, p) -> {
            List<ItemStack> keep = new ArrayList<>(), main = new ArrayList<>(), by = new ArrayList<>();
            ProductionLot.items(furnace.lot, r, 1, random, main, by);
            furnaceQuality.grade(furnace.lot, main);
            for (var products : List.of(main, by)) {
                products.removeIf(s -> {
                    if (!cellInput(s, cellRecipes)) return false;
                    keep.add(s);
                    return true;
                });
            }
            var projected = new LinkedHashMap<>(bin);
            for (ItemStack s : keep) if (projected.merge(s.getItem(), s.getCount(), Integer::sum) > ITEM_CAP) return BUFFER_FULL;
            List<TemperedFluid> gasOut = new ArrayList<>();
            for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
                if (acidTower && tanks.getOrDefault(o.fluid(), 0L) + o.amount() <= GAS_CAP) continue;
                gasOut.add(new TemperedFluid(o.fluid(), o.amount(), o.temperature()));
            }
            if (!p.outputsFit(main, by) || !PortSet.fluidsFit(p.fluidTargets(true), gasOut)) {
                return acidTower ? BUFFER_FULL : ReasonCode.OUTPUT_FULL;
            }
            for (ItemStack s : keep) store(s);
            for (ItemStack s : main) PortSet.insertItem(p.itemTargets(false), s);
            for (ItemStack s : by) PortSet.insertItem(p.itemTargets(true), s);
            for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
                if (gasOut.stream().noneMatch(f -> f.fluid() == o.fluid())) tanks.merge(o.fluid(), o.amount(), Long::sum);
            }
            for (TemperedFluid f : gasOut) PortSet.insertFluid(p.fluidTargets(true), f);
            return null;
        });

        // 2. 制酸塔：只吃厂内气柜里的二氧化硫（外来的二氧化硫也可以从进料口补）
        if (acidTower) {
            active |= runUnit(tower, recipes(rm, ACID), ctx, ports, dt, why, (r, p) -> {
                List<TemperedFluid> out = new ArrayList<>();
                for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
                    long room = Math.max(0, ACID_CAP - tanks.getOrDefault(o.fluid(), 0L));
                    if (o.amount() > room) out.add(new TemperedFluid(o.fluid(), o.amount() - room, o.temperature()));
                }
                if (!PortSet.fluidsFit(p.fluidTargets(false), out)) return ReasonCode.OUTPUT_FULL;
                for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
                    long room = Math.max(0, ACID_CAP - tanks.getOrDefault(o.fluid(), 0L));
                    if (room > 0) tanks.merge(o.fluid(), Math.min(room, o.amount()), Long::sum);
                }
                for (TemperedFluid f : out) PortSet.insertFluid(p.fluidTargets(false), f);
                return null;
            });
        }

        // 3. 电解槽：各槽独立
        for (Unit cell : cells) {
            active |= runUnit(cell, cellRecipes, ctx, ports, dt, why, (r, p) -> {
                List<ItemStack> main = new ArrayList<>(), by = new ArrayList<>();
                ProductionLot.items(cell.lot, r, 1, random, main, by);
                cellQuality.grade(cell.lot, main);
                List<TemperedFluid> fMain = new ArrayList<>(), fBy = new ArrayList<>();
                for (ProcessRecipe.FluidOutput o : r.fluidOutputs()) {
                    (o.byproduct() ? fBy : fMain).add(new TemperedFluid(o.fluid(), o.amount(), o.temperature(), o.pressure(),
                            r.fluidPurity(o)));
                }
                List<TemperedFluid> fAll = new ArrayList<>(fMain);
                fAll.addAll(fBy);
                boolean shared = p.fluidTargets(true) == p.fluidTargets(false);
                if (!p.outputsFit(main, by)
                        || (shared ? !PortSet.fluidsFit(p.fluidTargets(false), fAll)
                        : !PortSet.fluidsFit(p.fluidTargets(false), fMain) || !PortSet.fluidsFit(p.fluidTargets(true), fBy))) {
                    return ReasonCode.OUTPUT_FULL;
                }
                for (ItemStack s : main) PortSet.insertItem(p.itemTargets(false), s);
                for (ItemStack s : by) PortSet.insertItem(p.itemTargets(true), s);
                for (TemperedFluid f : fMain) PortSet.insertFluid(p.fluidTargets(false), f);
                for (TemperedFluid f : fBy) PortSet.insertFluid(p.fluidTargets(true), f);
                return null;
            });
        }

        ports.autoPush();
        ctx.markDirty();
        if (active) {
            ctx.running();
            ctx.setActive(true);
        } else {
            boolean holding = furnace.recipe != null || tower.recipe != null || cells.stream().anyMatch(c -> c.recipe != null)
                    || !bin.isEmpty();
            if (why[0] != null && holding) ctx.blocked(why[0]);
            else ctx.idle();
            ctx.setActive(false);
        }
    }

    interface Emit {
        /** @return 放不下的原因；null 表示已出料 */
        @Nullable ReasonCode emit(ProcessRecipe r, PortSet ports);
    }

    /** 推进一道工段：空闲就找配方开工，在做就耗能推进，做完就出料。@return 本次是否在加工 */
    private boolean runUnit(Unit u, List<RecipeHolder<ProcessRecipe>> recipes, StructureContext ctx, PortSet ports, int dt,
                            ReasonCode[] why, Emit emit) {
        RecipeManager rm = ctx.level().getRecipeManager();
        ProcessRecipe r = byId(rm, u.recipe);
        if (u.recipe != null && r == null) {
            u.recipe = null;
            u.lot = null;
            u.progress = 0;
            u.done = false;
        }
        if (r == null) {
            for (RecipeHolder<ProcessRecipe> h : recipes) {
                if (!capsOk(h.value(), ctx) || !available(h.value(), ports)) continue;
                u.lot = u == tower ? null : ProductionLot.begin(h.value().process());
                consume(h.value(), ports, u.lot);
                u.recipe = h.id();
                u.progress = 0;
                u.done = false;
                r = h.value();
                break;
            }
            if (r == null) return false;
        }
        if (!u.done && u == furnace) {
            ReasonCode gate = furnaceGate(r, dt);
            if (gate != null) {
                if (why[0] == null) why[0] = gate;
                return false;
            }
        }
        if (!u.done) {
            int ticks = ports.affordableTicks(io.github.muxue1230.mi.api.energy.EnergyMedium.ELECTRIC, power(r), dt);
            if (ticks <= 0) {
                if (why[0] == null) why[0] = ReasonCode.NO_ENERGY;
                return false;
            }
            long need = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(power(r), ticks, 20);
            if (need > 0) ports.drawEnergy(io.github.muxue1230.mi.api.energy.EnergyMedium.ELECTRIC, need);
            if (u.lot != null) u.lot.observe(Math.min(ticks, r.duration() - u.progress), 1, 1, 0,
                    Temperature.ofCelsius(u == furnace ? furnaceC : AMBIENT_C), 0, 0, r.conditions());
            u.progress += ticks;
            working++;
            if (u.progress >= r.duration()) u.done = true;
            else return true;
        }
        ReasonCode fail = emit.emit(r, ports);
        if (fail != null) {
            if (why[0] == null) why[0] = fail;
            return false;
        }
        (u == furnace ? furnaceQuality : cellQuality).commit(u.lot);
        u.lot = null;
        u.recipe = null;
        u.progress = 0;
        u.done = false;
        return true;
    }

    /** 炉温调到配方的温度窗口；在窗口里返回 null，否则返回原因（炉温也随之移动一步）。 */
    private @Nullable ReasonCode furnaceGate(ProcessRecipe r, int dt) {
        var c = r.conditions();
        if (c.minTemperature().isEmpty() && c.maxTemperature().isEmpty()) return null;
        // 配方条件存的是 0.1 K（Temperature 的内部单位），炉温按 °C 算
        double lo = c.minTemperature().map(io.github.muxue1230.mi.api.unit.Temperature::toCelsius).orElse(-273.0);
        double hi = c.maxTemperature().map(io.github.muxue1230.mi.api.unit.Temperature::toCelsius).orElse(1e9);
        if (manualHeat < 0) {
            double target = furnaceSp >= 0 ? furnaceSp
                    : c.minTemperature().isPresent() && c.maxTemperature().isPresent() ? (lo + hi) / 2
                    : c.minTemperature().isPresent() ? lo + 25 : hi - 25;
            double step = FURNACE_RATE * dt;
            furnaceC = furnaceC < target ? Math.min(target, furnaceC + step) : Math.max(target, furnaceC - step);
        }
        if (furnaceC < lo) return ReasonCode.TEMPERATURE_LOW;
        if (furnaceC > hi) return ReasonCode.OVERHEAT;
        return null;
    }

    public double furnaceTemperature() {
        return furnaceC;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("temperature", Math.round(furnaceC));
        sink.put("sp", furnaceSp < 0 ? -1 : Math.round(furnaceSp));
        sink.put("heat", manualHeat < 0 ? -1 : Math.round(manualHeat));
        sink.put("auto", manualHeat < 0 ? 1 : 0);
        sink.put("cells", cells.size());
        sink.put("working", working);
        furnaceQuality.data(sink, "smelter_");
        cellQuality.data(sink);
        for (var e : bin.entrySet()) sink.put("bin." + BuiltInRegistries.ITEM.getKey(e.getKey()).getPath(), e.getValue());
        for (var e : tanks.entrySet()) sink.put("tank." + BuiltInRegistries.FLUID.getKey(e.getKey()).getPath(), e.getValue());
    }

    public int binCount(Item item) {
        return bin.getOrDefault(item, 0);
    }

    public long tankAmount(Fluid fluid) {
        return tanks.getOrDefault(fluid, 0L);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        var smelting = furnace.save();
        furnaceQuality.save(smelting);
        tag.put("furnace", smelting);
        cellQuality.save(tag);
        tag.put("tower", tower.save());
        ListTag c = new ListTag();
        for (Unit u : cells) c.add(u.save());
        tag.put("cells", c);
        CompoundTag b = new CompoundTag();
        for (var e : bin.entrySet()) b.putInt(BuiltInRegistries.ITEM.getKey(e.getKey()).toString(), e.getValue());
        tag.put("bin", b);
        if (!binGrades.isEmpty()) {
            var grades = new CompoundTag();
            binGrades.forEach((item, counts) -> grades.putIntArray(BuiltInRegistries.ITEM.getKey(item).toString(), counts.clone()));
            tag.put("bin_grades", grades);
        }
        CompoundTag t = new CompoundTag();
        for (var e : tanks.entrySet()) t.putLong(BuiltInRegistries.FLUID.getKey(e.getKey()).toString(), e.getValue());
        tag.put("tanks", t);
        tag.putDouble("furnace_c", furnaceC);
        tag.putDouble("furnace_sp", furnaceSp);
        tag.putDouble("manual_heat", manualHeat);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        furnace.load(tag.getCompound("furnace"));
        furnaceQuality.load(tag.getCompound("furnace"));
        cellQuality.load(tag);
        furnaceC = tag.contains("furnace_c") ? tag.getDouble("furnace_c") : AMBIENT_C;
        furnaceSp = tag.contains("furnace_sp") ? tag.getDouble("furnace_sp") : -1;
        manualHeat = tag.contains("manual_heat") ? tag.getDouble("manual_heat") : -1;
        tower.load(tag.getCompound("tower"));
        cells.clear();
        for (Tag t : tag.getList("cells", Tag.TAG_COMPOUND)) {
            Unit u = new Unit();
            u.load((CompoundTag) t);
            cells.add(u);
        }
        bin.clear();
        CompoundTag b = tag.getCompound("bin");
        for (String k : b.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(k);
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) bin.put(BuiltInRegistries.ITEM.get(id), b.getInt(k));
        }
        binGrades.clear();
        var grades = tag.getCompound("bin_grades");
        bin.forEach((item, count) -> {
            int[] saved = grades.getIntArray(BuiltInRegistries.ITEM.getKey(item).toString());
            if (saved.length == 8 && java.util.Arrays.stream(saved).allMatch(n -> n >= 0 && n <= ITEM_CAP)
                    && java.util.Arrays.stream(saved).sum() <= count) binGrades.put(item, saved.clone());
        });
        tanks.clear();
        CompoundTag t = tag.getCompound("tanks");
        for (String k : t.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(k);
            if (id != null && BuiltInRegistries.FLUID.containsKey(id)) tanks.put(BuiltInRegistries.FLUID.get(id), t.getLong(k));
        }
    }
}

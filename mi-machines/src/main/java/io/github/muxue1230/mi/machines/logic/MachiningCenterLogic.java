package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 机加工中心 {@code mi:machining_center}（设施规格 4.2）：工位槽里的每台机床是一个工位，
 * 零件按配方的有序工序在机床之间流转（{@link JobShop}），多台同种机床并行。
 * 每台在加工的机床耗电 {@code station_power}（缺省 6 kW）；刀具按完成的零件数磨损。
 */
public final class MachiningCenterLogic implements StructureLogic, io.github.muxue1230.mi.api.machine.WearView.Provider,
        io.github.muxue1230.mi.api.machine.MaintenanceTarget {
    public static final ResourceLocation TYPE = MiConstants.id("machining_center");
    static final List<String> MACHINES = List.of("turning", "milling", "drilling", "grinding");

    private final ResourceLocation process;
    private final long stationPower;
    private final List<WearPart> wear = new ArrayList<>();
    private final MaintenanceSession maint = new MaintenanceSession();
    static final long CUTTING_FLUID_PER_PIECE = 50;
    private final ProductionQuality quality = new ProductionQuality();
    private boolean lastCooled;
    private double wearCarry;
    private final JobShop<RecipeHolder<ProcessRecipe>> shop = new JobShop<>();
    private final Map<ResourceLocation, List<JobShop.Op>> opsCache = new HashMap<>();
    private @Nullable CompoundTag pending;

    public MachiningCenterLogic(CompoundTag p) {
        ResourceLocation proc = ResourceLocation.tryParse(p.getString("process"));
        process = proc != null ? proc : MiConstants.id("machining_center");
        stationPower = p.contains("station_power") ? p.getLong("station_power") : 6000;
        for (net.minecraft.nbt.Tag t : p.getList("wear", net.minecraft.nbt.Tag.TAG_COMPOUND)) wear.add(WearPart.parse((CompoundTag) t));
    }

    @Override
    public int tickInterval() {
        return 5;
    }

    public JobShop<RecipeHolder<ProcessRecipe>> shop() {
        return shop;
    }

    private void resize(StructureContext ctx) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String m : MACHINES) {
            long n = ctx.capabilities().getOrZero(StructureCapability.operation(MiConstants.id(m)));
            if (n > 0) counts.put(m, (int) n);
        }
        shop.resize(counts);
    }

    private List<JobShop.Op> ops(RecipeHolder<ProcessRecipe> h) {
        return opsCache.computeIfAbsent(h.id(), k -> {
            List<JobShop.Op> out = new ArrayList<>();
            for (ProcessRecipe.Operation o : h.value().operations()) out.add(new JobShop.Op(o.operation().getPath(), o.duration()));
            return out;
        });
    }

    private List<RecipeHolder<ProcessRecipe>> recipes(RecipeManager rm) {
        List<RecipeHolder<ProcessRecipe>> out = new ArrayList<>();
        for (RecipeHolder<ProcessRecipe> h : rm.getAllRecipesFor(MiProcess.TYPE.get())) {
            if (h.value().process().equals(process) && !h.value().operations().isEmpty()) out.add(h);
        }
        out.sort(java.util.Comparator.comparingInt((RecipeHolder<ProcessRecipe> h) -> -h.value().priority())
                .thenComparing(h -> h.id().toString()));
        return out;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            if (maint.tick(ctx, dt, this::completeMaintenance)) return;
        }
        for (WearPart w : wear) {
            if (w.state().isWornOut()) {
                ctx.fault(ReasonCode.WORN_OUT);
                ctx.setActive(false);
                return;
            }
        }
        resize(ctx);
        RecipeManager rm = ctx.level().getRecipeManager();
        if (pending != null) {
            shop.load(pending, id -> {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null) return null;
                for (RecipeHolder<ProcessRecipe> h : recipes(rm)) if (h.id().equals(rl)) return h;
                return null;
            });
            pending = null;
        }
        if (shop.stations() == 0) {
            ctx.blocked(ReasonCode.MISSING_MODULE);
            ctx.setActive(false);
            return;
        }
        PortSet ports = PortSet.of(ctx);
        ReasonCode[] why = {ReasonCode.MISSING_INPUT};
        long before = shop.completed();
        var coolant = io.github.muxue1230.mi.machines.MiFluids.CUTTING_FLUID.get();
        int[] inspected = {0}, wet = {0};
        boolean changed = shop.tick(new JobShop.Env<>() {
            private @Nullable ProductionLot staged;

            @Override
            public @Nullable ProductionLot openedLot() { return staged; }

            @Override
            public void advance(RecipeHolder<ProcessRecipe> recipe, @Nullable ProductionLot lot, int ticks) {
                if (lot != null) lot.measure(ticks, 1, 1, ProductionLot.wear(wear),
                        lot.state().getBoolean("cooled") ? 1 : 0);
            }

            @Override
            public @Nullable RecipeHolder<ProcessRecipe> start(String firstOp) {
                for (RecipeHolder<ProcessRecipe> h : recipes(rm)) {
                    List<JobShop.Op> o = ops(h);
                    if (!o.getFirst().type().equals(firstOp) || !canDo(o)) continue;
                    boolean ok = true;
                    for (ProcessRecipe.ItemInput in : h.value().itemInputs()) {
                        if (ports.countItems(in.ingredient()) < in.count()) ok = false;
                    }
                    if (!ok) continue;
                    staged = ProductionLot.begin(process);
                    for (var in : h.value().itemInputs()) {
                        if (in.consumed()) ports.extractItems(in.ingredient(), in.count(), staged);
                    }
                    // Reserve coolant once per admitted piece. Later arrivals cannot cool a finished cut.
                    if (staged != null && ports.countFluid(coolant, t -> true) >= CUTTING_FLUID_PER_PIECE) {
                        ports.extractFluid(coolant, CUTTING_FLUID_PER_PIECE, t -> true);
                        staged.state().putBoolean("cooled", true);
                    }
                    return h;
                }
                return null;
            }

            private boolean canDo(List<JobShop.Op> o) {
                for (JobShop.Op op : o) {
                    if (ctx.capabilities().getOrZero(StructureCapability.operation(MiConstants.id(op.type()))) <= 0) return false;
                }
                return true;
            }

            @Override
            public List<JobShop.Op> ops(RecipeHolder<ProcessRecipe> r) {
                return MachiningCenterLogic.this.ops(r);
            }

            @Override
            public boolean emit(RecipeHolder<ProcessRecipe> r) {
                return emit(r, null);
            }

            @Override
            public boolean emit(RecipeHolder<ProcessRecipe> r, @Nullable ProductionLot lot) {
                List<ItemStack> main = new ArrayList<>();
                List<ItemStack> by = new ArrayList<>();
                ProductionLot.items(lot, r.value(), 1, ctx.level().getRandom(), main, by);
                quality.grade(lot, main);
                if (!ports.outputsFit(main, by)) {
                    why[0] = ReasonCode.OUTPUT_FULL;
                    return false;
                }
                for (ItemStack s : main) PortSet.insertItem(ports.itemTargets(false), s);
                for (ItemStack s : by) PortSet.insertItem(ports.itemTargets(true), s);
                quality.commit(lot);
                if (lot != null) {
                    inspected[0]++;
                    if (lot.state().getBoolean("cooled")) wet[0]++;
                }
                return true;
            }

            @Override
            public boolean power(int working, int dt) {
                long need = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(io.github.muxue1230.mi.api.unit.FixedMath.mul(stationPower, working), dt, 20);
                if (ports.storedEnergy(EnergyMedium.ELECTRIC) < need) {
                    why[0] = ReasonCode.NO_ENERGY;
                    return false;
                }
                ports.drawEnergy(EnergyMedium.ELECTRIC, need);
                return true;
            }
        }, dt);
        long made = shop.completed() - before;
        if (made > 0) {
            // 切削液（可选）：每件 50 mB，刀具寿命 ×2
            long legacy = made - inspected[0];
            long need = CUTTING_FLUID_PER_PIECE * legacy;
            long cooled = wet[0];
            if (need > 0 && ports.countFluid(coolant, t -> true) >= need) {
                ports.extractFluid(coolant, need, t -> true);
                cooled += legacy;
            }
            lastCooled = cooled == made;
            // 磨损只能加速不能减速：用切削液时按半件计，零头攒着
            double units = made - cooled * .5 + wearCarry;
            long whole = (long) Math.floor(units);
            wearCarry = units - whole;
            if (whole > 0) for (WearPart w : wear) if (w.perBatch()) w.state().apply(whole, 1.0);
        }
        ports.autoPush();
        if (changed) ctx.markDirty();
        if (shop.working() > 0) {
            ctx.running();
            ctx.setActive(true);
        } else {
            if (shop.pieces() > 0) ctx.blocked(why[0]);
            else ctx.idle();
            ctx.setActive(false);
        }
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        if (!wear.isEmpty()) {
            maint.updateSpares(ctx, this);
            maint.tick(ctx, dt, this::completeMaintenance);
        }
    }

    private void completeMaintenance(MaintenanceSession.Completed done) {
        for (WearPart w : wear) if (w.name().equalsIgnoreCase(done.part())) w.state().repair(done.lifeFactor());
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
        if (!w.swap().hot() && shop.working() > 0) return "running";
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
        maint.start(ctx, w.name(), w.swap().seconds(), w.swap().hot(), w.lifeFor(taken), ItemStack.EMPTY, w.swap().scrapStack());
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        for (WearPart w : wear) {
            double life = w.lifeFor(stack);
            if (life < 0 || w.state().damage() == 0) continue;
            String deny = canStartMaintenance(ctx, w.name());
            if (deny != null) {
                player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
                return true;
            }
            if (!player.getAbilities().instabuild) {
                if (stack.getCount() < w.replaceCount()) {
                    player.displayClientMessage(Component.translatable("mi.wear.need_items", w.replaceCount(), stack.getHoverName()), true);
                    return true;
                }
                stack.shrink(w.replaceCount());
            }
            maint.start(ctx, w.name(), w.swap().seconds(), w.swap().hot(), life, ItemStack.EMPTY, w.swap().scrapStack());
            player.displayClientMessage(Component.translatable("mi.wear.replaced", Component.translatable("mi.datapoint." + w.name())), true);
            return true;
        }
        return false;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("stations", shop.stations());
        sink.put("working", shop.working());
        sink.put("pieces", shop.pieces());
        sink.put("rack", shop.rackSize());
        sink.put("produced", shop.completed());
        for (WearPart w : wear) w.state().writeDataPoints(sink);
        if (!wear.isEmpty()) maint.writeDataPoints(sink, maintenanceParts());
        sink.put("cutting_fluid", lastCooled);
        quality.data(sink);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("shop", pending != null ? pending : shop.save(h -> h.id().toString()));
        CompoundTag w = new CompoundTag();
        for (WearPart part : wear) part.state().save(w);
        tag.put("wear", w);
        maint.save(tag, registries);
        quality.save(tag);
        tag.putDouble("wear_carry", wearCarry);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        pending = tag.getCompound("shop");
        CompoundTag w = tag.getCompound("wear");
        for (WearPart part : wear) part.state().load(w);
        maint.load(tag, registries);
        quality.load(tag);
        wearCarry = Math.clamp(tag.getDouble("wear_carry"), 0, .5);
    }

    @Override
    public List<io.github.muxue1230.mi.core.machine.WearState> wearParts() {
        List<io.github.muxue1230.mi.core.machine.WearState> out = new ArrayList<>();
        for (WearPart w : wear) out.add(w.state());
        return out;
    }
}

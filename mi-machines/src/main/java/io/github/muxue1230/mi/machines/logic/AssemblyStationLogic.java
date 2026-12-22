package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.machines.line.LinkPortBlockEntity;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 组合式装配线的一个工位 {@code mi:assembly_station}（设施规格 4.3）。
 * <p>
 * 每个工位是一座独立的小结构，工具模块槽决定它会做哪种工序：装配机器人（紧固）、焊接单元（焊接）、检测台（检测）。
 * 工位之间靠连接口面对面相邻传递工件（出口贴下一个工位的入口），玩家自己决定排几个工位、什么顺序。
 * <ul>
 *   <li>没有入口连接口的工位是线头：从自己的物品进料口取基件开新工件；</li>
 *   <li>工件到了一个工位：下一道工序正好是这个工位的工具，就从本工位进料口取这道的零件、做一道（功率和时长按配方计算）；
 *       否则直接往下传。每个工位每件只做一道，所以满线时每道工序的时间出一件；</li>
 *   <li>工序做完的工件遇到带物品出料口的工位就出成品；传到线尾还没做完就停住，报「装配线缺工位」。</li>
 * </ul>
 */
public final class AssemblyStationLogic implements StructureLogic {
    public static final ResourceLocation TYPE = MiConstants.id("assembly_station");
    public static final ReasonCode LINE_INCOMPLETE = ReasonCode.of("line_incomplete");
    static final List<String> TOOLS = List.of("fastening", "soldering", "testing");

    private final long power;
    private final ProductionQuality quality = new ProductionQuality();
    private @Nullable ProductionLot lot;
    private @Nullable ResourceLocation recipe;
    private int step;
    private int progress;
    private boolean partTaken;
    /** 这件工件已经在本工位做过一道。 */
    private boolean worked;
    private long produced;

    public AssemblyStationLogic(CompoundTag p) {
        power = p.contains("power") ? p.getLong("power") : 4000;
    }

    @Override
    public int tickInterval() {
        return 5;
    }

    public boolean holding() {
        return recipe != null;
    }

    public long produced() {
        return produced;
    }

    private @Nullable String tool(StructureContext ctx) {
        for (String t : TOOLS) {
            if (ctx.capabilities().getOrZero(StructureCapability.operation(MiConstants.id(t))) > 0) return t;
        }
        return null;
    }

    private static @Nullable ProcessRecipe byId(RecipeManager rm, ResourceLocation id) {
        return rm.byKey(id).map(h -> h.value() instanceof ProcessRecipe pr ? pr : null).orElse(null);
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        RecipeManager rm = ctx.level().getRecipeManager();
        PortSet ports = PortSet.of(ctx);
        boolean head = ctx.ports().stream().noneMatch(p -> p.role() == PortRole.LINK_IN);
        ProcessRecipe r = recipe == null ? null : byId(rm, recipe);
        if (recipe != null && r == null) clear(); // 配方被数据包删掉了
        if (r == null && head) {
            for (RecipeHolder<ProcessRecipe> h : AssemblyRecipes.line(rm)) {
                if (h.value().operations().isEmpty()) continue;
                ProcessRecipe.ItemInput base = h.value().itemInputs().getFirst();
                if (ports.countItems(base.ingredient()) < base.count()) continue;
                // 不消耗的输入（例如复印时的技术资料原件）只要在设施里
                boolean kept = true;
                for (ProcessRecipe.ItemInput in : h.value().itemInputs()) {
                    if (!in.consumed() && ports.countItems(in.ingredient()) < in.count()) kept = false;
                }
                if (!kept) continue;
                lot = ProductionLot.begin(AssemblyRecipes.PROCESS);
                ports.extractItems(base.ingredient(), base.count(), lot);
                recipe = h.id();
                r = h.value();
                step = 0;
                progress = 0;
                partTaken = false;
                worked = false;
                ctx.markDirty();
                break;
            }
        }
        if (r == null) {
            ctx.idle();
            ctx.setActive(false);
            ports.autoPush();
            return;
        }
        List<ProcessRecipe.Operation> ops = r.operations();
        String tool = tool(ctx);
        if (!worked && step < ops.size() && ops.get(step).operation().getPath().equals(tool)) {
            ProcessRecipe.Operation op = ops.get(step);
            if (!partTaken) {
                if (op.part().isPresent()) {
                    ProcessRecipe.ItemInput part = op.part().get();
                    if (ports.countItems(part.ingredient()) < part.count()) {
                        ctx.blocked(ReasonCode.MISSING_INPUT);
                        ctx.setActive(false);
                        return;
                    }
                    ports.extractItems(part.ingredient(), part.count(), lot);
                }
                partTaken = true;
                ctx.markDirty();
            }
            // 每个工位按同一配方计价。高速工序 64 刻，末次调度只取剩余 4 刻的电。
            long watts = power;
            for (ProcessRecipe.EnergyUse use : r.energy()) {
                if (use.medium().equals(EnergyMedium.ELECTRIC)) {
                    watts = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(power, use.power(), 4000);
                    break;
                }
            }
            int ticks = ports.affordableTicks(EnergyMedium.ELECTRIC, watts, Math.min(dt, op.duration() - progress));
            if (ticks <= 0) {
                ctx.blocked(ReasonCode.NO_ENERGY);
                ctx.setActive(false);
                return;
            }
            ports.drawEnergy(EnergyMedium.ELECTRIC, io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(watts, ticks, 20));
            if (lot != null) lot.measure(ticks, 1, 1, 0, 1);
            progress += ticks;
            if (progress >= op.duration()) {
                step++;
                progress = 0;
                partTaken = false;
                worked = true;
            }
            ctx.markDirty();
            ctx.running();
            ctx.setActive(true);
            return;
        }
        // 本工位做不了（或刚做完一道）：做完的出成品，否则往下传
        if (step >= ops.size() && !ports.itemTargets(false).isEmpty()) {
            ItemStack out = quality.single(lot, AssemblyRecipes.result(r));
            if (PortSet.itemsFit(ports.itemTargets(false), List.of(out))) {
                PortSet.insertItem(ports.itemTargets(false), out);
                quality.commit(lot);
                produced += out.getCount();
                clear();
                ctx.markDirty();
                ctx.running();
                ports.autoPush();
                return;
            }
            if (lot != null) ctx.markDirty();
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            ctx.setActive(false);
            return;
        }
        if (handOff(ctx)) {
            clear();
            ctx.markDirty();
            ctx.running();
            return;
        }
        boolean hasNext = ctx.ports().stream().anyMatch(p -> p.role() == PortRole.LINK_OUT);
        ctx.blocked(hasNext ? ReasonCode.OUTPUT_FULL : LINE_INCOMPLETE);
        ctx.setActive(false);
    }

    private void clear() {
        recipe = null;
        lot = null;
        step = 0;
        progress = 0;
        partTaken = false;
        worked = false;
    }

    /** 把工件交给出口连接口对面的下一个工位。 */
    private boolean handOff(StructureContext ctx) {
        StructureWorld world = StructureWorlds.getIfPresent(ctx.level());
        if (world == null) return false;
        StructureInstance self = world.structureAt(ctx.controllerPos());
        for (PortInfo p : ctx.ports()) {
            if (p.role() != PortRole.LINK_OUT) continue;
            for (Direction d : Direction.values()) {
                BlockPos n = p.pos().relative(d);
                if (!(ctx.level().getBlockEntity(n) instanceof LinkPortBlockEntity link) || link.role() != PortRole.LINK_IN) continue;
                StructureInstance other = world.structureAt(n);
                if (other == null || other == self || !(other.controller().logic() instanceof AssemblyStationLogic next)) continue;
                if (next.accept(recipe, step)) {
                    next.lot = lot;
                    other.controller().setChanged();
                    world.wake(n);
                    return true;
                }
            }
        }
        return false;
    }

    boolean accept(ResourceLocation r, int atStep) {
        if (recipe != null) return false;
        recipe = r;
        step = atStep;
        progress = 0;
        partTaken = false;
        worked = false;
        return true;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        if (recipe != null) {
            sink.put("recipe", recipe.toString());
            sink.put("step", step);
        }
        sink.put("produced", produced);
        quality.data(sink);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        if (recipe != null) {
            tag.putString("recipe", recipe.toString());
            tag.putInt("step", step);
            tag.putInt("progress", progress);
            tag.putBoolean("part_taken", partTaken);
            tag.putBoolean("worked", worked);
        }
        tag.putLong("produced", produced);
        quality.save(tag);
        if (lot != null) lot.save(tag);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        recipe = tag.contains("recipe") ? ResourceLocation.tryParse(tag.getString("recipe")) : null;
        step = tag.getInt("step");
        progress = tag.getInt("progress");
        partTaken = tag.getBoolean("part_taken");
        worked = tag.getBoolean("worked");
        produced = tag.getLong("produced");
        quality.load(tag);
        lot = recipe == null ? null : ProductionLot.load(tag);
    }
}

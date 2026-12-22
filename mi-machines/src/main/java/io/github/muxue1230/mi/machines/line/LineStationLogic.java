package io.github.muxue1230.mi.machines.line;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiLine;
import io.github.muxue1230.mi.machines.logic.ProductionLot;
import io.github.muxue1230.mi.machines.logic.ProductionQuality;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.platform.FluidHandle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 连铸轧制线的一个站 {@code mi:line_station}（设施规格 4.1）。四种站：
 * <ul>
 *   <li>caster 连铸机：144 mB 金属液 + 冷却水 + LV 8 kW → 1 坯，每秒 1 块；</li>
 *   <li>stand 轧机机架：装一种轧辊（手持轧辊右键控制器），每秒过一块坯，20 kW（机械 ≥ 120 rpm 或 MV 电）；</li>
 *   <li>shear 飞剪 / coiler 卷取机：按坯经过的轧辊组合出成品，放进物品出料口。</li>
 * </ul>
 * 站与站之间靠连接口面对面相邻传递工件（出口 link_out 贴下一站的入口 link_in）。
 * 下游没空时上游就停着，所以任一机架停转，整线自然停下，连铸机不再取液。
 * <p>
 * 产品规则：不过轧机 → 1 锭；1 架平辊 → 1 板；2 架平辊 → 2 板；3 架孔型辊 → 2 棒；
 * 4 架孔型辊 + 卷取机 → 4 线；2 架穿孔辊 → 1 管；其他组合 → 1 废料（可回电弧炉）。
 */
public final class LineStationLogic implements StructureLogic, io.github.muxue1230.mi.api.machine.WearView.Provider,
        io.github.muxue1230.mi.api.machine.MaintenanceTarget, io.github.muxue1230.mi.machines.control.ControlWritable {
    private static final int ROLL_SWAP_SECONDS = 30;
    private final io.github.muxue1230.mi.machines.logic.MaintenanceSession maint = new io.github.muxue1230.mi.machines.logic.MaintenanceSession();
    /** PLC 写 .roll := 1/2/3（平/孔/穿）触发的待执行换型请求，0 表示无。 */
    private int pendingRollSwitch;
    public static final ResourceLocation TYPE = MiConstants.id("line_station");
    public static final ReasonCode NO_ROLL = ReasonCode.of("no_roll");
    public static final ReasonCode LINE_BLOCKED = ReasonCode.of("line_blocked");
    /** 连在一起的站不符合任何产线定义的顺序规则（如飞剪接在轧机前面）。 */
    public static final ReasonCode LINE_INVALID = ReasonCode.of("line_invalid");
    /** 可以连铸的金属。 */
    private static final Set<String> CASTABLE = Set.of("steel", "aluminum", "copper", "brass", "stainless_steel", "alloy_steel");

    enum Kind { CASTER, STAND, SHEAR, COILER }

    /** 产线上的工件：材料 + 经过各种轧辊的次数。 */
    record Workpiece(ResourceLocation material, int flat, int groove, int pierce) {
        Workpiece pass(String roll) {
            return switch (roll) {
                case "flat" -> new Workpiece(material, flat + 1, groove, pierce);
                case "groove" -> new Workpiece(material, flat, groove + 1, pierce);
                case "piercing" -> new Workpiece(material, flat, groove, pierce + 1);
                default -> this;
            };
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("material", material.toString());
            t.putInt("flat", flat);
            t.putInt("groove", groove);
            t.putInt("pierce", pierce);
            return t;
        }

        static @Nullable Workpiece load(CompoundTag t) {
            ResourceLocation m = ResourceLocation.tryParse(t.getString("material"));
            return m == null ? null : new Workpiece(m, t.getInt("flat"), t.getInt("groove"), t.getInt("pierce"));
        }
    }

    private final Kind kind;
    private final long casterPower;
    private final long standPower;
    private final long waterPerBillet;
    private final double minRpm;

    private @Nullable Workpiece piece;
    private static final ResourceLocation PROCESS = MiConstants.id("rolling_line");
    private final ProductionQuality quality = new ProductionQuality();
    private @Nullable ProductionLot lot;
    private double driveRatio;
    /** 机架：当前工件是否已经轧过。 */
    private boolean rolled;
    /** 机架装的轧辊：flat / groove / piercing，空串 = 没装。 */
    private String roll = "";
    /** 装着的轧辊（带耐久），磨损记在这个物品上，换下来的辊保留磨损。 */
    private ItemStack rollStack = ItemStack.EMPTY;
    private int produced;

    public LineStationLogic(CompoundTag p) {
        this.kind = switch (p.getString("station")) {
            case "caster" -> Kind.CASTER;
            case "shear" -> Kind.SHEAR;
            case "coiler" -> Kind.COILER;
            default -> Kind.STAND;
        };
        this.casterPower = p.contains("caster_power") ? p.getLong("caster_power") : 8_000;
        this.standPower = p.contains("stand_power") ? p.getLong("stand_power") : 20_000;
        this.waterPerBillet = p.contains("water_per_billet") ? p.getLong("water_per_billet") : 50;
        this.minRpm = p.contains("min_rpm") ? p.getDouble("min_rpm") : 120;
    }

    @Override
    public int tickInterval() {
        return 20; // 节拍 1 s
    }

    public String roll() {
        return roll;
    }

    public int produced() {
        return produced;
    }

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (kind == Kind.STAND) {
            maint.updateSpares(ctx, this);
            if (pendingRollSwitch > 0) {
                int sw = pendingRollSwitch;
                pendingRollSwitch = 0;
                ResourceLocation pref = rollTypeId(sw);
                if (pref != null) requestMaintenance(ctx, "roll", pref);
            }
            if (maint.tick(ctx, dt, this::completeRollSwap)) return;
        }
        ServerLevel level = ctx.level();
        switch (kind) {
            case CASTER -> cast(ctx, level);
            case STAND -> rollPass(ctx, level);
            case SHEAR, COILER -> finish(ctx, level);
        }
        if (piece != null && kind != Kind.SHEAR && kind != Kind.COILER && (kind != Kind.STAND || rolled)) {
            if (handOff(ctx, level)) {
                piece = null;
                lot = null;
                rolled = false;
            } else {
                ctx.blocked(LINE_BLOCKED);
            }
        }
        ctx.setActive(piece != null);
        ctx.markDirty();
    }

    // ---------------- 各站 ----------------

    private void cast(StructureContext ctx, ServerLevel level) {
        if (piece != null) return;
        // 头站按产线定义检查整条线的顺序：接了下游却不符合任何定义就不开浇
        StructureWorld world = StructureWorlds.getIfPresent(level);
        StructureInstance self = world == null ? null : world.structureAt(ctx.controllerPos());
        if (self != null) {
            var line = io.github.muxue1230.mi.multiblock.composite.CompositeInstance.solve(world, self);
            if (line.members().size() > 1 && !line.valid()) {
                ctx.blocked(LINE_INVALID);
                return;
            }
        }
        List<FluidPortBlockEntity> in = fluidInputs(ctx, level);
        ResourceLocation material = null;
        Fluid metal = null;
        for (FluidPortBlockEntity p : in) {
            ResourceLocation m = materialOf(p.tank().fluid());
            if (m != null && p.tank().amount() >= 144) {
                material = m;
                metal = p.tank().fluid();
                break;
            }
        }
        if (material == null) {
            ctx.idle();
            return;
        }
        long water = 0;
        for (FluidPortBlockEntity p : in) if (p.tank().fluid() == Fluids.WATER) water += p.tank().amount();
        if (water < waterPerBillet) {
            ctx.blocked(ReasonCode.MISSING_INPUT);
            return;
        }
        if (!drawEnergy(ctx, level, casterPower, false)) {
            ctx.blocked(ReasonCode.NO_ENERGY);
            return;
        }
        lot = ProductionLot.begin(PROCESS);
        drain(in, metal, 144, lot);
        drain(in, Fluids.WATER, waterPerBillet, null);
        piece = new Workpiece(material, 0, 0, 0);
        produced++;
        ctx.running();
    }

    private void rollPass(StructureContext ctx, ServerLevel level) {
        if (piece == null || rolled) {
            if (piece == null) ctx.idle();
            return;
        }
        if (roll.isEmpty()) {
            ctx.blocked(NO_ROLL);
            return;
        }
        if (!drawEnergy(ctx, level, standPower, true)) {
            ctx.blocked(ReasonCode.NO_ENERGY);
            return;
        }
        if (lot != null) {
            double damage = rollStack.getDamageValue() / (double) Math.max(1, rollStack.getMaxDamage());
            double condition = (1 - damage) * MiDataComponents.serviceFactor(MiDataComponents.workmanship(rollStack));
            lot.measure(1, driveRatio, 1, 1 - condition, 1);
        }
        piece = piece.pass(roll);
        rolled = true;
        produced++;
        // 轧辊磨损：耐久用尽时辊报废，机架停在「缺轧辊」，整线随之暂停
        if (!rollStack.isEmpty()) {
            rollStack.setDamageValue(rollStack.getDamageValue() + 1);
            if (rollStack.getDamageValue() >= rollStack.getMaxDamage()) {
                rollStack = ItemStack.EMPTY;
                roll = "";
                var port = io.github.muxue1230.mi.machines.logic.MaintenanceSession.findPort(ctx);
                if (port != null) port.putScrap(new ItemStack(io.github.muxue1230.mi.machines.MiItems.WORN_ROLL.get()));
                level.playSound(null, ctx.controllerPos(), net.minecraft.sounds.SoundEvents.ITEM_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.8f);
            }
            ctx.markDirty();
        }
        ctx.running();
    }

    private void finish(StructureContext ctx, ServerLevel level) {
        if (piece == null) {
            ctx.idle();
            return;
        }
        ItemStack product = quality.single(lot, product(piece, kind == Kind.COILER));
        List<ItemPortBlockEntity> out = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            if (p.role() == PortRole.OUTPUT && level.getBlockEntity(p.pos()) instanceof ItemPortBlockEntity ip) out.add(ip);
        }
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(level, ctx.controllerPos());
        ItemPortBlockEntity inner = fs != null ? fs.itemOut() : null;
        if (inner != null) out.add(inner);
        ItemStack rest = product.copy();
        for (ItemPortBlockEntity p : out) rest = p.insertInternal(rest, true);
        if (!rest.isEmpty()) {
            ctx.blocked(ReasonCode.OUTPUT_FULL);
            return;
        }
        rest = product;
        for (ItemPortBlockEntity p : out) rest = p.insertInternal(rest, false);
        for (ItemPortBlockEntity p : out) if (p != inner) p.autoPush();
        quality.commit(lot);
        lot = null;
        piece = null;
        produced++;
        ctx.running();
    }

    /** 成品：材料形态 + 数量。 */
    record Product(String form, int count) {}

    /** 按经过的轧辊组合决定成品（纯函数，便于单元测试）。 */
    static Product rule(Workpiece w, boolean coiler) {
        if (w.flat == 0 && w.groove == 0 && w.pierce == 0) return new Product("ingot", 1);
        if (w.groove == 0 && w.pierce == 0 && (w.flat == 1 || w.flat == 2)) return new Product("plate", w.flat);
        if (w.flat == 0 && w.pierce == 0 && w.groove == 3) return new Product("rod", 2);
        if (w.flat == 0 && w.pierce == 0 && w.groove == 4 && coiler) return new Product("wire", 4);
        if (w.flat == 0 && w.groove == 0 && w.pierce == 2) return new Product("pipe", 1);
        return new Product("scrap", 1);
    }

    static ItemStack product(Workpiece w, boolean coiler) {
        Product p = rule(w, coiler);
        Optional<Item> item = MiMaterials.item(w.material, MiConstants.id(p.form()));
        return item.map(i -> new ItemStack(i, p.count())).orElse(ItemStack.EMPTY);
    }

    // ---------------- 产线连接 ----------------

    /** 把工件交给出口连接口对面的下一站。 */
    private boolean handOff(StructureContext ctx, ServerLevel level) {
        StructureWorld world = StructureWorlds.getIfPresent(level);
        if (world == null) return false;
        StructureInstance self = world.structureAt(ctx.controllerPos());
        for (PortInfo p : ctx.ports()) {
            if (p.role() != PortRole.LINK_OUT) continue;
            for (Direction d : Direction.values()) {
                BlockPos n = p.pos().relative(d);
                if (!(level.getBlockEntity(n) instanceof LinkPortBlockEntity link) || link.role() != PortRole.LINK_IN) continue;
                StructureInstance other = world.structureAt(n);
                if (other == null || other == self || !(other.controller().logic() instanceof LineStationLogic next)) continue;
                if (next.accept(piece)) {
                    next.lot = lot;
                    other.controller().setChanged();
                    world.wake(n);
                    return true;
                }
            }
        }
        return false;
    }

    /** 上游交来工件：手上空着才收。 */
    boolean accept(@Nullable Workpiece w) {
        if (w == null || piece != null || kind == Kind.CASTER) return false;
        piece = w;
        rolled = false;
        return true;
    }

    // ---------------- 工具 ----------------

    private static List<FluidPortBlockEntity> fluidInputs(StructureContext ctx, ServerLevel level) {
        List<FluidPortBlockEntity> in = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            if (p.role() == PortRole.INPUT && level.getBlockEntity(p.pos()) instanceof FluidPortBlockEntity fp) in.add(fp);
        }
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(level, ctx.controllerPos());
        if (fs != null) in.addAll(fs.fluidIn());
        return in;
    }

    private static void drain(List<FluidPortBlockEntity> ports, Fluid fluid, long amount, @Nullable ProductionLot lot) {
        long left = amount;
        for (FluidPortBlockEntity p : ports) {
            if (left <= 0) break;
            if (p.tank().fluid() == fluid) {
                var drained = p.tank().drain(fluid, left, false);
                if (lot != null) lot.sample(drained);
                left -= drained.amount();
            }
        }
    }

    /** 一个节拍（1 s）的能量：电，或（允许时）转速够的机械能。 */
    private boolean drawEnergy(StructureContext ctx, ServerLevel level, long joules, boolean allowShaft) {
        List<EnergyPortBlockEntity> ports = new ArrayList<>();
        for (PortInfo p : ctx.ports()) {
            if (level.getBlockEntity(p.pos()) instanceof EnergyPortBlockEntity ep && !ep.isProducer()) ports.add(ep);
        }
        for (EnergyPortBlockEntity p : ports) {
            boolean shaft = p.medium().equals(EnergyMedium.MECHANICAL);
            if (shaft && allowShaft) p.setLoadTorque(joules / io.github.muxue1230.mi.machines.power.EnergyEndpoint.radPerSecond(120));
            if (shaft && (!allowShaft || p.rpm() < 120)) continue;
            if (p.buffer().stored() >= joules) {
                driveRatio = shaft ? p.rpm() / Math.max(1, minRpm) : 1;
                p.draw(joules);
                return true;
            }
        }
        return false;
    }

    private static @Nullable ResourceLocation materialOf(Fluid fluid) {
        for (Map.Entry<ResourceLocation, Map<ResourceLocation, FluidHandle>> e : MiMaterials.fluids().entrySet()) {
            if (!CASTABLE.contains(e.getKey().getPath())) continue;
            for (FluidHandle h : e.getValue().values()) if (h.get() == fluid) return e.getKey();
        }
        return null;
    }

    // ---------------- 交互与存档 ----------------

    /** 拆除时装着的轧辊（连同磨损）还给玩家。 */
    @Override
    public void onDismantled(StructureContext ctx, io.github.muxue1230.mi.api.multiblock.DropSink drops) {
        if (!rollStack.isEmpty()) drops.item(rollStack);
        rollStack = ItemStack.EMPTY;
        roll = "";
    }

    @Override
    public void tickWhenStopped(StructureContext ctx, int dt) {
        if (kind != Kind.STAND) return;
        maint.updateSpares(ctx, this);
        if (pendingRollSwitch > 0) {
            int sw = pendingRollSwitch;
            pendingRollSwitch = 0;
            ResourceLocation pref = rollTypeId(sw);
            if (pref != null) requestMaintenance(ctx, "roll", pref);
        }
        maint.tick(ctx, dt, this::completeRollSwap);
    }

    private void completeRollSwap(io.github.muxue1230.mi.machines.logic.MaintenanceSession.Completed done) {
        if (!done.newStack().isEmpty()) {
            String type = rollTypeOf(done.newStack());
            if (type != null) {
                roll = type;
                rollStack = done.newStack().copyWithCount(1);
            }
        }
    }

    private static @Nullable String rollTypeOf(ItemStack stack) {
        if (stack.is(MiLine.FLAT_ROLL.get())) return "flat";
        if (stack.is(MiLine.GROOVE_ROLL.get())) return "groove";
        if (stack.is(MiLine.PIERCING_ROLL.get())) return "piercing";
        return null;
    }

    private static @Nullable ResourceLocation rollTypeId(int code) {
        Item item = switch (code) {
            case 1 -> MiLine.FLAT_ROLL.get();
            case 2 -> MiLine.GROOVE_ROLL.get();
            case 3 -> MiLine.PIERCING_ROLL.get();
            default -> null;
        };
        return item == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
    }

    private static int rollCode(String type) {
        return switch (type) {
            case "flat" -> 1;
            case "groove" -> 2;
            case "piercing" -> 3;
            default -> 0;
        };
    }

    @Override
    public boolean writeControl(String field, double value) {
        if (kind == Kind.STAND && "ROLL".equals(field)) {
            int code = (int) Math.round(value);
            if (code >= 1 && code <= 3) {
                pendingRollSwitch = code;
                return true;
            }
        }
        return false;
    }

    @Override
    public List<? extends io.github.muxue1230.mi.api.machine.WearView> wearParts() {
        if (kind != Kind.STAND) return List.of();
        return List.of(new io.github.muxue1230.mi.api.machine.WearView() {
            @Override public String name() { return "roll"; }
            @Override public long capacity() { return rollStack.isEmpty() ? 1 : Math.max(1, rollStack.getMaxDamage()); }
            @Override public long damage() { return rollStack.isEmpty() ? 1 : rollStack.getDamageValue(); }
            @Override public int swapSeconds() { return ROLL_SWAP_SECONDS; }
        });
    }

    @Override
    public List<String> maintenanceParts() {
        return kind == Kind.STAND ? List.of("roll") : List.of();
    }

    @Override
    public boolean acceptsSpare(String part, ItemStack stack) {
        return kind == Kind.STAND && "roll".equalsIgnoreCase(part) && rollTypeOf(stack) != null;
    }

    @Override
    public int spareCount(StructureContext ctx, String part) {
        return kind == Kind.STAND && "roll".equalsIgnoreCase(part) ? 1 : 0;
    }

    @Override
    public @Nullable String canStartMaintenance(StructureContext ctx, String part) {
        if (kind != Kind.STAND || !"roll".equalsIgnoreCase(part)) return "unknown_part";
        if (maint.isSwapping()) return "swapping";
        if (piece != null) return "running";
        return null;
    }

    @Override
    public int requestMaintenance(StructureContext ctx, String part, @Nullable ResourceLocation preferredItem) {
        if (canStartMaintenance(ctx, part) != null) {
            maint.markStatus(STATUS_REJECTED);
            return STATUS_REJECTED;
        }
        var port = io.github.muxue1230.mi.machines.logic.MaintenanceSession.findPort(ctx);
        if (port == null) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        Item pref = preferredItem == null ? null
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(preferredItem)
                .filter(i -> i != net.minecraft.world.item.Items.AIR).orElse(null);
        ItemStack taken = port.consumeSpares(s -> acceptsSpare("roll", s), 1, pref);
        if (taken.isEmpty()) {
            maint.markStatus(STATUS_MISSING_SPARES);
            return STATUS_MISSING_SPARES;
        }
        ItemStack oldOut = rollStack.isEmpty() ? ItemStack.EMPTY
                : (rollStack.getDamageValue() >= rollStack.getMaxDamage()
                ? new ItemStack(io.github.muxue1230.mi.machines.MiItems.WORN_ROLL.get())
                : rollStack.copy());
        rollStack = ItemStack.EMPTY;
        roll = "";
        maint.start(ctx, "roll", ROLL_SWAP_SECONDS, false, 1.0, taken, oldOut);
        maint.updateSpares(ctx, this);
        return STATUS_SWAPPING;
    }

    @Override
    public int maintenanceStatus() {
        return maint.status();
    }

    /** 手持轧辊右键机架控制器：装上（遵守停机与 30 s 换辊规则，旧辊退回维护口或掉落）。 */
    @Override
    public boolean useItem(StructureContext ctx, ItemStack stack, Player player) {
        if (kind != Kind.STAND) return false;
        String type = rollTypeOf(stack);
        if (type == null) return false;
        if (type.equals(roll) && rollStack.getMaxDamage() - rollStack.getDamageValue()
                >= stack.getMaxDamage() - stack.getDamageValue()) return false;
        String deny = canStartMaintenance(ctx, "roll");
        if (deny != null) {
            player.displayClientMessage(Component.translatable("mi.maint.denied." + deny), true);
            return true;
        }
        ItemStack newRoll = stack.copyWithCount(1);
        ItemStack old = rollStack;
        rollStack = ItemStack.EMPTY;
        roll = "";
        if (!player.getAbilities().instabuild) stack.shrink(1);
        maint.start(ctx, "roll", ROLL_SWAP_SECONDS, false, 1.0, newRoll, old);
        player.displayClientMessage(Component.translatable("mi.line.roll_installed", Component.translatable("item.mi." + type + "_roll")), true);
        return true;
    }

    public ItemStack rollStack() {
        return rollStack;
    }

    private static @Nullable Item rollItem(String type) {
        return switch (type) {
            case "flat" -> MiLine.FLAT_ROLL.get();
            case "groove" -> MiLine.GROOVE_ROLL.get();
            case "piercing" -> MiLine.PIERCING_ROLL.get();
            default -> null;
        };
    }

    /** 测试与调试：直接装辊。 */
    public void setRoll(String type) {
        this.roll = type;
        Item item = rollItem(type);
        this.rollStack = item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("station", kind.name().toLowerCase(java.util.Locale.ROOT));
        if (kind == Kind.STAND) {
            sink.put("roll", roll);
            sink.put("roll_code", rollCode(roll));
            double rem = rollStack.isEmpty() ? 0.0 : Math.max(0.0, 1.0 - rollStack.getDamageValue() / (double) Math.max(1, rollStack.getMaxDamage()));
            sink.put("roll.remaining", rem);
            sink.put("roll.worn_out", rollStack.isEmpty());
            sink.put("roll.life_factor", rollStack.isEmpty() ? 1.0 : MiDataComponents.lifeFactor(rollStack));
            if (!rollStack.isEmpty()) sink.put("roll_life", rollStack.getMaxDamage() - rollStack.getDamageValue());
            maint.writeDataPoints(sink, maintenanceParts());
        }
        quality.data(sink);
        sink.put("holding", piece != null);
        sink.put("produced", produced);
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        if (piece != null) tag.put("piece", piece.save());
        quality.save(tag);
        if (lot != null) lot.save(tag);
        tag.putBoolean("rolled", rolled);
        tag.putString("roll", roll);
        if (!rollStack.isEmpty()) tag.put("roll_stack", rollStack.save(registries));
        tag.putInt("produced", produced);
        if (pendingRollSwitch > 0) tag.putInt("pending_roll_switch", pendingRollSwitch);
        maint.save(tag, registries);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        piece = tag.contains("piece") ? Workpiece.load(tag.getCompound("piece")) : null;
        quality.load(tag);
        lot = piece == null ? null : ProductionLot.load(tag);
        rolled = tag.getBoolean("rolled");
        roll = tag.getString("roll");
        rollStack = tag.contains("roll_stack") ? ItemStack.parse(registries, tag.getCompound("roll_stack")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
        // 旧存档：装着辊但没有存物品，补一根全新的
        if (rollStack.isEmpty() && !roll.isEmpty()) {
            Item item = rollItem(roll);
            if (item != null) rollStack = new ItemStack(item);
        }
        produced = tag.getInt("produced");
        pendingRollSwitch = tag.getInt("pending_roll_switch");
        maint.load(tag, registries);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        // 严禁导出 roll_stack 或自动补发轧辊物品；仅导出换型目标序号
        if (pendingRollSwitch > 0) tag.putInt("pending_roll_switch", pendingRollSwitch);
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("pending_roll_switch")) pendingRollSwitch = Math.clamp(tag.getInt("pending_roll_switch"), 0, 3);
    }
}

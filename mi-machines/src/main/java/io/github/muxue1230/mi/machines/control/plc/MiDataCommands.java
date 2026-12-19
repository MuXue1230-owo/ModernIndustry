package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.api.inventory.CommitResult;
import io.github.muxue1230.mi.api.inventory.InventoryView;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.api.plc.PlcApi;
import io.github.muxue1230.mi.api.plc.PlcCall;
import io.github.muxue1230.mi.api.plc.PlcCommand;
import io.github.muxue1230.mi.api.plc.PlcContext;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.RecipeSelectable;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.logic.BatteryBankLogic;
import io.github.muxue1230.mi.machines.transport.FunnelBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static io.github.muxue1230.mi.api.plc.PlcCall.Effect.*;
import static io.github.muxue1230.mi.api.plc.PlcCall.Type.*;

/**
 * 工厂管理的数据接口（主规格 5.5）：订单簿、配方查询、库存查询与预留、设备状态、下发工艺与数量、能源余量。
 * 只给数据和指令，拆单、排序、分配设备都由玩家的 PLC 程序决定。PLC 里用 {@code 结果 := CALL("mi:order_read", INDEX := 0)} 调用，
 * 结果字段见各指令说明（全是数；物品用数字 ID，{@code mi:item_id} 把名字换成 ID）。
 */
public final class MiDataCommands {
    private MiDataCommands() {}

    /** Handles are temporary capabilities of one boot. Never let another controller move the reservation. */
    private record Held(UUID id, ServerLevel level, BlockPos owner, UUID chassis, long boot, BlockPos source, long until) {
        boolean owns(PlcContext ctx) {
            var request = ctx.requestId().orElse(null);
            return ctx.level() == level && ctx.plcPos().equals(owner) && until > ctx.gameTime()
                    && (request == null ? chassis == null : request.chassis().equals(chassis) && request.boot() == boot);
        }
    }

    private static final Map<Integer, Held> RESERVATIONS = new HashMap<>();
    private static int nextHandle = 1;

    private static Held held(PlcContext ctx, int handle) {
        Held reservation = RESERVATIONS.get(handle);
        if (reservation == null || !reservation.owns(ctx)) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.bad_reservation"));
        }
        return reservation;
    }

    public static void register() {
        PlcApi plc = MiApi.plc();
        var events = io.github.muxue1230.mi.platform.MiPlatform.get().events();
        events.onLevelUnload(level -> RESERVATIONS.values().removeIf(r -> r.level == level));
        events.onLevelTickEnd(level -> {
            if (!RESERVATIONS.isEmpty() && level.getGameTime() % 20 == 0) {
                RESERVATIONS.values().removeIf(r -> r.level == level && r.until <= level.getGameTime());
            }
        });
        reg(plc, "order_count", MiDataCommands::orderCount);
        reg(plc, "order_read", MiDataCommands::orderRead);
        reg(plc, "order_deliver", MiDataCommands::orderDeliver);
        reg(plc, "item_id", MiDataCommands::itemId);
        reg(plc, "recipe_query", MiDataCommands::recipeQuery);
        reg(plc, "recipe_input", MiDataCommands::recipeInput);
        reg(plc, "inventory_count", MiDataCommands::inventoryCount);
        reg(plc, "inventory_reserve", MiDataCommands::inventoryReserve);
        reg(plc, "inventory_commit", MiDataCommands::inventoryCommit);
        reg(plc, "inventory_release", MiDataCommands::inventoryRelease);
        reg(plc, "device_status", MiDataCommands::deviceStatus);
        reg(plc, "dispatch", MiDataCommands::dispatch);
        reg(plc, "energy_status", MiDataCommands::energyStatus);
        reg(plc, "maintain", MiDataCommands::maintain);
    }

    static PlcCall schema(String name) {
        return switch (name) {
            case "order_count", "energy_status" -> PlcCall.of(8, READ, Map.of(), Map.of());
            case "order_read" -> PlcCall.of(8, READ, Map.of("INDEX", NUMBER), Map.of());
            case "order_deliver" -> PlcCall.of(8, TRANSACTION, Map.of("ID", NUMBER, "QTY", NUMBER), Map.of());
            case "item_id" -> PlcCall.of(8, READ, Map.of("ITEM", ITEM), Map.of());
            case "recipe_query" -> PlcCall.of(8, READ, Map.of("ITEM", ITEM), Map.of("RECIPE", NUMBER));
            case "recipe_input" -> PlcCall.of(8, READ, Map.of("ITEM", ITEM, "RECIPE", NUMBER, "INPUT", NUMBER), Map.of());
            case "inventory_count" -> PlcCall.of(8, READ, Map.of("DEVICE", TEXT, "ITEM", ITEM), Map.of());
            case "inventory_reserve" -> PlcCall.of(8, TRANSACTION,
                    Map.of("DEVICE", TEXT, "ITEM", ITEM, "QTY", NUMBER), Map.of("TTL", NUMBER));
            case "inventory_commit" -> PlcCall.of(8, TRANSACTION, Map.of("DEVICE", TEXT, "ID", NUMBER), Map.of());
            case "inventory_release" -> PlcCall.of(8, SET, Map.of("ID", NUMBER), Map.of());
            case "device_status" -> PlcCall.of(8, READ, Map.of("DEVICE", TEXT), Map.of());
            case "dispatch" -> PlcCall.of(8, SET, Map.of("DEVICE", TEXT, "RECIPE", NUMBER), Map.of("QTY", NUMBER));
            case "maintain" -> PlcCall.of(8, TRANSACTION, Map.of("DEVICE", TEXT, "PART", TEXT), Map.of("ITEM", ITEM));
            default -> throw new IllegalArgumentException("Unknown built-in PLC call " + name);
        };
    }

    private static void reg(PlcApi plc, String name, BiFunction<PlcContext, CompoundTag, CompoundTag> body) {
        ResourceLocation id = MiConstants.id(name);
        var spec = schema(name);
        plc.registerCall(new PlcCommand() {
            @Override public PlcCall schema() { return spec; }

            @Override
            public ResourceLocation id() {
                return id;
            }

            @Override
            public Status execute(PlcContext ctx, CompoundTag args, CompoundTag out) {
                if (!ctx.spend(1)) return Status.PENDING;
                // 参数名不分大小写
                CompoundTag upper = new CompoundTag();
                for (String k : args.getAllKeys()) upper.put(k.toUpperCase(java.util.Locale.ROOT), args.get(k).copy());
                try {
                    CompoundTag r = body.apply(ctx, upper);
                    if (r == null) return Status.PENDING;
                    out.merge(r);
                    return Status.DONE;
                } catch (IllegalArgumentException e) {
                    out.putString("error", e.getMessage());
                    return Status.FAILED;
                }
            }
        });
    }

    // ---------------- 公共 ----------------

    private static List<DataLabeled> network(PlcContext ctx) {
        List<DataLabeled> out = new ArrayList<>(DataNetwork.collect(ctx.level(), ctx.plcPos()));
        if (ctx.level().getBlockEntity(ctx.plcPos()) instanceof DataLabeled self) out.add(0, self);
        return out;
    }

    private static DataLabeled device(PlcContext ctx, CompoundTag args) {
        String name = args.getString("DEVICE");
        if (name.isEmpty()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.need_device"));
        // WorldIo resolves each alias exactly once. A duplicate label cannot authorize either target.
        DataLabeled found = null;
        for (DataLabeled d : network(ctx)) {
            if (!d.label().equals(name)) continue;
            if (found != null) throw new IllegalArgumentException("DUPLICATE_DEVICE " + name);
            found = d;
        }
        if (found != null) return found;
        throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_device", name));
    }

    private static PlcBlock.PlcBlockEntity factory(PlcContext ctx) {
        PlcBlock.PlcBlockEntity found = null;
        for (DataLabeled d : network(ctx)) {
            if (!(d instanceof PlcBlock.PlcBlockEntity p) || p.orders() == null) continue;
            if (p.getBlockPos().equals(ctx.plcPos())) return p;
            if (found != null) throw new IllegalArgumentException("MULTIPLE_FACTORIES");
            found = p;
        }
        if (found == null) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_factory"));
        return found;
    }

    /** ITEM 参数：字符串 "mi:steel_ingot" 或数字 ID。 */
    private static Item item(CompoundTag args) {
        if (args.contains("ITEM", net.minecraft.nbt.Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(args.getString("ITEM"));
            Item it = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
            if (it == Items.AIR) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_item", args.getString("ITEM")));
            return it;
        }
        Item it = BuiltInRegistries.ITEM.byId((int) args.getDouble("ITEM"));
        if (it == Items.AIR) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.bad_item_id"));
        return it;
    }

    private static int itemNumber(Item item) {
        return BuiltInRegistries.ITEM.getId(item);
    }

    private static CompoundTag out() {
        CompoundTag t = new CompoundTag();
        t.putDouble("ok", 1);
        return t;
    }

    // ---------------- 订单 ----------------

    /** → COUNT：未完成订单数。 */
    private static CompoundTag orderCount(PlcContext ctx, CompoundTag args) {
        CompoundTag o = out();
        o.putDouble("count", factory(ctx).orders().open().size());
        return o;
    }

    /** INDEX（未完成订单里的序号，按优先级、期限排好）→ ID、ITEM、QTY、DELIVERED、REMAIN、PRIORITY、DEADLINE（剩余秒，-1 不限）。 */
    private static CompoundTag orderRead(PlcContext ctx, CompoundTag args) {
        List<OrderBook.Order> open = factory(ctx).orders().open();
        int i = (int) args.getDouble("INDEX");
        if (i < 0 || i >= open.size()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_order_index", i));
        OrderBook.Order ord = open.get(i);
        CompoundTag o = out();
        o.putDouble("id", ord.id);
        o.putDouble("item", itemNumber(OrderBook.item(ord)));
        o.putDouble("qty", ord.quantity);
        o.putDouble("delivered", ord.delivered);
        o.putDouble("remain", ord.remaining());
        o.putDouble("priority", ord.priority);
        o.putDouble("deadline", ord.deadline == 0 ? -1 : Math.max(0, (ord.deadline - ctx.gameTime()) / 20.0));
        return o;
    }

    /** ID、QTY → 登记交付；→ REMAIN、FINISHED。（DONE 是 CALL 自己的完成位，结果字段不用这个名字） */
    private static CompoundTag orderDeliver(PlcContext ctx, CompoundTag args) {
        var target = factory(ctx);
        OrderBook.Order ord = target.orders().byId((int) args.getDouble("ID"));
        if (ord == null) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_order"));
        int remaining = ord.deliver((int) args.getDouble("QTY"), ctx.requestId().orElse(null));
        target.setChanged();
        CompoundTag o = out();
        o.putDouble("remain", remaining);
        o.putDouble("finished", remaining == 0 ? 1 : 0);
        return o;
    }

    /** ITEM（名字）→ ID。 */
    private static CompoundTag itemId(PlcContext ctx, CompoundTag args) {
        CompoundTag o = out();
        o.putDouble("id", itemNumber(item(args)));
        return o;
    }

    // ---------------- 配方 ----------------

    private static List<RecipeHolder<ProcessRecipe>> producing(ServerLevel level, Item item) {
        List<RecipeHolder<ProcessRecipe>> out = new ArrayList<>();
        for (RecipeHolder<ProcessRecipe> h : level.getRecipeManager().getAllRecipesFor(MiProcess.TYPE.get())) {
            for (ProcessRecipe.ItemOutput s : h.value().itemOutputs()) {
                if (s.stack().is(item)) {
                    out.add(h);
                    break;
                }
            }
        }
        out.sort((a, b) -> a.id().toString().compareTo(b.id().toString()));
        return out;
    }

    /**
     * ITEM [, RECIPE 序号] → COUNT（能产出它的工艺配方数）；给了 RECIPE 时再返回 INPUTS（物品输入种数）、FLUIDS（流体输入种数）、
     * OUTPUT（每批产量）、DURATION（秒）、MIN_TEMP（°C，没有要求为 -1）。
     */
    private static CompoundTag recipeQuery(PlcContext ctx, CompoundTag args) {
        Item item = item(args);
        List<RecipeHolder<ProcessRecipe>> rs = producing(ctx.level(), item);
        if (!ctx.spend(Math.max(1, rs.size() / 16))) return null;
        CompoundTag o = out();
        o.putDouble("count", rs.size());
        if (args.contains("RECIPE")) {
            int i = (int) args.getDouble("RECIPE");
            if (i < 0 || i >= rs.size()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_recipe_index", i));
            ProcessRecipe r = rs.get(i).value();
            o.putDouble("inputs", r.itemInputs().size());
            o.putDouble("fluids", r.fluidInputs().size());
            int n = 0;
            for (ProcessRecipe.ItemOutput s : r.itemOutputs()) if (s.stack().is(item)) n += s.stack().getCount();
            o.putDouble("output", n);
            o.putDouble("duration", r.duration() / 20.0);
            o.putDouble("min_temp", r.conditions().minTemperature().map(t -> (double) t).orElse(-1.0));
        }
        return o;
    }

    /** ITEM、RECIPE、INPUT（物品输入序号）→ ITEM（输入物品的数字 ID，取配料的第一种可选物品）、QTY。查输入的配方就能递归展开配方树。 */
    private static CompoundTag recipeInput(PlcContext ctx, CompoundTag args) {
        List<RecipeHolder<ProcessRecipe>> rs = producing(ctx.level(), item(args));
        int i = (int) args.getDouble("RECIPE"), k = (int) args.getDouble("INPUT");
        if (i < 0 || i >= rs.size()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_recipe_index", i));
        var inputs = rs.get(i).value().itemInputs();
        if (k < 0 || k >= inputs.size()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_input_index", k));
        ItemStack[] options = inputs.get(k).ingredient().getItems();
        CompoundTag o = out();
        o.putDouble("item", options.length == 0 ? 0 : itemNumber(options[0].getItem()));
        o.putDouble("qty", inputs.get(k).count());
        return o;
    }

    // ---------------- 库存 ----------------

    /** 库存位置：库存传感器（读它对着的容器）或物流漏斗（读它背后的容器）。 */
    private record Spot(BlockPos pos, @Nullable Direction side) {}

    private static Spot spot(PlcContext ctx, CompoundTag args) {
        DataLabeled d = device(ctx, args);
        if (d instanceof SensorBlock.SensorBlockEntity s) {
            Direction f = s.getBlockState().getValue(BlockStateProperties.FACING);
            return new Spot(s.getBlockPos().relative(f), f.getOpposite());
        }
        if (d instanceof FunnelBlock.FunnelBlockEntity fu) return new Spot(fu.getBlockPos().relative(fu.facing()), fu.facing().getOpposite());
        throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.not_inventory", d.label()));
    }

    /** DEVICE、ITEM → COUNT、AVAILABLE（扣掉预留）、SLOTS。按扫描的槽位计费。 */
    private static CompoundTag inventoryCount(PlcContext ctx, CompoundTag args) {
        Spot sp = spot(ctx, args);
        InventoryView view = MiApi.inventory().view(ctx.level(), sp.pos(), sp.side());
        if (!ctx.spend(PlcApi.inventoryCost(view.slots()))) return null;
        Item item = item(args);
        CompoundTag o = out();
        o.putDouble("count", view.count(s -> s.is(item)));
        o.putDouble("available", MiApi.inventory().available(ctx.level(), sp.pos(), new ItemStack(item)));
        o.putDouble("slots", view.slots());
        return o;
    }

    /** DEVICE、ITEM、QTY [, TTL 秒，默认 60] → ID（预留句柄）；不够时失败。 */
    private static CompoundTag inventoryReserve(PlcContext ctx, CompoundTag args) {
        Spot sp = spot(ctx, args);
        int ttl = (int) Math.round((args.contains("TTL") ? args.getDouble("TTL") : 60) * 20);
        var r = MiApi.inventory().reserve(ctx.level(), sp.pos(), new ItemStack(item(args)), (int) args.getDouble("QTY"), Math.max(20, ttl));
        if (r.isEmpty()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.not_enough_stock"));
        int h = nextHandle++;
        var owner = ctx.requestId().orElse(null);
        RESERVATIONS.put(h, new Held(r.get().id(), ctx.level(), ctx.plcPos().immutable(),
                owner == null ? null : owner.chassis(), owner == null ? 0 : owner.boot(),
                sp.pos().immutable(), ctx.gameTime() + Math.max(20, ttl)));
        CompoundTag o = out();
        o.putDouble("id", h);
        return o;
    }

    /** DEVICE、ID → 按预留取出物品，掉在容器上方（交给漏斗或机械臂接走）（全有或全无）；→ STATUS（0 成功，1 短缺，2 预留无效）。 */
    private static CompoundTag inventoryCommit(PlcContext ctx, CompoundTag args) {
        var reservation = held(ctx, (int) args.getDouble("ID"));
        Spot sp = spot(ctx, args);
        if (!reservation.source.equals(sp.pos())) throw new IllegalArgumentException("RESERVATION_TARGET_CHANGED");
        CommitResult c = MiApi.inventory().commit(ctx.level(), reservation.id, null);
        CompoundTag o = out();
        o.putDouble("status", switch (c.status()) {
            case COMMITTED -> 0;
            case SHORTAGE -> 1;
            default -> 2;
        });
        if (c.status() != CommitResult.Status.SHORTAGE) RESERVATIONS.remove((int) args.getDouble("ID"));
        if (c.status() == CommitResult.Status.COMMITTED) {
            BlockPos p = sp.pos();
            for (ItemStack s : c.items()) {
                net.minecraft.world.Containers.dropItemStack(ctx.level(), p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, s);
            }
        }
        return o;
    }

    /** ID → 释放预留。 */
    private static CompoundTag inventoryRelease(PlcContext ctx, CompoundTag args) {
        int handle = (int) args.getDouble("ID");
        Held reservation = RESERVATIONS.get(handle);
        boolean owned = reservation != null && reservation.owns(ctx);
        if (owned) RESERVATIONS.remove(handle);
        CompoundTag o = out();
        o.putDouble("released", owned && MiApi.inventory().release(ctx.level(), reservation.id) ? 1 : 0);
        return o;
    }

    // ---------------- 设备 ----------------

    /**
     * DEVICE → STATUS（0 未成型，1 停机，2 空闲，3 运行，4 阻塞，5 故障）、RECIPE（指定的配方序号）、QUOTA（剩余批数，-1 不限）、
     * BATCHES（累计开批数）、POWER（W，有的话）。
     */
    private static CompoundTag deviceStatus(PlcContext ctx, CompoundTag args) {
        DataLabeled d = device(ctx, args);
        if (!(d instanceof ControllerBlockEntity c)) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.not_facility", d.label()));
        CompoundTag o = out();
        int st = c.state() != StructureState.FORMED ? 0 : switch (c.machine().status()) {
            case OFF -> 1;
            case IDLE -> 2;
            case RUNNING -> 3;
            case BLOCKED -> 4;
            case FAULT -> 5;
        };
        o.putDouble("status", st);
        if (c.logic() instanceof RecipeSelectable rs) {
            o.putDouble("recipe", rs.selectedRecipe());
            o.putDouble("quota", rs.quota());
            o.putDouble("batches", rs.batchesDone());
        }
        double power = PlcBlock.PlcBlockEntity.dataPoint(c, "power");
        if (!Double.isNaN(power)) o.putDouble("power", power);
        if (c.logic() instanceof io.github.muxue1230.mi.api.machine.MaintenanceTarget mt) {
            o.putDouble("maint", mt.maintenanceStatus());
        }
        return o;
    }

    /** DEVICE、PART [, ITEM] → 经维护口触发换件。返回 STATUS（1 换件中、2 缺件、3 被拒）与 OK（1/0）。 */
    private static CompoundTag maintain(PlcContext ctx, CompoundTag args) {
        DataLabeled d = device(ctx, args);
        if (!(d instanceof ControllerBlockEntity c) || !(c.logic() instanceof io.github.muxue1230.mi.api.machine.MaintenanceTarget mt)) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.not_facility", d.label()));
        }
        String part = args.getString("PART").trim().toLowerCase(java.util.Locale.ROOT);
        if (part.isEmpty()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.missing_part"));
        ResourceLocation preferred = null;
        if (args.contains("ITEM")) {
            Item it = item(args);
            preferred = BuiltInRegistries.ITEM.getKey(it);
        }
        int status = mt.requestMaintenance(c.context(), part, preferred);
        c.setChanged();
        CompoundTag o = new CompoundTag();
        o.putDouble("ok", status == io.github.muxue1230.mi.api.machine.MaintenanceTarget.STATUS_SWAPPING ? 1 : 0);
        o.putDouble("status", status);
        return o;
    }

    /** DEVICE、RECIPE（序号，0 = 自动）[, QTY 批数，-1 不限] → 指定配方和数量并开机。 */
    private static CompoundTag dispatch(PlcContext ctx, CompoundTag args) {
        DataLabeled d = device(ctx, args);
        if (!(d instanceof ControllerBlockEntity c) || !(c.logic() instanceof RecipeSelectable rs)) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_recipe_select", d.label()));
        }
        rs.selectRecipe((int) Math.max(0, args.getDouble("RECIPE")));
        rs.setQuota(args.contains("QTY") ? (int) args.getDouble("QTY") : -1);
        if (c.machine().status() == MachineStatus.OFF) c.machine().turnOn(ctx.gameTime());
        c.setChanged();
        return out();
    }

    /** → STORED_KJ、CAPACITY_KJ、SOC：数据网络上所有储能站合计。 */
    private static CompoundTag energyStatus(PlcContext ctx, CompoundTag args) {
        double stored = 0, cap = 0;
        for (DataLabeled d : network(ctx)) {
            if (d instanceof ControllerBlockEntity c && c.logic() instanceof BatteryBankLogic) {
                stored += PlcBlock.PlcBlockEntity.dataPoint(c, "stored_kj");
                cap += PlcBlock.PlcBlockEntity.dataPoint(c, "capacity_kj");
            }
        }
        CompoundTag o = out();
        o.putDouble("stored_kj", stored);
        o.putDouble("capacity_kj", cap);
        o.putDouble("soc", cap > 0 ? stored / cap : 0);
        return o;
    }
}

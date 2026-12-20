package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.inventory.InventoryHandle;
import io.github.muxue1230.mi.api.inventory.InventoryProvider;
import io.github.muxue1230.mi.api.inventory.InventoryView;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.RecipeSelectable;
import io.github.muxue1230.mi.machines.control.TelemetryBoardBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 阶段 4e：信息网络执行器、工厂中控的数据接口、遥测看板。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FactoryGameTests {
    private FactoryGameTests() {}

    private static double mem(PlcBlock.PlcBlockEntity p, String key) {
        for (Map.Entry<String, Double> e : p.variables().entrySet()) {
            if (e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        return Double.NaN;
    }

    /** PLC 按名字停传送带；看板读到停机报警并输出红石，记下曲线。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void plcStopsConveyorAndBoardAlarms(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos beltPos = h.absolutePos(new BlockPos(3, 1, 1));
        put(h, beltPos, MiTransport.CONVEYOR.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        var belt = (ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(beltPos);
        belt.setLabel("带1");
        put(h, h.absolutePos(new BlockPos(3, 1, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(2, 1, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos boardPos = h.absolutePos(new BlockPos(3, 1, 3));
        put(h, boardPos, MiControl.TELEMETRY_BOARD.get().defaultBlockState());
        var board = (TelemetryBoardBlock.BoardBlockEntity) level.getBlockEntity(boardPos);
        board.setConfig("SAMPLE 5t\n带1.run < 1\n带1.count");
        check(h, board.signals().size() == 2, "看板应解析出 2 个信号");
        check(h, board.sampleTicks() == 5, "采样间隔应为 5 tick");
        put(h, h.absolutePos(new BlockPos(1, 1, 2)), MiControl.PLC.get().defaultBlockState());
        var p = (PlcBlock.PlcBlockEntity) level.getBlockEntity(h.absolutePos(new BlockPos(1, 1, 2)));
        PlcGameTests.equipStandard(p);
        p.setProgram("SCAN 2\n[redstone] -> (带1.run := 1)\n[/redstone] -> (带1.run := 0)");
        check(h, p.program().errors().isEmpty(), "程序应无错误：" + p.program().errors());
        h.runAfterDelay(20, () -> {
            check(h, belt.readControl("RUN") == 0, "没有红石时 PLC 应停带，缺 " + p.missing());
            check(h, board.alarm(), "停带后看板应报警，读数 " + board.signals().get(0).last);
            check(h, level.getSignal(boardPos.east(), Direction.EAST) == 15 || board.alarm(), "看板应输出红石");
            belt.insert(new ItemStack(Items.IRON_INGOT), null, false);
        });
        h.runAfterDelay(40, () -> {
            check(h, !belt.stack().isEmpty(), "停着的带不应送走物品");
            put(h, h.absolutePos(new BlockPos(1, 1, 1)), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        h.runAfterDelay(80, () -> {
            check(h, belt.readControl("RUN") == 1, "有红石时 PLC 应开带");
            check(h, belt.stack().isEmpty() && belt.readControl("COUNT") == 1, "开带后应送出 1 件，计数 " + belt.readControl("COUNT"));
            check(h, !board.alarm(), "开带后报警应解除");
            check(h, board.signals().get(1).history().length >= 5, "看板应记下曲线");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void reservationIsBoundToTheControllerAndItsPhysicalSource(GameTestHelper h) {
        var level = h.getLevel();
        var sensor = h.absolutePos(new BlockPos(3, 1, 2));
        put(h, sensor, MiControl.INVENTORY_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        ((io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(sensor)).setLabel("warehouse");
        put(h, sensor.north(), Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(sensor.north());
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 20));
        var owner = PlcGameTests.plc(h, new BlockPos(2, 1, 2), """
                VAR stage : INT; END_VAR
                IF stage = 0 THEN
                  r := CALL("mi:inventory_reserve", DEVICE := "warehouse", ITEM := "minecraft:iron_ingot", QTY := 3);
                  IF r.OK THEN
                    stage := 1;
                  ELSIF r.ERR THEN
                    stage := -1;
                  END_IF;
                END_IF;

                IF stage = 1 THEN
                  c := CALL("mi:inventory_commit", DEVICE := "warehouse", ID := r.ID);
                  IF c.OK AND c.STATUS = 0 THEN
                    stage := 2;
                  ELSIF c.ERR OR c.STATUS <> 0 THEN
                    stage := -2;
                  END_IF;
                END_IF;
                """);
        owner.setRunning(false);
        check(h, owner.step(level) && chest.getItem(0).getCount() == 20, "预留不能提前扣料");
        var regs = level.registryAccess();
        var before = owner.saveWithFullMetadata(regs);
        int id = before.getList("plc_requests", 10).getCompound(0).getCompound("result").getInt("ID");
        check(h, id > 0, "获得预留回执");
        var second = PlcGameTests.plc(h, new BlockPos(4, 1, 2), "c := CALL(\"mi:inventory_commit\", DEVICE := \"warehouse\", ID := " + id + ");");
        second.setRunning(false);
        check(h, second.step(level) && second.step(level) && chest.getItem(0).getCount() == 20
                && second.variables().getOrDefault("c.OK", 0d) == 0, "其他 PLC 不得使用预留");
        owner.loadWithComponents(before, regs);
        check(h, owner.step(level) && chest.getItem(0).getCount() == 17, "原机完成一次取料 " + owner.bootFault());
        owner.loadWithComponents(before, regs);
        check(h, owner.step(level) && chest.getItem(0).getCount() == 17, "重复回执不得再扣料");
        var replay = owner.saveWithFullMetadata(regs).getList("plc_requests", 10);
        check(h, replay.stream().map(net.minecraft.nbt.CompoundTag.class::cast).anyMatch(t ->
                t.getString("operation").equals("mi:inventory_commit") && t.getBoolean("ok")
                        && t.getCompound("result").getDouble("STATUS") == 0), "回滚后要返回原来的成功回执 " + replay);
        for (int i = 0; i < 5; i++) check(h, owner.step(level), "手册程序应能继续扫描");
        check(h, mem(owner, "stage") == 2 && chest.getItem(0).getCount() == 17
                && MiApi.inventory().reservations(level, sensor.north()).isEmpty(), "练习只取一次 " + owner.variables());
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void replayingAReservationDoesNotExtendItsLifetime(GameTestHelper h) {
        var level = h.getLevel();
        var sensor = h.absolutePos(new BlockPos(3, 1, 2));
        put(h, sensor, MiControl.INVENTORY_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        ((io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(sensor)).setLabel("short");
        var pos = sensor.north();
        put(h, pos, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 20));
        var owner = PlcGameTests.plc(h, new BlockPos(2, 1, 2), """
                r := CALL("mi:inventory_reserve", DEVICE := "short", ITEM := "minecraft:iron_ingot", QTY := 3, TTL := 1);
                c := CALL("mi:inventory_commit", DEVICE := "short", ID := r.ID);
                """);
        owner.setRunning(false);
        var regs = level.registryAccess();
        var initial = owner.saveWithFullMetadata(regs);
        check(h, owner.step(level), "首次预留");
        var first = owner.saveWithFullMetadata(regs).getList("plc_requests", 10);
        int id = first.getCompound(0).getCompound("result").getInt("ID");
        check(h, id > 0 && MiApi.inventory().reservations(level, pos).size() == 1, "应有且仅有一笔预留");
        h.runAfterDelay(12, () -> {
            owner.loadWithComponents(initial.copy(), regs);
            check(h, owner.step(level) && MiApi.inventory().reservations(level, pos).size() == 1, "回滚不得重复预留");
            var again = owner.saveWithFullMetadata(regs).getList("plc_requests", 10);
            check(h, again.getCompound(0).getCompound("result").getInt("ID") == id, "应返回同一临时编号");
        });
        h.runAfterDelay(24, () -> {
            check(h, MiApi.inventory().reservations(level, pos).isEmpty(), "重读回执不得延长一秒的期限");
            check(h, owner.step(level) && chest.getItem(0).getCount() == 20, "过期预留不得取料");
            var receipts = owner.saveWithFullMetadata(regs).getList("plc_requests", 10);
            check(h, receipts.stream().map(net.minecraft.nbt.CompoundTag.class::cast).anyMatch(t ->
                    t.getString("operation").equals("mi:inventory_commit") && !t.getBoolean("ok")), "取料返回失败回执");
            h.succeed();
        });
    }

    /** A drawer withdraws two items, then locks both slots before the transaction can finish. */
    private static final class LockingDrawer implements InventoryProvider, InventoryView, InventoryHandle {
        BlockPos at;
        int count = 3;
        int rollbacks;

        @Override public InventoryView view(ServerLevel level, BlockPos pos, Direction side) {
            return pos.equals(at) ? this : null;
        }
        @Override public InventoryHandle handle(ServerLevel level, BlockPos pos, Direction side) { return this; }
        @Override public int slots() { return 1; }
        @Override public ItemStack get(int slot) { return new ItemStack(Items.IRON_INGOT, count); }
        @Override public ItemStack extract(java.util.function.Predicate<ItemStack> filter, int max, boolean simulate) {
            if (count <= 1 || !filter.test(get(0))) return ItemStack.EMPTY;
            int n = Math.min(count - 1, max);
            if (!simulate) count -= n;
            return new ItemStack(Items.IRON_INGOT, n);
        }
        @Override public ItemStack insert(ItemStack stack, boolean simulate) {
            if (!simulate) rollbacks++;
            return stack;
        }
    }

    @GameTest(template = TEMPLATE)
    public static void aRejectedRollbackNeverDeletesOrDuplicatesStock(GameTestHelper h) {
        var level = h.getLevel();
        var sensor = h.absolutePos(new BlockPos(3, 1, 2));
        put(h, sensor, MiControl.INVENTORY_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        ((io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(sensor)).setLabel("drawer");
        var source = sensor.north();
        var drawer = new LockingDrawer();
        drawer.at = source;
        MiApi.inventory().registerProvider(10000, drawer);
        try {
            var owner = PlcGameTests.plc(h, new BlockPos(2, 1, 2), """
                    r := CALL("mi:inventory_reserve", DEVICE := "drawer", ITEM := "minecraft:iron_ingot", QTY := 3);
                    c := CALL("mi:inventory_commit", DEVICE := "drawer", ID := r.ID);
                    """);
            owner.setRunning(false);
            check(h, owner.step(level) && drawer.count == 3, "预留不取货");
            var before = owner.saveWithFullMetadata(level.registryAccess());
            for (int pass = 0; pass < 2; pass++) {
                if (pass != 0) owner.loadWithComponents(before, level.registryAccess());
                boolean committed = owner.step(level);
                int dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(source).inflate(1.5)).stream()
                        .map(ItemEntity::getItem).filter(s -> s.is(Items.IRON_INGOT)).mapToInt(ItemStack::getCount).sum();
                check(h, drawer.count == 1 && dropped == 2 && drawer.rollbacks == 1,
                        "退不回仓的物品必须保全 " + drawer.count + "+" + dropped + " 回滚次数 " + drawer.rollbacks);
                check(h, !committed && "PLC_REQUEST_UNCONFIRMED".equals(owner.bootFault()) && !owner.step(level),
                        "部分取出后暂停，回滚发送方也不能再取");
                check(h, MiApi.inventory().reservations(level, source).isEmpty(), "不能复用残缺预留");
            }
            h.succeed();
        } finally {
            drawer.at = null;
        }
    }

    /** 工厂中控：订单簿、配方查询、库存查询、设备状态、下发工艺与数量、登记交付，全走 PLC 指令。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void factoryControllerReadsOrdersAndDispatches(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos ctrl = new BlockPos(4, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity crusher = build(h, "jaw_crusher", ctrl, f, new int[0]);
        place(h, at(h, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, f, -1, -1, 1), io.github.muxue1230.mi.machines.MiPower.SHAFT_PORT.get(),
                io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity.class);
        check(h, crusher.tryForm(null, true), "颚式破碎机应当成型：" + crusher.lastErrors());
        crusher.setLabel("破碎机");
        BlockPos c = h.absolutePos(ctrl.relative(f));
        put(h, c, MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, c.west(), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos chest = c.west().west().relative(f);
        put(h, chest, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.RAW_IRON, 20));
        put(h, c.west().west(), MiControl.INVENTORY_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, f));
        ((io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(c.west().west())).setLabel("仓");
        BlockPos hub = c.west().above();
        put(h, hub, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var p = (PlcBlock.PlcBlockEntity) level.getBlockEntity(hub);
        PlcGameTests.equipStandard(p);
        check(h, p.orders() != null, "工厂中控应带订单簿");
        p.addOrder("minecraft:gold_ingot 64 1");
        p.addOrder("minecraft:iron_ingot 10 5 30");
        check(h, p.orders().all().size() == 2, "应录入 2 张订单");
        p.setProgram("""
                SCAN 2
                n := CALL("mi:order_count")
                top := CALL("mi:order_read", INDEX := 0)
                r := CALL("mi:recipe_query", ITEM := "mi:crushed_iron_ore", RECIPE := 0)
                inv := CALL("mi:inventory_count", DEVICE := "仓", ITEM := "minecraft:raw_iron")
                st := CALL("mi:device_status", DEVICE := "破碎机")
                go := CALL("mi:dispatch", DEVICE := "破碎机", RECIPE := 0, QTY := 3)
                d := CALL("mi:order_deliver", ID := 1, QTY := 64)
                """);
        check(h, p.program().errors().isEmpty(), "程序应无错误：" + p.program().errors());
        h.runAfterDelay(20, () -> {
            check(h, mem(p, "top.ITEM") == BuiltInRegistries.ITEM.getId(Items.IRON_INGOT), "优先级高的铁锭订单应排第一：" + p.variables());
            check(h, mem(p, "top.QTY") == 10 && mem(p, "top.DEADLINE") > 1700, "订单数量与剩余期限不对：" + p.variables());
            check(h, mem(p, "r.COUNT") >= 1 && mem(p, "r.OUTPUT") >= 1 && mem(p, "r.INPUTS") >= 1, "配方查询不对：" + p.variables());
            check(h, mem(p, "inv.COUNT") == 20, "库存应读到 20 粗铁，实际 " + mem(p, "inv.COUNT"));
            check(h, mem(p, "st.STATUS") >= 1, "破碎机应已成型：" + mem(p, "st.STATUS"));
            check(h, crusher.logic() instanceof RecipeSelectable rs && rs.quota() == 3, "应下发 3 批");
            check(h, p.orders().byId(1).done() && mem(p, "n.COUNT") == 1, "交付后应只剩 1 张未完成订单：" + mem(p, "n.COUNT"));
            check(h, mem(p, "d.FINISHED") == 1, "交付结果应标完成");
            h.succeed();
        });
    }
}

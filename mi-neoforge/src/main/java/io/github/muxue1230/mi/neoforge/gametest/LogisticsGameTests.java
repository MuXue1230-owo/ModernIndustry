package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.power.GasCompressorBlock;
import net.minecraft.world.level.material.Fluids;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 物流与控制补全：传送带三档等。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LogisticsGameTests {
    private LogisticsGameTests() {}

    /** 三条 3 格长的传送带并排，同时放上物品：极速带最先送完，普通带最慢。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void conveyorTiersMoveAtTheirSpeed(GameTestHelper h) {
        Block[] tiers = {MiTransport.CONVEYOR.get(), MiTransport.FAST_CONVEYOR.get(), MiTransport.EXPRESS_CONVEYOR.get()};
        ConveyorBlock.ConveyorBlockEntity[][] belts = new ConveyorBlock.ConveyorBlockEntity[3][3];
        for (int row = 0; row < 3; row++) {
            for (int x = 0; x < 3; x++) {
                BlockPos p = h.absolutePos(new BlockPos(1 + x, 1, 1 + 2 * row));
                put(h, p, tiers[row].defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
                belts[row][x] = (ConveyorBlock.ConveyorBlockEntity) h.getLevel().getBlockEntity(p);
            }
            belts[row][0].insert(new ItemStack(Items.IRON_INGOT), null, false);
        }
        check(h, belts[2][0].ticksPerBlock() == 2 && belts[1][0].ticksPerBlock() == 4 && belts[0][0].ticksPerBlock() == 8,
                "三档速度应为 8 / 4 / 2 tick 一格");
        // 极速带 3 格最多约 3 × 3 tick；普通带 3 格要 27 tick 左右
        h.runAfterDelay(14, () -> {
            check(h, onBelt(belts[2]) == 0, "极速带 14 tick 内应已送完 3 格");
            check(h, onBelt(belts[0]) == 1, "普通带 14 tick 时物品应还在带上");
            h.runAfterDelay(40, () -> {
                check(h, onBelt(belts[1]) == 0 && onBelt(belts[0]) == 0, "快速带和普通带最终也应送完");
                h.succeed();
            });
        });
    }

    /** 气体压缩机：背面收低压压缩空气、拒收水，通电后把气压到 150 bar 放在出口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void gasCompressorRaisesPressure(GameTestHelper h) {
        BlockPos gen = new BlockPos(1, 2, 4);
        put(h, h.absolutePos(gen), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(2, 2, 4)), ProcessGameTests.line(MiPower.MV_CABLE.get(), Direction.Axis.X));
        BlockPos cp = h.absolutePos(new BlockPos(3, 2, 4));
        // 正面朝南：背面（北）是进口
        put(h, cp, MiPower.GAS_COMPRESSOR.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        var c = (GasCompressorBlock.CompressorBlockEntity) h.getLevel().getBlockEntity(cp);
        var inlet = c.endpoint(Direction.NORTH);
        check(h, inlet != null && c.endpoint(Direction.EAST) == null, "压缩机只有背面是进口");
        check(h, inlet.receive(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false) == 0, "压缩机不应收液体");
        long got = inlet.receive(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), 1000, Temperature.ofCelsius(25)), false);
        check(h, got == 1000, "压缩机应收下 1000 mB 压缩空气，实际 " + got);
        h.succeedWhen(() -> {
            check(h, c.outlet().amount() > 0, "出口应有压好的气体");
            check(h, c.outlet().pressure() >= Units.bar(150), "出口气压应到 150 bar，实际 " + c.outlet().pressure() + " Pa");
        });
    }

    /** 手持网络监视器：右键数据线缆能列出网络上的设备；设施的数据点能读出来。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void networkMonitorReadsNetwork(GameTestHelper h) {
        BlockPos cable = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, cable, MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos belt = h.absolutePos(new BlockPos(3, 1, 2));
        put(h, belt, MiTransport.CONVEYOR.get().defaultBlockState());
        var be = (ConveyorBlock.ConveyorBlockEntity) h.getLevel().getBlockEntity(belt);
        be.setLabel("进料带");
        var found = io.github.muxue1230.mi.machines.control.DataNetwork.collect(h.getLevel(), cable);
        check(h, found.contains(be), "数据网络应找到贴着线缆的传送带");
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(MiItems.NETWORK_MONITOR.get()));
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(cable), Direction.UP, cable, false);
        var result = player.getMainHandItem().useOn(new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
        check(h, result.consumesAction(), "监视器右键线缆应生效，实际 " + result);
        BlockPos ctrl = new BlockPos(4, 2, 6);
        var furnace = MultiblockGameTests.build(h, "brick_furnace", ctrl, MvpGameTests.F, new int[0]);
        MvpGameTests.form(h, furnace, "砖砌熔炉");
        var points = io.github.muxue1230.mi.machines.control.NetworkMonitorItem.dataPoints(furnace);
        check(h, !points.isEmpty(), "砖砌熔炉应公开数据点");
        h.succeed();
    }

    /** 程序卡：空卡右键 PLC 存下程序，再右键另一台 PLC 写进去。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void programCardCopiesPlcProgram(GameTestHelper h) {
        BlockPos a = h.absolutePos(new BlockPos(2, 1, 2)), b = h.absolutePos(new BlockPos(5, 1, 2));
        put(h, a, MiControl.PLC.get().defaultBlockState());
        put(h, b, MiControl.PLC.get().defaultBlockState());
        var plcA = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(a);
        var plcB = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(b);
        PlcGameTests.equipStandard(plcA);
        PlcGameTests.equipStandard(plcB);
        plcA.setProgram("x := 0\nFOR i := 1 TO 3 DO x := x + i; END_FOR");
        check(h, plcA.program().errors().isEmpty(), "ST 程序应能解析：" + plcA.program().errors());
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack card = new ItemStack(MiItems.PROGRAM_CARD.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, card);
        useOn(h, player, card, a);
        check(h, io.github.muxue1230.mi.machines.control.ProgramCardItem.text(card) != null, "空卡右键 PLC 应存下程序");
        useOn(h, player, card, b);
        check(h, plcB.program().networks().size() == plcA.program().networks().size() && plcB.program().errors().isEmpty(),
                "卡里的程序应写进第二台 PLC：" + plcB.program().networks().size());
        h.succeed();
    }

    private static void useOn(GameTestHelper h, net.minecraft.world.entity.player.Player player, ItemStack stack, BlockPos pos) {
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), Direction.UP, pos, false);
        h.getLevel().getBlockState(pos).useItemOn(stack, h.getLevel(), player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
    }

    private static int onBelt(ConveyorBlock.ConveyorBlockEntity[] row) {
        int n = 0;
        for (var b : row) n += b.stack().getCount();
        return n;
    }
}

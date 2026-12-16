package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.logic.MiningRigLogic;
import io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.world.GradedOreBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.PlcGameTests.plc;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M3 固定式采掘机组端到端 GameTest（规格 §5.3）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MiningGameTests {
    private MiningGameTests() {}

    private record Rig(ControllerBlockEntity be, MiningRigLogic logic, ItemPortBlockEntity mainOut,
                       ItemPortBlockEntity wasteOut, MaintenancePortBlockEntity maint) {}

    private static Rig buildRig(GameTestHelper h, BlockPos ctrl, int segments) {
        ControllerBlockEntity be = build(h, "mining_rig", ctrl, F, new int[]{segments});
        ItemPortBlockEntity mainOut = place(h, at(h, ctrl, F, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity wasteOut = place(h, at(h, ctrl, F, 1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, F, -1, 0, 1), MiPower.LV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 1, 0, 1), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        // 供电：LV 电缆 + 创造发电机贴在 (-2, 0, 1) 与 (-3, 0, 1)
        put(h, at(h, ctrl, F, -2, 0, 1), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.X));
        put(h, at(h, ctrl, F, -3, 0, 1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        form(h, be, "固定式采掘机组");
        be.setLabel("rig");
        return new Rig(be, (MiningRigLogic) be.logic(), mainOut, wasteOut, mp);
    }

    /** 范围超 ±16 截断；选择性开采只挖 #c:ores 与 mi:limestone 且维护 .ore_left / .last_grade；全采模式废石分流至副产物出料口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void boundsClampSelectiveAndFullExcavation(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 2);

        // 校验越界截断至 [-16, +16]
        rig.logic.writeControl("X0", -50);
        rig.logic.writeControl("X1", 50);
        check(h, rig.logic.x0() == -16 && rig.logic.x1() == 16, "范围应截断到 [-16, +16]，实际 " + rig.logic.x0() + ".." + rig.logic.x1());

        // 布置控制器下方 1 层的 3×1 测试块：石头、石灰岩、3 品位磁铁矿、原版铁矿
        BlockPos base = h.absolutePos(ctrl).below(2);
        BlockPos pStone = base;
        BlockPos pLime = base.east();
        BlockPos pMag = base.west();
        BlockPos pIron = base.south();
        put(h, pStone, Blocks.STONE.defaultBlockState());
        put(h, pLime, MiBlocks.LIMESTONE.get().defaultBlockState());
        put(h, pMag, MiBlocks.MAGNETITE_ORE.get().defaultBlockState().setValue(GradedOreBlock.GRADE, 3));
        put(h, pIron, Blocks.IRON_ORE.defaultBlockState());

        rig.logic.writeControl("X0", -1);
        rig.logic.writeControl("X1", 1);
        rig.logic.writeControl("Z0", -1);
        rig.logic.writeControl("Z1", 1);
        rig.logic.writeControl("YMIN", base.getY());
        rig.logic.writeControl("YMAX", base.getY());
        rig.logic.writeControl("MODE", 0);

        boolean[] phase2 = {false};
        // 按 BlockPos 确定性排序：pos 较小的为第 1 出料口（主矿），较大的为第 2 出料口（全采废石）
        ItemPortBlockEntity orePort = rig.mainOut.getBlockPos().compareTo(rig.wasteOut.getBlockPos()) <= 0 ? rig.mainOut : rig.wasteOut;
        ItemPortBlockEntity rockPort = orePort == rig.mainOut ? rig.wasteOut : rig.mainOut;
        h.succeedWhen(() -> {
            if (!phase2[0]) {
                check(h, h.getLevel().getBlockState(pLime).isAir()
                                && h.getLevel().getBlockState(pMag).isAir()
                                && h.getLevel().getBlockState(pIron).isAir(),
                        "选择性模式应挖掉石灰岩、磁铁矿与铁矿，mined=" + rig.logic.mined());
                check(h, h.getLevel().getBlockState(pStone).is(Blocks.STONE), "选择性模式不应破坏石头");
                check(h, rig.logic.oreLeft() == 0, "采完后 .ore_left 应增量归零，实际 " + rig.logic.oreLeft());
                check(h, orePort.count(s -> s.is(MiBlocks.LIMESTONE.get().asItem())) >= 1, "主出料口应收到石灰岩");
                check(h, orePort.count(s -> s.is(Items.RAW_IRON)) >= 1, "主出料口应收到粗铁");
                // 切全采模式挖掉石头，应分流进第二出料口（废石口）
                rig.logic.writeControl("MODE", 1);
                phase2[0] = true;
            }
            check(h, h.getLevel().getBlockState(pStone).isAir(), "全采模式应挖掉石头");
            check(h, rockPort.count(s -> s.is(Items.COBBLESTONE)) >= 1, "废石应分流进第二个出料口");
            check(h, orePort.count(s -> s.is(Items.COBBLESTONE)) == 0, "主矿口不应混入圆石");
        });
    }

    /** 遇水源方块停机报 FLOODED（.flooded=1），抽干水源后自动恢复采矿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void floodedStopsAndResumesAfterDrain(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 1);
        BlockPos waterPos = h.absolutePos(ctrl).below(2);
        BlockPos orePos = waterPos.below();
        put(h, waterPos, Blocks.WATER.defaultBlockState());
        put(h, orePos, Blocks.IRON_ORE.defaultBlockState());

        rig.logic.writeControl("X0", 0);
        rig.logic.writeControl("X1", 0);
        rig.logic.writeControl("Z0", 0);
        rig.logic.writeControl("Z1", 0);
        rig.logic.writeControl("YMIN", orePos.getY());
        rig.logic.writeControl("YMAX", waterPos.getY());

        boolean[] drained = {false};
        h.succeedWhen(() -> {
            if (!drained[0]) {
                check(h, rig.logic.flooded() && rig.be.machine().reason().equals(ReasonCode.FLOODED),
                        "遇水源应停机报 FLOODED，当前 reason=" + rig.be.machine().reason());
                check(h, h.getLevel().getBlockState(orePos).is(Blocks.IRON_ORE), "涌水停机时下方矿石不应被采");
                // 排干水源
                put(h, waterPos, Blocks.AIR.defaultBlockState());
                drained[0] = true;
            }
            check(h, !rig.logic.flooded() && h.getLevel().getBlockState(orePos).isAir(),
                    "排干后应自动恢复采矿并挖掉铁矿");
        });
    }

    /** 跳过基岩、箱子（方块实体）以及被 BreakEvent 取消的领地保护格并正确计数，同时继续采其他矿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void skipsBedrockChestAndDeniedBreakEvent(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 2);
        BlockPos base = h.absolutePos(ctrl).below(2);
        BlockPos pBedrock = base;
        BlockPos pChest = base.east();
        BlockPos pDenied = base.west();
        BlockPos pFreeOre = base.south();
        put(h, pBedrock, Blocks.BEDROCK.defaultBlockState());
        put(h, pChest, Blocks.CHEST.defaultBlockState());
        put(h, pDenied, Blocks.GOLD_ORE.defaultBlockState());
        put(h, pFreeOre, Blocks.IRON_ORE.defaultBlockState());

        Consumer<BlockEvent.BreakEvent> claimGuard = e -> {
            if (e.getPos().equals(pDenied)) e.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(claimGuard);
        try {
            rig.logic.writeControl("X0", -1);
            rig.logic.writeControl("X1", 1);
            rig.logic.writeControl("Z0", -1);
            rig.logic.writeControl("Z1", 1);
            rig.logic.writeControl("YMIN", base.getY());
            rig.logic.writeControl("YMAX", base.getY());
            rig.logic.writeControl("MODE", 1);

            h.succeedWhen(() -> {
                if (h.getLevel().getBlockState(pFreeOre).isAir() && rig.logic.denied() >= 1 && rig.logic.skipped() >= 2) {
                    NeoForge.EVENT_BUS.unregister(claimGuard);
                }
                check(h, h.getLevel().getBlockState(pFreeOre).isAir(), "未受保护的铁矿应被挖掉");
                check(h, h.getLevel().getBlockState(pBedrock).is(Blocks.BEDROCK), "基岩应保留");
                check(h, h.getLevel().getBlockState(pChest).is(Blocks.CHEST), "箱子方块实体应保留");
                check(h, h.getLevel().getBlockState(pDenied).is(Blocks.GOLD_ORE), "领地拒绝的金矿应保留");
                check(h, rig.logic.skipped() >= 2, "基岩与箱子应计入 skipped≥2，实际 " + rig.logic.skipped());
                check(h, rig.logic.denied() == 1, "领地拒绝应计入 denied=1，实际 " + rig.logic.denied());
            });
        } catch (RuntimeException ex) {
            NeoForge.EVENT_BUS.unregister(claimGuard);
            throw ex;
        }
    }

    /** 范围内有未加载区块时停机报 CHUNK_UNLOADED；截齿磨尽报 WORN_OUT 后经 PLC + 维护口自动更换并产废截齿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void unloadedChunkBlocksAndCutterPickMaintains(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 1);
        BlockPos target = h.absolutePos(ctrl).below(2);
        put(h, target, Blocks.IRON_ORE.defaultBlockState());
        rig.logic.writeControl("X0", 0);
        rig.logic.writeControl("X1", 0);
        rig.logic.writeControl("Z0", 0);
        rig.logic.writeControl("Z1", 0);
        rig.logic.writeControl("YMIN", target.getY());
        rig.logic.writeControl("YMAX", target.getY());

        long targetChunk = ChunkPos.asLong(target.getX() >> 4, target.getZ() >> 4);
        var prevChecker = MiningRigLogic.chunkLoadedChecker;
        MiningRigLogic.chunkLoadedChecker = (lvl, cp) -> cp != targetChunk && prevChecker.test(lvl, cp);

        boolean[] phase2 = {false};
        var pick = rig.logic.wearParts().getFirst();
        h.succeedWhen(() -> {
            if (!phase2[0]) {
                check(h, rig.be.machine().reason().equals(ReasonCode.CHUNK_UNLOADED),
                        "未加载区块应停机报 CHUNK_UNLOADED，实际 " + rig.be.machine().reason());
                MiningRigLogic.chunkLoadedChecker = prevChecker;
                // 磨损截齿至磨尽，再由维护口 + PLC 更换
                pick.applyNormal(pick.capacity());
                rig.maint.insertExternal(new ItemStack(MiItems.CUTTER_PICK.get(), 4), false);
                put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
                plc(h, new BlockPos(4, 3, 1), """
                        SCAN 4
                        [rig.cutter_pick.remaining < 0.1] [rig.cutter_pick.spares >= 4] -> (rig.cutter_pick.replace := 1)
                        """);
                phase2[0] = true;
            }
            check(h, pick.damage() == 0, "PLC 应通过维护口换好截齿，当前 damage=" + pick.damage());
            check(h, rig.maint.getItem(4).is(MiItems.WORN_CUTTER_PICK.get()) && rig.maint.getItem(4).getCount() == 4,
                    "旧件槽应产出 4 个废截齿，实际 " + rig.maint.getItem(4));
        });
    }
}

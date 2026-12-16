package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.GridTieConverterBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 阶段 4 / V8 / C3 FE 模组通用接口验证组（零适配代码，纯验证并网变流器经 NeoForge EnergyStorage 推送 FE）。
 * 使用 {@code -Pwith_fe_compat}（或单个 {@code -Pwith_powah} / {@code -Pwith_flux} / {@code -Pwith_create_ca}
 * / {@code -Pwith_create_new_age} / {@code -Pwith_oritech}）运行。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FeCompatGameTests {
    private FeCompatGameTests() {}

    /** C3 验证：并网变流器 → Powah 基础能量单元（powah:energy_cell_basic）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoPowah(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "powah", "FeCompatGameTests.converterPushesIntoPowah")) return;
        verifyDirectFePush(h, "powah:energy_cell_basic", "Powah 能量单元");
    }

    /** C3 验证：并网变流器 → Flux Networks 输入点（flux_plug）→ 基础通量存储器（basic_flux_storage）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoFluxNetworks(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "fluxnetworks", "FeCompatGameTests.converterPushesIntoFluxNetworks")) return;
        BlockPos conv = h.absolutePos(new BlockPos(2, 1, 2));
        setupExporter(h, conv);
        BlockPos plugPos = conv.east();
        BlockPos storagePos = conv.east(2);
        Block plugBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("fluxnetworks:flux_plug"));
        Block storageBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("fluxnetworks:basic_flux_storage"));
        check(h, plugBlock != Blocks.AIR && storageBlock != Blocks.AIR, "Flux Networks 方块应已注册");
        ProcessGameTests.put(h, plugPos, plugBlock.defaultBlockState());
        ProcessGameTests.put(h, storagePos, storageBlock.defaultBlockState());

        // 通过反射创建 FluxNetwork 并连接输入点与存储器（保持 C3 零编译依赖）
        try {
            var dataCls = Class.forName("sonar.fluxnetworks.common.connection.FluxNetworkData");
            var secCls = Class.forName("sonar.fluxnetworks.api.network.SecurityLevel");
            var netCls = Class.forName("sonar.fluxnetworks.common.connection.FluxNetwork");
            var devCls = Class.forName("sonar.fluxnetworks.common.device.TileFluxDevice");
            Object data = dataCls.getMethod("getInstance").invoke(null);
            Object publicSec = Enum.valueOf((Class<? extends Enum>) secCls, "PUBLIC");
            var fakePlayer = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
            Object network = dataCls.getMethod("createNetwork",
                    net.minecraft.server.level.ServerPlayer.class, String.class, int.class, secCls, String.class)
                    .invoke(data, fakePlayer, "mi-fe-test", 0x295E8A, publicSec, "");
            check(h, network != null, "应成功创建测试用 FluxNetwork");
            var plugBe = h.getLevel().getBlockEntity(plugPos);
            var storageBe = h.getLevel().getBlockEntity(storagePos);
            check(h, plugBe != null && storageBe != null, "Flux Plug 与 Storage 方块实体应存在");
            var connectMethod = devCls.getMethod("connect", netCls);
            connectMethod.invoke(plugBe, network);
            connectMethod.invoke(storageBe, network);
            var getBuffer = devCls.getMethod("getTransferBuffer");

            h.runAfterDelay(40, () -> {
                try {
                    long stored = (long) getBuffer.invoke(storageBe);
                    check(h, stored > 0, "Flux Networks 存储器应收到并网变流器推送的 FE，实际 " + stored);
                    h.succeed();
                } catch (ReflectiveOperationException e) {
                    h.fail("读取 Flux Storage 电量失败: " + e);
                }
            });
        } catch (ReflectiveOperationException e) {
            h.fail("初始化 Flux Networks 测试网络失败: " + e);
        }
    }

    /** C3 验证：并网变流器 → Create Crafts & Additions 模块化蓄电池（createaddition:modular_accumulator）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoCreateAdditions(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "createaddition", "FeCompatGameTests.converterPushesIntoCreateAdditions")) return;
        verifyDirectFePush(h, "createaddition:modular_accumulator", "Create C&A 模块化蓄电池");
    }

    /** C3 验证：并网变流器 → Create: New Age 基础充能器（create_new_age:basic_energiser）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoCreateNewAge(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "create_new_age", "FeCompatGameTests.converterPushesIntoCreateNewAge")) return;
        verifyDirectFePush(h, "create_new_age:basic_energiser", "Create: New Age 基础充能器");
    }

    /** C3 验证：并网变流器 → Oritech 小型能量存储器（oritech:small_storage_block）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoOritech(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "oritech", "FeCompatGameTests.converterPushesIntoOritech")) return;
        verifyDirectFePush(h, "oritech:small_storage_block", "Oritech 小型能量存储器");
    }

    private static void setupExporter(GameTestHelper h, BlockPos conv) {
        ProcessGameTests.put(h, conv, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var be = (GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(conv);
        be.guiButton(null, 2); // 切到「送出（MI → FE）」模式
        ProcessGameTests.put(h, conv.west(), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
    }

    private static void verifyDirectFePush(GameTestHelper h, String targetBlockId, String label) {
        BlockPos conv = h.absolutePos(new BlockPos(2, 1, 2));
        setupExporter(h, conv);
        BlockPos target = conv.east();
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(targetBlockId));
        check(h, block != Blocks.AIR, label + " (" + targetBlockId + ") 应已注册");
        ProcessGameTests.put(h, target, block.defaultBlockState());
        h.runAfterDelay(40, () -> {
            var cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, target, Direction.WEST);
            if (cap == null) cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, target, null);
            if (cap == null) {
                for (Direction d : Direction.values()) {
                    cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, target, d);
                    if (cap != null) break;
                }
            }
            check(h, cap != null, label + " 应暴露 NeoForge EnergyStorage 能力");
            check(h, cap.getEnergyStored() > 0,
                    label + " 应收到并网变流器推送的 FE，实际 " + cap.getEnergyStored() + " / " + cap.getMaxEnergyStored());
            h.succeed();
        });
    }
}

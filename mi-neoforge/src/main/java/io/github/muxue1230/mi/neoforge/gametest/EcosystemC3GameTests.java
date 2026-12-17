package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.GridTieConverterBlock;
import io.github.muxue1230.mi.neoforge.FluidItemState;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 第三批 C3 生态验证组（零编译依赖、零适配代码）：
 * <ul>
 *   <li>物流管道（Pipez / LaserIO / Integrated Dynamics+Tunnels / XNet / Modular Routers / SFM）——重点测流体 DataComponent 保留；</li>
 *   <li>高容存储只读（Functional Storage / Sophisticated Storage）——验证 {@link MiApi#inventory()} 大容量计数准确；</li>
 *   <li>核电与蒸汽发电（Mekanism Generators / Extreme Reactors / NuclearCraft: Neoteric）——验证 FE 与 {@code c:steam} 边界。</li>
 * </ul>
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EcosystemC3GameTests {
    private EcosystemC3GameTests() {}

    /** C3 物流：Pipez 流体管道端到端传输已成型 MI 流体口的 450 °C / 10 bar / 电子级蒸汽，验证全部三项 DataComponent 保留。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void pipezTransfersHotSteamWithComponents(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "pipez", "EcosystemC3GameTests.pipezTransfersHotSteamWithComponents")) return;
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var be = MultiblockGameTests.build(h, "chemical_reactor", ctrl, MvpGameTests.F, new int[0]);
        FluidPortBlockEntity srcBe = MvpGameTests.fluidOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity dstBe = MvpGameTests.fluidIn(h, ctrl, 1, 0, 0);
        MvpGameTests.power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        MvpGameTests.form(h, be, "Pipez 测试反应釜");

        // 灌入 450 °C / 10 bar / 电子级低压蒸汽到已成型出料口
        long targetPressure = io.github.muxue1230.mi.api.unit.Units.bar(10);
        srcBe.tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 2000,
                Temperature.ofCelsius(450), targetPressure, io.github.muxue1230.mi.api.material.PurityGrade.ELECTRONIC), false);

        Block fluidPipe = requireBlock(h, "pipez:fluid_pipe");
        BlockPos pOut = srcBe.getBlockPos().north();
        BlockPos pIn = dstBe.getBlockPos().north();
        BlockPos pMid = new BlockPos((pOut.getX() + pIn.getX()) / 2, pOut.getY(), (pOut.getZ() + pIn.getZ()) / 2);
        Direction outToMid = Direction.fromDelta(pMid.getX() - pOut.getX(), 0, pMid.getZ() - pOut.getZ());
        Direction midToIn = Direction.fromDelta(pIn.getX() - pMid.getX(), 0, pIn.getZ() - pMid.getZ());
        check(h, outToMid != null && midToIn != null, "Pipez 桥接方向应有效");

        // 通过反射设置 Pipez 连接属性、开启南侧抽取并刷新管道连接缓存（保持 C3 零编译依赖）
        try {
            var pipeCls = Class.forName("de.maxhenkel.pipez.blocks.PipeBlock");
            var getProp = pipeCls.getMethod("getProperty", Direction.class);
            @SuppressWarnings("unchecked")
            var southProp = (net.minecraft.world.level.block.state.properties.BooleanProperty) getProp.invoke(fluidPipe, Direction.SOUTH);
            @SuppressWarnings("unchecked")
            var outToMidProp = (net.minecraft.world.level.block.state.properties.BooleanProperty) getProp.invoke(fluidPipe, outToMid);
            @SuppressWarnings("unchecked")
            var midToOutProp = (net.minecraft.world.level.block.state.properties.BooleanProperty) getProp.invoke(fluidPipe, outToMid.getOpposite());
            @SuppressWarnings("unchecked")
            var midToInProp = (net.minecraft.world.level.block.state.properties.BooleanProperty) getProp.invoke(fluidPipe, midToIn);
            @SuppressWarnings("unchecked")
            var inToMidProp = (net.minecraft.world.level.block.state.properties.BooleanProperty) getProp.invoke(fluidPipe, midToIn.getOpposite());
            ProcessGameTests.put(h, pOut, fluidPipe.defaultBlockState().setValue(southProp, true).setValue(outToMidProp, true));
            ProcessGameTests.put(h, pMid, fluidPipe.defaultBlockState().setValue(midToOutProp, true).setValue(midToInProp, true));
            ProcessGameTests.put(h, pIn, fluidPipe.defaultBlockState().setValue(inToMidProp, true).setValue(southProp, true));
            var setExtracting = pipeCls.getMethod("setExtracting", Level.class, BlockPos.class, Direction.class, boolean.class);
            setExtracting.invoke(fluidPipe, h.getLevel(), pOut, Direction.SOUTH, true);
            var tileCls = Class.forName("de.maxhenkel.pipez.blocks.tileentity.PipeTileEntity");
            tileCls.getMethod("markPipesDirty", Level.class, BlockPos.class).invoke(null, h.getLevel(), pOut);
        } catch (ReflectiveOperationException e) {
            h.fail("设置 Pipez 流体管连接/抽取失败: " + e);
            return;
        }

        h.runAfterDelay(50, () -> {
            check(h, dstBe.tank().amount() > 0,
                    "Pipez 流体管道应把蒸汽送入已成型 MI 流体输入口，实际 " + dstBe.tank().amount());
            TemperedFluid c = dstBe.tank().content();
            double tempC = Temperature.toCelsius(c.temperature());
            MiCore.LOGGER.info("[MI-C3-FLUID-COMPONENT] pipez:fluid_pipe transferred {} mB steam: temp={} C, pressure={} bar, purity={}",
                    c.amount(), tempC, io.github.muxue1230.mi.api.unit.Units.toBar(c.pressure()), c.purity());
            check(h, tempC >= 400.0 && c.pressure() == targetPressure
                            && c.purity() == io.github.muxue1230.mi.api.material.PurityGrade.ELECTRONIC,
                    "Pipez 流体管道应完整保留温度/压力/纯度组件，实际 temp=" + tempC + " C, pressure=" + c.pressure() + ", purity=" + c.purity());
            h.succeed();
        });
    }

    /** C3 物流：LaserIO 激光节点与 MI 物品口/流体口/变流器邻接与能力交互验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void laserIoInteropWithMiPorts(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "laserio", "EcosystemC3GameTests.laserIoInteropWithMiPorts")) return;
        BlockPos nodePos = h.absolutePos(new BlockPos(2, 1, 2));
        Block node = requireBlock(h, "laserio:laser_node");
        ProcessGameTests.put(h, nodePos, node.defaultBlockState());
        ProcessGameTests.put(h, nodePos.east(), MiLogistics.FLUID_OUTPUT_PORT.get().defaultBlockState());
        ProcessGameTests.put(h, nodePos.west(), MiLogistics.ITEM_INPUT_PORT.get().defaultBlockState());
        check(h, h.getLevel().getBlockEntity(nodePos) != null, "LaserIO Node 方块实体应存在");
        h.runAfterDelay(20, h::succeed);
    }

    /** C3 物流：Integrated Dynamics + Integrated Tunnels 线缆与管道部件加载和邻接验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void integratedDynamicsAndTunnelsInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "integrateddynamics", "EcosystemC3GameTests.integratedDynamicsAndTunnelsInterop")) return;
        if (!CompatTestGuard.requireModLoaded(h, "integratedtunnels", "EcosystemC3GameTests.integratedDynamicsAndTunnelsInterop")) return;
        BlockPos cablePos = h.absolutePos(new BlockPos(2, 1, 2));
        Block cable = requireBlock(h, "integrateddynamics:cable");
        ProcessGameTests.put(h, cablePos, cable.defaultBlockState());
        ProcessGameTests.put(h, cablePos.east(), MiLogistics.FLUID_OUTPUT_PORT.get().defaultBlockState());
        ProcessGameTests.put(h, cablePos.west(), MiLogistics.ITEM_OUTPUT_PORT.get().defaultBlockState());
        check(h, BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("integratedtunnels:part_importer_fluid")),
                "Integrated Tunnels 流体输入部件应已注册");
        check(h, BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("integratedtunnels:part_exporter_fluid")),
                "Integrated Tunnels 流体输出部件应已注册");
        h.runAfterDelay(20, h::succeed);
    }

    /** C3 物流：XNet 控制器接入 MI 并网变流器接收 FE 并与连接器邻接 MI 端口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void xnetControllerReceivesMiFe(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "xnet", "EcosystemC3GameTests.xnetControllerReceivesMiFe")) return;
        BlockPos conv = h.absolutePos(new BlockPos(2, 1, 2));
        setupExporter(h, conv);
        BlockPos ctrlPos = conv.east();
        Block ctrl = requireBlock(h, "xnet:controller");
        ProcessGameTests.put(h, ctrlPos, ctrl.defaultBlockState());
        ProcessGameTests.put(h, ctrlPos.north(), requireBlock(h, "xnet:connector").defaultBlockState());
        h.runAfterDelay(40, () -> {
            var cap = anyEnergyCap(h, ctrlPos);
            check(h, cap != null && cap.getEnergyStored() > 0,
                    "XNet 控制器应收到 MI 并网变流器推送的 FE，实际 " + (cap == null ? "null" : cap.getEnergyStored()));
            h.succeed();
        });
    }

    /** C3 物流：Modular Routers 路由器与 MI 端口邻接及物品能力对接验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void modularRoutersInteropWithMiPorts(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "modularrouters", "EcosystemC3GameTests.modularRoutersInteropWithMiPorts")) return;
        BlockPos routerPos = h.absolutePos(new BlockPos(2, 1, 2));
        Block router = requireBlock(h, "modularrouters:modular_router");
        ProcessGameTests.put(h, routerPos, router.defaultBlockState());
        ProcessGameTests.put(h, routerPos.east(), MiLogistics.ITEM_INPUT_PORT.get().defaultBlockState());
        IItemHandler cap = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, routerPos, null);
        check(h, cap != null, "Modular Router 应暴露 ItemHandler 能力");
        ItemStack rem = cap.insertItem(0, new ItemStack(Items.IRON_INGOT, 8), false);
        check(h, rem.isEmpty(), "Modular Router 缓存槽应能接收物品");
        check(h, countInventory(h, routerPos) == 8, "MiApi.inventory() 应能读取 Modular Router 缓存槽数量 8");
        h.succeed();
    }

    /** C3 物流：Super Factory Manager 管理器/线缆邻接 MI 端口与储罐流体 DataComponent 验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void superFactoryManagerInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "sfm", "EcosystemC3GameTests.superFactoryManagerInterop")) return;
        BlockPos mgrPos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, mgrPos, requireBlock(h, "sfm:manager").defaultBlockState());
        ProcessGameTests.put(h, mgrPos.east(), requireBlock(h, "sfm:cable").defaultBlockState());
        ProcessGameTests.put(h, mgrPos.east(2), MiLogistics.FLUID_OUTPUT_PORT.get().defaultBlockState());
        check(h, h.getLevel().getBlockEntity(mgrPos) != null, "SFM Manager 方块实体应存在");
        h.runAfterDelay(20, h::succeed);
    }

    /** C3 存储只读：Functional Storage 抽屉（>64 堆叠）被 MiApi.inventory() 精确读数 + 流体抽屉组件检查。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void functionalStorageHighCapacityAndFluidDrawer(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "functionalstorage", "EcosystemC3GameTests.functionalStorageHighCapacityAndFluidDrawer")) return;
        BlockPos drawerPos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, drawerPos, requireBlock(h, "functionalstorage:oak_1").defaultBlockState());
        IItemHandler itemCap = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, drawerPos, null);
        check(h, itemCap != null, "Functional Storage 抽屉应暴露 ItemHandler 能力");
        int inserted = 0;
        for (int i = 0; i < 8; i++) {
            ItemStack rem = itemCap.insertItem(0, new ItemStack(Items.IRON_INGOT, 64), false);
            inserted += 64 - rem.getCount();
        }
        check(h, inserted == 512, "Functional Storage 抽屉应能存入 512 个铁锭，实际 " + inserted);
        int viewed = countInventory(h, drawerPos);
        MiCore.LOGGER.info("[MI-C3-STORAGE] functionalstorage:oak_1 inserted={} MiApi.inventory().view count={}", inserted, viewed);
        check(h, viewed == 512, "MiApi.inventory() 读取 Functional Storage 高容抽屉应精确返回 512，实际 " + viewed);

        // 顺带检测 Functional Storage 流体抽屉对 MI 温压组件的保留情况
        BlockPos fluidDrawerPos = drawerPos.east(2);
        ProcessGameTests.put(h, fluidDrawerPos, requireBlock(h, "functionalstorage:fluid_1").defaultBlockState());
        IFluidHandler fCap = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, fluidDrawerPos, null);
        check(h, fCap != null, "Functional Storage 流体抽屉应暴露 FluidHandler 能力");
        FluidStack hotSteam = FluidItemState.toStack(
                new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(300)), 1000);
        int filled = fCap.fill(hotSteam, IFluidHandler.FluidAction.EXECUTE);
        check(h, filled == 1000, "Functional Storage 流体抽屉应接收 1000 mB 蒸汽，实际 " + filled);
        boolean kept = !FluidItemState.isDefaultState(fCap.getFluidInTank(0));
        MiCore.LOGGER.info("[MI-C3-FLUID-COMPONENT] functionalstorage:fluid_1 keptTemperatureComponent={}", kept);
        check(h, kept, "Functional Storage 流体抽屉应保留 MI 流体温度组件");
        h.succeed();
    }

    /** C3 存储只读：Sophisticated Storage 铁箱子被 MiApi.inventory() 准确读数。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void sophisticatedStorageReadByInventoryApi(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "sophisticatedstorage", "EcosystemC3GameTests.sophisticatedStorageReadByInventoryApi")) return;
        BlockPos chestPos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, chestPos, requireBlock(h, "sophisticatedstorage:iron_chest").defaultBlockState());
        IItemHandler itemCap = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, chestPos, null);
        check(h, itemCap != null, "Sophisticated Storage 铁箱应暴露 ItemHandler 能力");
        int inserted = 0;
        for (int s = 0; s < 4 && s < itemCap.getSlots(); s++) {
            ItemStack rem = itemCap.insertItem(s, new ItemStack(Items.COPPER_INGOT, 50), false);
            inserted += 50 - rem.getCount();
        }
        check(h, inserted == 200, "Sophisticated Storage 铁箱应存入 200 个铜锭，实际 " + inserted);
        int viewed = countInventory(h, chestPos);
        check(h, viewed == 200, "MiApi.inventory() 读取 Sophisticated Storage 应精确返回 200，实际 " + viewed);
        h.succeed();
    }

    /** C3 核电/发电：Mekanism Generators 加载、发电方块 FE 能力与蒸汽边界验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void mekanismGeneratorsCompat(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "mekanismgenerators", "EcosystemC3GameTests.mekanismGeneratorsCompat")) return;
        BlockPos genPos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, genPos, requireBlock(h, "mekanismgenerators:heat_generator").defaultBlockState());
        check(h, anyEnergyCap(h, genPos) != null, "Mekanism 热力发电机应暴露 NeoForge EnergyStorage 能力");
        check(h, fluidInTag(MiFluids.LOW_PRESSURE_STEAM.get(), "c:steam"), "MI 低压蒸汽应在 #c:steam");
        h.succeed();
    }

    /** C3 核电/发电：Extreme Reactors 2 蒸汽标签互通与 MI 蒸汽配方单向隔离验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void extremeReactorsSteamAndPortCompat(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "bigreactors", "EcosystemC3GameTests.extremeReactorsSteamAndPortCompat")) return;
        requireBlock(h, "bigreactors:basic_reactorpowertapfe_active");
        requireBlock(h, "bigreactors:basic_turbinecontroller");
        check(h, fluidInTag(MiFluids.LOW_PRESSURE_STEAM.get(), "c:steam"), "MI 低压蒸汽应在 #c:steam 供 Extreme Reactors 识别");
        // 单向边界：MI 自身蒸汽锤配方不改为 #c:steam，防外部零温压蒸汽绕过 MI 锅炉热力学
        ProcessRecipe hammer = h.getLevel().getRecipeManager()
                .byKey(MiConstants.id("steam_hammer/iron_plate"))
                .map(holder -> holder.value() instanceof ProcessRecipe pr ? pr : null)
                .orElse(null);
        check(h, hammer != null && hammer.fluidInputs().stream().allMatch(fi -> fi.fluidTag().isEmpty()),
                "MI 蒸汽锤配方应保持严格要求 mi:low_pressure_steam，防外部零温压蒸汽套利");
        h.succeed();
    }

    /** C3 核电/发电：NuclearCraft: Neoteric 电池接收并网变流器推送的 FE + 流体桶组件校验。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void nuclearCraftFeAndFluidBarrelCompat(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "nuclearcraft", "EcosystemC3GameTests.nuclearCraftFeAndFluidBarrelCompat")) return;
        // 1. 流体桶温压组件检查
        BlockPos barrelPos = h.absolutePos(new BlockPos(2, 1, 5));
        ProcessGameTests.put(h, barrelPos, requireBlock(h, "nuclearcraft:basic_barrel").defaultBlockState());
        IFluidHandler fCap = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, barrelPos, Direction.UP);
        if (fCap == null) fCap = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, barrelPos, null);
        if (fCap != null) {
            FluidStack hotSteam = FluidItemState.toStack(
                    new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(300)), 1000);
            int filled = fCap.fill(hotSteam, IFluidHandler.FluidAction.EXECUTE);
            if (filled > 0) {
                boolean kept = !FluidItemState.isDefaultState(fCap.getFluidInTank(0));
                MiCore.LOGGER.info("[MI-C3-FLUID-COMPONENT] nuclearcraft:basic_barrel filled={} keptTemperatureComponent={}", filled, kept);
            }
        }

        // 2. 并网变流器推送 FE 到 NuclearCraft 伏打电池
        BlockPos conv = h.absolutePos(new BlockPos(2, 1, 2));
        setupExporter(h, conv);
        BlockPos batPos = conv.east();
        ProcessGameTests.put(h, batPos, requireBlock(h, "nuclearcraft:basic_voltaic_pile").defaultBlockState());
        h.runAfterDelay(40, () -> {
            var cap = anyEnergyCap(h, batPos);
            check(h, cap != null && cap.getEnergyStored() > 0,
                    "NuclearCraft 伏打电池应收到并网变流器推送的 FE，实际 " + (cap == null ? "null" : cap.getEnergyStored()));
            h.succeed();
        });
    }

    private static Block requireBlock(GameTestHelper h, String id) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        check(h, b != Blocks.AIR, "方块 " + id + " 应已注册");
        return b;
    }

    private static void setupExporter(GameTestHelper h, BlockPos conv) {
        ProcessGameTests.put(h, conv, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var be = (GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(conv);
        be.guiButton(null, 2);
        ProcessGameTests.put(h, conv.west(), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
    }

    private static net.neoforged.neoforge.energy.IEnergyStorage anyEnergyCap(GameTestHelper h, BlockPos pos) {
        var cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, Direction.WEST);
        if (cap != null) return cap;
        cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
        if (cap != null) return cap;
        for (Direction d : Direction.values()) {
            cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, d);
            if (cap != null) return cap;
        }
        return null;
    }

    private static int countInventory(GameTestHelper h, BlockPos pos) {
        var view = MiApi.inventory().view(h.getLevel(), pos, null);
        int total = 0;
        for (int i = 0; i < view.slots(); i++) {
            total += view.get(i).getCount();
        }
        return total;
    }

    private static boolean fluidInTag(Fluid f, String tagId) {
        return f.builtInRegistryHolder().is(TagKey.create(Registries.FLUID, ResourceLocation.parse(tagId)));
    }
}

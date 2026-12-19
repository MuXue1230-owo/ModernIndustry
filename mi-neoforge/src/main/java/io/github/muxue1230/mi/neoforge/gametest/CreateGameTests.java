package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.GearboxBlock;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 机械动力兼容（需要 -Pwith_create 运行；没装 Create 时直接通过）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CreateGameTests {
    private CreateGameTests() {}

    /** 现代工业 → Create：创造模式电动机 120 rpm 带动耦合器，Create 一侧也是 120 rpm、提供应力。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void couplerExportsToCreate(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.couplerExportsToCreate")) return;
        Probe.export(h);
    }

    /** Create → 现代工业：Create 创造马达带动耦合器，现代工业齿轮箱收到同样的转速。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void couplerImportsFromCreate(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.couplerImportsFromCreate")) return;
        Probe.imports(h);
    }

    /** 现代工业 → Create，中间隔一段现代工业传动轴。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void couplerExportsThroughShaft(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.couplerExportsThroughShaft")) return;
        Probe.exportShaft(h);
    }

    /** M6：Create 6.0.11 安全原理图 NBT 桥接：只导配置，绝不复制物品、流体、电量、ROM/RAM/CPU 或海晶格栅。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void createSchematicSafeNbtZeroDuplication(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.createSchematicSafeNbtZeroDuplication")) return;
        Probe.safeSchematic(h);
    }

    /** G3 验收：在配置中关闭 create 适配器时，耦合器方块仍已注册但停止动力传输。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void couplerDisabledWhenConfigOff(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.couplerDisabledWhenConfigOff")) return;
        Probe.disabledConfig(h);
    }

    /** 阶段 1 / V1 / D4 验收：Create 机械活塞推不动 MI 多方块成员方块（#create:non_movable + PushReaction.BLOCK）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void mechanicalPistonCannotMoveMember(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.mechanicalPistonCannotMoveMember")) return;
        Probe.mechanicalPiston(h);
    }

    /** 阶段 1 / V6 核实：非默认温度蒸汽进入 Create 流体储罐后，再灌常温蒸汽不会错误合并（DataComponent 隔离）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void fluidTankComponentSeparation(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.fluidTankComponentSeparation")) return;
        Probe.fluidTankComponents(h);
    }

    /** 引用 Create 类的部分单独放，没装 Create 时不加载。 */
    static final class Probe {
        static void export(GameTestHelper h) {
            BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
            put(h, pos, io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            put(h, pos.west(), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
            put(h, pos.east(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:shaft")).defaultBlockState()
                    .setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            h.runAfterDelay(40, () -> {
                var c = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) h.getLevel().getBlockEntity(pos);
                check(h, c.exporting(), "默认应为送出");
                check(h, Math.round(c.getSpeed()) == 120, "Create 一侧应为 120 rpm，实际 " + c.getSpeed());
                var shaft = (com.simibubi.create.content.kinetics.base.KineticBlockEntity) h.getLevel().getBlockEntity(pos.east());
                check(h, Math.abs(Math.round(shaft.getSpeed())) == 120, "相邻 Create 传动杆应转 120 rpm，实际 " + shaft.getSpeed());
                h.succeed();
            });
        }

        static void exportShaft(GameTestHelper h) {
            BlockPos pos = h.absolutePos(new BlockPos(3, 1, 2));
            put(h, pos, io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            put(h, pos.west(), MiPower.SHAFT.get().defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            put(h, pos.west(2), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
            h.runAfterDelay(120, () -> {
                var c = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) h.getLevel().getBlockEntity(pos);
                check(h, Math.round(c.getSpeed()) == 120, "隔着传动轴（缓冲满了之后） Create 一侧应为 120 rpm，实际 " + c.getSpeed() + "，现代工业轴 " + c.miRpm());
                h.succeed();
            });
        }

        static void imports(GameTestHelper h) {
            BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
            put(h, pos, io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            var c = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) h.getLevel().getBlockEntity(pos);
            c.guiButton(null, 1);
            check(h, !c.exporting(), "按钮 1 应切到并入");
            put(h, pos.west(), MiPower.GEARBOX.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.WEST));
            put(h, pos.east(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor")).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.WEST));
            h.runAfterDelay(60, () -> {
                check(h, Math.abs(c.getSpeed()) > 0, "耦合器应被 Create 马达带动");
                var gb = (GearboxBlock.GearboxBlockEntity) h.getLevel().getBlockEntity(pos.west());
                double rpm = gb.inputRpm(h.getLevel());
                check(h, Math.round(rpm) == Math.round(Math.abs(c.getSpeed())), "齿轮箱输入应等于 Create 转速 " + c.getSpeed() + "，实际 " + rpm);
                h.succeed();
            });
        }

        static void safeSchematic(GameTestHelper h) {
            ConfigSafetyGameTests.checkMedia(h, 4, (src, dst) -> {
                var world = h.getLevel();
                var state = world.getBlockState(src);
                var data = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(world,
                        state, world.getBlockEntity(src));
                com.simibubi.create.foundation.utility.BlockHelper.placeSchematicBlock(world, state, dst,
                        net.minecraft.world.item.ItemStack.EMPTY, data);
            });
            var level = h.getLevel();
            // 按方块独立枚举，防止某一类型漏注册，或被 safe_nbt 标签绕过白名单。
            var types = new java.util.HashSet<BlockEntityType<?>>();
            for (var block : BuiltInRegistries.BLOCK) {
                var id = BuiltInRegistries.BLOCK.getKey(block);
                if (!MiConstants.MOD_ID.equals(id.getNamespace()) || !(block instanceof EntityBlock entityBlock)) continue;
                var state = block.defaultBlockState();
                var be = entityBlock.newBlockEntity(BlockPos.ZERO, state);
                if (be == null) continue;
                check(h, !com.simibubi.create.AllTags.AllBlockTags.SAFE_NBT.matches(state), id + " 不可直接导出完整 NBT");
                if (!(be instanceof MiConfigurable)) continue;
                types.add(be.getType());
                var exported = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(level, state, be);
                check(h, MiConfigurable.exportSafe(be, level.registryAccess()).equals(exported), id + " 的 Create 配置与白名单不符");
            }
            check(h, types.size() == 18, "应覆盖 18 类可配置实体，实际 " + types.size());

            // 1. PLC（满载 ROM/RAM/CPU + 电量 + 程序与绑定）
            BlockPos plcSrc = h.absolutePos(new BlockPos(1, 1, 2));
            BlockPos plcDst = h.absolutePos(new BlockPos(1, 1, 4));
            put(h, plcSrc, io.github.muxue1230.mi.machines.MiControl.PLC.get().defaultBlockState());
            var pSrc = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(plcSrc);
            PlcGameTests.equipStandard(pSrc);
            pSrc.setLabel("主控1");
            pSrc.setProgram("SCAN 2\nx := 77;\n");
            pSrc.setBindings(java.util.Map.of("炉", "高炉1"));

            var plcNbt = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(level, level.getBlockState(plcSrc), pSrc);
            check(h, plcNbt != null && plcNbt.getBoolean(MiConfigurable.CONFIG_ONLY_KEY),
                    "Create 原理图应通过 SafeNbtWriterRegistry 导出 PLC 纯配置");
            check(h, !plcNbt.contains("Items") && !plcNbt.contains("energy"), "PLC 原理图 NBT 严禁包含硬件物品槽或电量");
            com.simibubi.create.foundation.utility.BlockHelper.placeSchematicBlock(level, level.getBlockState(plcSrc), plcDst, net.minecraft.world.item.ItemStack.EMPTY, plcNbt);
            var pDst = (io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) level.getBlockEntity(plcDst);
            check(h, pDst.isEmpty(), "原理图放出的 PLC 硬件槽必须全空（防复制 ROM/RAM/CPU）");
            check(h, "主控1".equals(pDst.label()) && pDst.pendingProgram().contains("77") && "高炉1".equals(pDst.bindings().get("炉")),
                    "原理图放出的 PLC 应保留标签、绑定和待写入程序");

            // 2. 传送带（带钻石货物 + 铁锭过滤）
            BlockPos cnvSrc = h.absolutePos(new BlockPos(3, 1, 2));
            BlockPos cnvDst = h.absolutePos(new BlockPos(3, 1, 4));
            put(h, cnvSrc, io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState());
            var cSrc = (io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(cnvSrc);
            cSrc.setLabel("带A");
            cSrc.setFilter(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT));
            cSrc.insert(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 1), null, false);
            check(h, cSrc.stack().is(net.minecraft.world.item.Items.DIAMOND), "源传送带应有钻石");
            var cnvNbt = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(level, level.getBlockState(cnvSrc), cSrc);
            check(h, cnvNbt != null && !cnvNbt.contains("stack"), "传送带原理图 NBT 严禁包含货物 stack");
            com.simibubi.create.foundation.utility.BlockHelper.placeSchematicBlock(level, level.getBlockState(cnvSrc), cnvDst, net.minecraft.world.item.ItemStack.EMPTY, cnvNbt);
            var cDst = (io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(cnvDst);
            check(h, cDst.stack().isEmpty(), "原理图放出的传送带绝不能复制钻石货物");
            check(h, "带A".equals(cDst.label()) && cDst.filter().is(net.minecraft.world.item.Items.IRON_INGOT), "过滤与标签应完整保留");

            // 3. 物品输入口（纯容器，严禁导出任何 NBT）
            BlockPos portSrc = h.absolutePos(new BlockPos(5, 1, 2));
            put(h, portSrc, io.github.muxue1230.mi.logistics.MiLogistics.ITEM_INPUT_PORT.get().defaultBlockState());
            var portBe = (io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity) level.getBlockEntity(portSrc);
            portBe.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_INGOT, 64));
            var portNbt = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(level, level.getBlockState(portSrc), portBe);
            check(h, portNbt == null, "纯容器端口不应注册 SafeNbtWriter，必须返回 null 防复制");

            BlockPos src = h.absolutePos(new BlockPos(7, 1, 2));
            BlockPos dst = h.absolutePos(new BlockPos(7, 1, 4));
            var state = io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState();
            put(h, src, state);
            var coupler = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) level.getBlockEntity(src);
            coupler.guiButton(null, 1);
            var cfg = com.simibubi.create.foundation.utility.BlockHelper.prepareBlockEntityData(level, state, coupler);
            check(h, cfg != null && !cfg.contains("stored") && !cfg.contains("miRpm") && !cfg.contains("offered"),
                    "耦合器不能导出轴功、转速或应力");
            com.simibubi.create.foundation.utility.BlockHelper.placeSchematicBlock(level, state, dst, net.minecraft.world.item.ItemStack.EMPTY, cfg);
            var copy = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) level.getBlockEntity(dst);
            check(h, copy != null && !copy.exporting(), "原理图应保留耦合器方向");
            h.succeed();
        }

        static void disabledConfig(GameTestHelper h) {
            BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
            put(h, pos, io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.POWER_COUPLER.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            var c = (io.github.muxue1230.mi.neoforge.compat.create.PowerCouplerBlockEntity) h.getLevel().getBlockEntity(pos);
            check(h, c != null, "耦合器方块实体应已注册");
            MiCompat.setEnabledOverrideForTest("create", false);
            try {
                check(h, c.endpoint(io.github.muxue1230.mi.api.energy.EnergyMedium.MECHANICAL, Direction.WEST) == null,
                        "配置关闭时耦合器不应暴露机械能端点");
                check(h, c.getGeneratedSpeed() == 0f, "配置关闭时耦合器转速应为 0");
                check(h, c.calculateAddedStressCapacity() == 0f, "配置关闭时耦合器应力容量应为 0");
                check(h, c.calculateStressApplied() == 0f, "配置关闭时耦合器应力影响应为 0");
                check(h, !c.guiButton(null, 1), "配置关闭时耦合器界面切换按钮应被禁用");
            } finally {
                MiCompat.setEnabledOverrideForTest("create", null);
            }
            h.succeed();
        }

        static void mechanicalPiston(GameTestHelper h) {
            var level = h.getLevel();
            var casing = io.github.muxue1230.mi.machines.MiBlocks.MACHINE_CASING.get();
            var port = io.github.muxue1230.mi.logistics.MiLogistics.FLUID_OUTPUT_PORT.get();
            var ctrl = io.github.muxue1230.mi.machines.MiBlocks.BLAST_FURNACE_CONTROLLER.get();

            // 1. 直接验证 Create 自身的运动结构可移动判定
            BlockPos checkPos = h.absolutePos(new BlockPos(2, 2, 2));
            for (var b : java.util.List.of(casing, port, ctrl)) {
                put(h, checkPos, b.defaultBlockState());
                check(h, !com.simibubi.create.api.contraption.BlockMovementChecks.isMovementAllowed(b.defaultBlockState(), level, checkPos),
                        "Create BlockMovementChecks 应禁止移动 " + b);
            }

            // 2. 放置 Create 机械活塞 + 活塞杆 + 创造马达，实际尝试推动外壳方块
            BlockPos polePos = h.absolutePos(new BlockPos(1, 1, 2));
            BlockPos pistonPos = polePos.east();
            BlockPos targetPos = pistonPos.east();
            put(h, polePos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:piston_extension_pole")).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            put(h, pistonPos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_piston")).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST));
            put(h, targetPos, casing.defaultBlockState());
            // 从北面驱动机械活塞的横向轴
            put(h, pistonPos.north(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor")).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.SOUTH));
            h.runAfterDelay(40, () -> {
                check(h, level.getBlockState(targetPos).is(casing), "Create 机械活塞不应推走 MI 外壳方块");
                check(h, level.getBlockState(targetPos.east()).isAir(), "MI 外壳后方应保持空气");
                h.succeed();
            });
        }

        static void fluidTankComponents(GameTestHelper h) {
            var level = h.getLevel();
            BlockPos tankPos = h.absolutePos(new BlockPos(2, 1, 2));
            put(h, tankPos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fluid_tank")).defaultBlockState());
            var cap = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, tankPos, Direction.UP);
            check(h, cap != null, "Create 流体储罐应有 IFluidHandler 能力");

            var steam = BuiltInRegistries.FLUID.get(MiConstants.id("low_pressure_steam"));
            var hotSteam = io.github.muxue1230.mi.neoforge.FluidItemState.toStack(
                    new io.github.muxue1230.mi.api.fluid.TemperedFluid(steam, 1000, io.github.muxue1230.mi.api.unit.Temperature.ofCelsius(300)), 1000);
            var ambientSteam = new net.neoforged.neoforge.fluids.FluidStack(steam, 1000);

            int filledHot = cap.fill(hotSteam, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            check(h, filledHot == 1000, "Create 流体储罐应接收 1000 mB 高温蒸汽，实际 " + filledHot);
            int filledAmbient = cap.fill(ambientSteam, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            check(h, filledAmbient == 0, "Create 流体储罐含高温蒸汽时不应与常温蒸汽错误合并，实际接收 " + filledAmbient);
            var stored = cap.getFluidInTank(0);
            check(h, !io.github.muxue1230.mi.neoforge.FluidItemState.isDefaultState(stored), "储罐内高温蒸汽应完整保留温度组件");
            h.succeed();
        }
    }
}

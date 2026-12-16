package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.GearboxBlock;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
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

    /** G3 验收：在配置中关闭 create 适配器时，耦合器方块仍已注册但停止动力传输。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void couplerDisabledWhenConfigOff(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "create", "CreateGameTests.couplerDisabledWhenConfigOff")) return;
        Probe.disabledConfig(h);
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
    }
}

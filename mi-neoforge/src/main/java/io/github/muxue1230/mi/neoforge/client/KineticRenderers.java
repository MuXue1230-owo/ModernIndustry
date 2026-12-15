package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.anim.Spinning;
import io.github.muxue1230.mi.machines.power.WaterWheelBlock;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.function.Function;

import static io.github.muxue1230.mi.neoforge.client.KineticRenderer.Part;
import static io.github.muxue1230.mi.neoforge.client.KineticRenderer.model;

/**
 * 所有会动的方块的渲染器：方块模型只画不动的部分，会动的部件是单独的模型，由 {@link KineticRenderer} 按转速画。
 * 部件模型在类加载时就收进 {@link KineticRenderer#MODELS}，所以注册附加模型之前要先碰一下这个类（{@link #MODELS_READY}）。
 */
public final class KineticRenderers {
    private KineticRenderers() {}

    private static <T extends BlockEntity & Spinning> KineticRenderer.Builder<T> b() {
        return KineticRenderer.builder();
    }

    private static <T extends BlockEntity & Spinning> KineticRenderer.Builder<T> m() {
        return KineticRenderer.builder();
    }

    private static Part spinX(String m, float px, float py, float pz) {
        return Part.rotate(model(m), px, py, pz, Direction.Axis.X, 1);
    }

    private static Part spinY(String m) {
        return Part.rotate(model(m), 8, 8, 8, Direction.Axis.Y, 1);
    }

    private static Part spinZ(String m, float py) {
        return Part.rotate(model(m), 8, py, 8, Direction.Axis.Z, 1);
    }

    // ---- 能源
    /** 小水车：轮子绕模型 y 轴（轮轴）转。 */
    static final KineticRenderer<WaterWheelBlock.WheelBlockEntity> WATER_WHEEL = KineticRenderers.<WaterWheelBlock.WheelBlockEntity>b()
            .part(spinY("water_wheel_rotor")).build();
    /** 大水车：轮径 3 格，渲染范围要放大。 */
    static final KineticRenderer<WaterWheelBlock.WheelBlockEntity> LARGE_WATER_WHEEL = KineticRenderers.<WaterWheelBlock.WheelBlockEntity>b()
            .part(spinY("large_water_wheel_rotor")).reach(1.0).build();
    /** 飞轮：轮盘绕模型 x 轴转，轴心在 (8, 9, 8)。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.EnergyStorageBlock.StorageBlockEntity> FLYWHEEL =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.EnergyStorageBlock.StorageBlockEntity>b()
                    .part(spinX("flywheel_rotor", 8, 9, 8)).build();
    /** 电动机：轴、联轴器、尾端风扇绕 x 轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.ElectricMotorBlock.MotorBlockEntity> MOTOR =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.ElectricMotorBlock.MotorBlockEntity>b()
                    .part(spinX("electric_motor_rotor", 8, 8, 8)).build();
    /** 创造马达 / 发电机：核心慢慢绕竖轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity> CREATIVE_MOTOR =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity>b()
                    .part(Part.rotate(model("creative_motor_rotor"), 8, 8, 8, Direction.Axis.Y, 0.25f)).build();
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity> CREATIVE_GENERATOR =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.CreativeSourceBlock.CreativeSourceBlockEntity>b()
                    .part(Part.rotate(model("creative_generator_rotor"), 8, 8, 8, Direction.Axis.Y, 0.25f)).build();
    /** 鼓风机：进风口里的叶轮绕 z 轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.AirBlowerBlock.BlowerBlockEntity> BLOWER =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.AirBlowerBlock.BlowerBlockEntity>b()
                    .part(spinZ("air_blower_rotor", 7)).build();
    /** 水泵：泵和电机之间的联轴器绕 z 轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity> WATER_PUMP =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity>b()
                    .part(spinZ("water_pump_rotor", 7)).build();
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity> SEAWATER_PUMP =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity>b()
                    .part(spinZ("seawater_pump_rotor", 7)).build();
    /** 齿轮箱：输入轴（第 0 组）和输出轴（第 1 组）各按自己的转速转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.GearboxBlock.GearboxBlockEntity> GEARBOX =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.GearboxBlock.GearboxBlockEntity>b()
                    .part(spinZ("gearbox_in", 8))
                    .part(spinZ("gearbox_out", 8).group(1)).build();
    /** 气体压缩机：曲轴和两侧飞轮转，十字头跟着曲柄上下走 2 像素（模型画在最低位）。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.GasCompressorBlock.CompressorBlockEntity> COMPRESSOR =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.GasCompressorBlock.CompressorBlockEntity>b()
                    .part(spinX("gas_compressor_crank", 8, 5.5f, 8))
                    .part(Part.slide(model("gas_compressor_crosshead"), Direction.Axis.Y, 1, 2, 180)).build();
    /** 直流发电机：后端的轴、联轴器和风扇绕 z 轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.power.ConversionCabinetBlock.CabinetBlockEntity> DC_GENERATOR =
            KineticRenderers.<io.github.muxue1230.mi.machines.power.ConversionCabinetBlock.CabinetBlockEntity>b()
                    .part(spinZ("dc_generator_rotor", 8)).build();
    /** 手摇破碎机：摇把绕侧面的轴转（每摇一下一圈）。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.transport.HandCrusherBlock.CrusherBlockEntity> HAND_CRUSHER =
            KineticRenderers.<io.github.muxue1230.mi.machines.transport.HandCrusherBlock.CrusherBlockEntity>b()
                    .part(spinX("hand_crusher_handle", 16, 6, 8)).reach(0.25).build();

    // ---- 模块：结构运行时刀具 / 砂轮 / 桨叶转（模块没有朝向）
    /** 车床：卡盘和工件绕 x 轴（主轴，高 9 像素）转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity> LATHE = KineticRenderers.<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>m()
            .part(spinX("lathe_spindle", 8, 9, 8)).build();
    /** 铣床：立铣刀绕竖轴转，工作台带着工件沿 x 慢慢来回走 4 像素。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity> MILLING_MACHINE = KineticRenderers.<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>m()
            .part(Part.rotate(model("milling_machine_cutter"), 8, 8, 7, Direction.Axis.Y, 1))
            .part(Part.slide(model("milling_machine_table"), Direction.Axis.X, 0.05f, 4, 0)).build();
    /** 钻床：钻夹头和钻头绕竖轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity> DRILL_PRESS = KineticRenderers.<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>m()
            .part(Part.rotate(model("drill_press_spindle"), 8, 8, 7, Direction.Axis.Y, 1)).build();
    /** 砂轮机：两头的砂轮绕 x 轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity> GRINDER = KineticRenderers.<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>m()
            .part(spinX("grinder_wheels", 8, 8.5f, 8)).build();
    /** 搅拌器：轴和两层桨叶绕竖轴转。 */
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity> AGITATOR = KineticRenderers.<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>m()
            .part(spinY("agitator_impeller")).build();

    // ---- 转子级：转轴和动叶绕机组纵轴转（模型按轴沿 x 画，horizontal_axis=z 时整体转 90°）
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity> TURBINE_ROTOR = KineticRenderers.<io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity>m()
            .part(spinX("turbine_rotor_rotor", 8, 8, 8)).build();
    static final KineticRenderer<io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity> IRON_TURBINE_ROTOR = KineticRenderers.<io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity>m()
            .part(spinX("iron_turbine_rotor_rotor", 8, 8, 8)).build();

    // ---- 多方块：控制器的渲染器画结构里看得见的运动件
    /** 蒸汽锤：控制器后面一格（两侧是铁栏杆）里的锤头，慢提快落砸在下面的铁砧上。 */
    static final KineticRenderer<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity> STEAM_HAMMER = KineticRenderer.<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity>builder()
            .part(Part.hammer(model("steam_hammer_ram"), 8)).lightBehind(1).reach(1.0).build();
    /** 蒸汽机：结构背面伸出来的大飞轮（直径约 2.7 格）。模型坐标放不下，整体往后挪 29 像素。 */
    static final KineticRenderer<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity> STEAM_ENGINE = KineticRenderer.<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity>builder()
            .part(Part.rotate(model("steam_engine_flywheel"), 8, 8, 5, Direction.Axis.Z, 1).at(0, 0, 29))
            .lightBehind(2).reach(2.5).build();

    /** 碰一下这个类，保证上面的部件模型都已收进列表。 */
    public static final Runnable MODELS_READY = () -> {};

    static void register(EntityRenderersEvent.RegisterRenderers event) {
        reg(event, MiPower.WATER_WHEEL_BLOCK_ENTITY.get(),
                be -> be.getBlockState().getBlock() instanceof WaterWheelBlock w && w.large() ? LARGE_WATER_WHEEL : WATER_WHEEL);
        reg(event, MiPower.STORAGE_BLOCK_ENTITY.get(), be -> is(be, MiPower.FLYWHEEL.get()) ? FLYWHEEL : null);
        reg(event, MiPower.MOTOR_BLOCK_ENTITY.get(), be -> MOTOR);
        reg(event, MiPower.CREATIVE_SOURCE_BLOCK_ENTITY.get(),
                be -> is(be, MiPower.CREATIVE_MOTOR.get()) ? CREATIVE_MOTOR : CREATIVE_GENERATOR);
        reg(event, MiPower.BLOWER_BLOCK_ENTITY.get(), be -> BLOWER);
        reg(event, MiPower.PUMP_BLOCK_ENTITY.get(), be -> is(be, MiPower.SEAWATER_PUMP.get()) ? SEAWATER_PUMP : WATER_PUMP);
        reg(event, MiPower.GEARBOX_BLOCK_ENTITY.get(), be -> GEARBOX);
        reg(event, MiPower.GAS_COMPRESSOR_BLOCK_ENTITY.get(), be -> COMPRESSOR);
        reg(event, MiPower.CONVERSION_CABINET_BLOCK_ENTITY.get(), be -> is(be, MiPower.DC_GENERATOR.get()) ? DC_GENERATOR : null);
        reg(event, MiTransport.HAND_CRUSHER_BLOCK_ENTITY.get(), be -> HAND_CRUSHER);
        reg(event, io.github.muxue1230.mi.machines.MiBlocks.ANIMATED_MODULE_ENTITY.get(), be -> {
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.LATHE.get())) return LATHE;
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.MILLING_MACHINE.get())) return MILLING_MACHINE;
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.DRILL_PRESS.get())) return DRILL_PRESS;
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.GRINDER.get())) return GRINDER;
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.AGITATOR.get())) return AGITATOR;
            return null;
        });
        reg(event, io.github.muxue1230.mi.machines.MiBlocks.TURBINE_ROTOR_ENTITY.get(),
                be -> is(be, io.github.muxue1230.mi.machines.MiBlocks.IRON_TURBINE_ROTOR.get()) ? IRON_TURBINE_ROTOR : TURBINE_ROTOR);
        event.registerBlockEntityRenderer(io.github.muxue1230.mi.multiblock.MiMultiblock.CONTROLLER_BLOCK_ENTITY.get(), ctx -> new ControllerAnim());
    }

    /**
     * 多方块控制器：控制器方块实体是通用的，不带转速。这里按控制器方块挑渲染器，
     * 每个控制器在客户端配一个相位，结构成型且在运行（方块状态 formed + active）时按固定转速动。
     */
    static final class ControllerAnim implements BlockEntityRenderer<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity> {
        private record Entry(KineticRenderer<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity> renderer, float rpm) {}

        private static final class Phase implements Spinning {
            private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();
            private float rpm;

            @Override
            public io.github.muxue1230.mi.machines.anim.Spin spin() {
                return spin;
            }

            @Override
            public float animRpm() {
                return rpm;
            }
        }

        private final java.util.Map<io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity, Phase> phases = new java.util.WeakHashMap<>();

        private static @org.jetbrains.annotations.Nullable Entry pick(io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity be) {
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.STEAM_HAMMER_CONTROLLER.get())) return new Entry(STEAM_HAMMER, 40);
            if (is(be, io.github.muxue1230.mi.machines.MiBlocks.STEAM_ENGINE_CONTROLLER.get())) return new Entry(STEAM_ENGINE, 60);
            return null;
        }

        @Override
        public void render(io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            Entry e = pick(be);
            if (e == null) return;
            Phase p = phases.computeIfAbsent(be, k -> new Phase());
            net.minecraft.world.level.block.state.BlockState s = be.getBlockState();
            boolean running = s.getValue(io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties.FORMED)
                    && s.getValue(io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties.ACTIVE);
            p.rpm = running ? e.rpm() : 0;
            e.renderer().draw(be, p, partial, pose, buffers, light);
        }

        @Override
        public AABB getRenderBoundingBox(io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity be) {
            Entry e = pick(be);
            return e != null ? e.renderer().box(be) : new AABB(be.getBlockPos());
        }

        @Override
        public boolean shouldRenderOffScreen(io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity be) {
            Entry e = pick(be);
            return e != null && e.renderer().offScreen();
        }

        @Override
        public int getViewDistance() {
            return 96;
        }
    }

    private static boolean is(BlockEntity be, Block block) {
        return be.getBlockState().is(block);
    }

    private static <T extends BlockEntity & Spinning> void reg(EntityRenderersEvent.RegisterRenderers event, BlockEntityType<T> type,
                                                               Function<T, KineticRenderer<T>> pick) {
        event.registerBlockEntityRenderer(type, ctx -> new Dispatch<>(pick));
    }

    /** 一个方块实体类型下有几种方块（大小水车、水泵 / 海水泵…）：按方块挑渲染器，没有就不画。 */
    static final class Dispatch<T extends BlockEntity & Spinning> implements BlockEntityRenderer<T> {
        private final Function<T, KineticRenderer<T>> pick;

        Dispatch(Function<T, KineticRenderer<T>> pick) {
            this.pick = pick;
        }

        @Override
        public void render(T be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            KineticRenderer<T> r = pick.apply(be);
            if (r != null) r.render(be, partial, pose, buffers, light, overlay);
        }

        @Override
        public AABB getRenderBoundingBox(T be) {
            KineticRenderer<T> r = pick.apply(be);
            return r != null ? r.getRenderBoundingBox(be) : new AABB(be.getBlockPos());
        }

        @Override
        public boolean shouldRenderOffScreen(T be) {
            KineticRenderer<T> r = pick.apply(be);
            return r != null && r.shouldRenderOffScreen(be);
        }

        @Override
        public int getViewDistance() {
            return 96;
        }
    }
}

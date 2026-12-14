package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.EnergyStorageBlock;
import io.github.muxue1230.mi.machines.power.WaterWheelBlock;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static io.github.muxue1230.mi.neoforge.client.KineticRenderer.Part;
import static io.github.muxue1230.mi.neoforge.client.KineticRenderer.model;

/**
 * 所有会动的方块的渲染器：方块模型只画不动的部分，会动的部件是单独的模型，由 {@link KineticRenderer} 按转速画。
 * 部件模型在类加载时就收进 {@link KineticRenderer#MODELS}，所以注册附加模型之前要先碰一下这个类（{@link #MODELS_READY}）。
 */
public final class KineticRenderers {
    private KineticRenderers() {}

    /** 小水车：轮子绕模型 y 轴（轮轴）转。 */
    static final KineticRenderer<WaterWheelBlock.WheelBlockEntity> WATER_WHEEL = KineticRenderer.<WaterWheelBlock.WheelBlockEntity>builder()
            .part(Part.rotate(model("water_wheel_rotor"), 8, 8, 8, Direction.Axis.Y, 1))
            .build();
    /** 大水车：轮径 3 格，渲染范围要放大。 */
    static final KineticRenderer<WaterWheelBlock.WheelBlockEntity> LARGE_WATER_WHEEL = KineticRenderer.<WaterWheelBlock.WheelBlockEntity>builder()
            .part(Part.rotate(model("large_water_wheel_rotor"), 8, 8, 8, Direction.Axis.Y, 1))
            .reach(1.0)
            .build();
    /** 飞轮：轮盘绕模型 x 轴转，轴心在 (8, 9, 8)。 */
    static final KineticRenderer<EnergyStorageBlock.StorageBlockEntity> FLYWHEEL = KineticRenderer.<EnergyStorageBlock.StorageBlockEntity>builder()
            .part(Part.rotate(model("flywheel_rotor"), 8, 9, 8, Direction.Axis.X, 1))
            .build();

    /** 碰一下这个类，保证上面的部件模型都已收进列表。 */
    public static final Runnable MODELS_READY = () -> {};

    static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(MiPower.WATER_WHEEL_BLOCK_ENTITY.get(), ctx -> new WheelDispatch());
        event.registerBlockEntityRenderer(MiPower.STORAGE_BLOCK_ENTITY.get(), ctx -> new StorageDispatch());
    }

    /** 大小水车共用一个方块实体类型：按方块挑渲染器。 */
    static final class WheelDispatch implements net.minecraft.client.renderer.blockentity.BlockEntityRenderer<WaterWheelBlock.WheelBlockEntity> {
        private static KineticRenderer<WaterWheelBlock.WheelBlockEntity> of(WaterWheelBlock.WheelBlockEntity be) {
            return be.getBlockState().getBlock() instanceof WaterWheelBlock w && w.large() ? LARGE_WATER_WHEEL : WATER_WHEEL;
        }

        @Override
        public void render(WaterWheelBlock.WheelBlockEntity be, float partial, com.mojang.blaze3d.vertex.PoseStack pose,
                           net.minecraft.client.renderer.MultiBufferSource buffers, int light, int overlay) {
            of(be).render(be, partial, pose, buffers, light, overlay);
        }

        @Override
        public net.minecraft.world.phys.AABB getRenderBoundingBox(WaterWheelBlock.WheelBlockEntity be) {
            return of(be).getRenderBoundingBox(be);
        }

        @Override
        public boolean shouldRenderOffScreen(WaterWheelBlock.WheelBlockEntity be) {
            return of(be).shouldRenderOffScreen(be);
        }

        @Override
        public int getViewDistance() {
            return 96;
        }
    }

    /** 储能方块共用一个方块实体类型：只有飞轮转，超级电容不画动件。 */
    static final class StorageDispatch implements net.minecraft.client.renderer.blockentity.BlockEntityRenderer<EnergyStorageBlock.StorageBlockEntity> {
        @Override
        public void render(EnergyStorageBlock.StorageBlockEntity be, float partial, com.mojang.blaze3d.vertex.PoseStack pose,
                           net.minecraft.client.renderer.MultiBufferSource buffers, int light, int overlay) {
            if (be.getBlockState().is(MiPower.FLYWHEEL.get())) FLYWHEEL.render(be, partial, pose, buffers, light, overlay);
        }

        @Override
        public int getViewDistance() {
            return 96;
        }
    }
}

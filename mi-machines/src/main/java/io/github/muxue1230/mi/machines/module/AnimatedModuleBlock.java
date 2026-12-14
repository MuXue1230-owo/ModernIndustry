package io.github.muxue1230.mi.machines.module;

import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.anim.Spin;
import io.github.muxue1230.mi.machines.anim.Spinning;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 带动画的模块（车、铣、钻、磨床和搅拌器）：方块模型是机床本体，刀具 / 卡盘 / 砂轮 / 桨叶是单独的部件模型，
 * 所在结构运行时（方块状态 active）由客户端渲染器按 {@link #rpm()} 转。方块实体只在客户端记相位，不存数据、不 tick。
 */
public class AnimatedModuleBlock extends MachineModuleBlock implements EntityBlock {
    private final float rpm;

    public AnimatedModuleBlock(Properties properties, ResourceLocation type, Map<StructureCapability, Long> capabilities, float rpm) {
        super(properties, type, capabilities);
        this.rpm = rpm;
    }

    /** 结构运行时部件的转速（动画用）。 */
    public float rpm() {
        return rpm;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ModuleBlockEntity(pos, state);
    }

    public static class ModuleBlockEntity extends BlockEntity implements Spinning {
        private final Spin spin = new Spin();

        public ModuleBlockEntity(BlockPos pos, BlockState state) {
            super(MiBlocks.ANIMATED_MODULE_ENTITY.get(), pos, state);
        }

        @Override
        public Spin spin() {
            return spin;
        }

        @Override
        public float animRpm() {
            BlockState s = getBlockState();
            return s.getBlock() instanceof AnimatedModuleBlock b && s.hasProperty(MiBlockStateProperties.ACTIVE)
                    && s.getValue(MiBlockStateProperties.ACTIVE) ? b.rpm() : 0;
        }
    }
}

package io.github.muxue1230.mi.multiblock.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.PushReaction;

/** 结构方块（外壳、耐火砖、钢结构框架……），带 formed / active 外观属性；禁止活塞或运动结构推动。 */
public class CasingBlock extends Block {
    public CasingBlock(Properties properties) {
        super(properties.pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any()
                .setValue(MiBlockStateProperties.FORMED, false)
                .setValue(MiBlockStateProperties.ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MiBlockStateProperties.FORMED, MiBlockStateProperties.ACTIVE);
    }
}

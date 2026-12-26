package io.github.muxue1230.mi.machines.effect;

import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/** 具体设施的控制器：运行中按设施类型发光、冒粒子、出环境音（{@link MachineEffects}）。 */
public class MachineControllerBlock extends ControllerBlock {
    private final MachineEffects.Kind kind;
    private final String name;

    public MachineControllerBlock(Properties properties, MachineEffects.Kind kind) {
        this(properties, kind, "");
    }

    /** name：控制器的注册名，用来挑这台设施专门的环境音。 */
    public MachineControllerBlock(Properties properties, MachineEffects.Kind kind, String name) {
        super(properties.lightLevel(s -> s.getValue(MiBlockStateProperties.ACTIVE) ? kind.light : 0));
        this.kind = kind;
        this.name = name;
    }

    public MachineEffects.Kind kind() {
        return kind;
    }

    public String machineName() { return name; }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(MiBlockStateProperties.ACTIVE)) {
            MachineEffects.animate(kind, name, level, pos, state.getValue(HorizontalDirectionalBlock.FACING), random);
        }
    }
}

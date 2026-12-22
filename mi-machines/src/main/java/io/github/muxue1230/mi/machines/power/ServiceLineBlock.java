package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Normal electric cables and heat pipes. Superconductors and breakers keep their special rules. */
public final class ServiceLineBlock extends LineBlock implements EntityBlock {
    public ServiceLineBlock(Properties properties, EnergyMedium medium, @Nullable VoltageTier tier, double ohms) {
        super(properties, medium, tier, ohms);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Section(pos, state);
    }

    public static final class Section extends ServiceEntity {
        public Section(BlockPos pos, BlockState state) {
            super(MiPower.LINE_SECTION.get(), pos, state);
        }
    }
}

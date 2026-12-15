package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 断路器（主规格 6.2 保护装置）：串在 LV / MV 电缆里的一格。所在网络的传输功率超过整定值就跳闸断开，
 * 空手右键合闸；扳手右键切换整定值 25% / 50% / 75% / 100% 回路容量。
 */
public class BreakerBlock extends LineBlock {
    public static final BooleanProperty OPEN = BooleanProperty.create("open");
    public static final IntegerProperty SETTING = IntegerProperty.create("setting", 0, 3);

    /** 直流断路器（主规格 4.6）：普通交流断路器装在直流电网里不算保护装置（直流没有过零点，难以开断）。 */
    private final boolean dc;

    public BreakerBlock(Properties properties, VoltageTier tier) {
        this(properties, tier, false);
    }

    public BreakerBlock(Properties properties, VoltageTier tier, boolean dc) {
        super(properties, EnergyMedium.ELECTRIC, tier, 0.0001);
        this.dc = dc;
        registerDefaultState(defaultBlockState().setValue(OPEN, false).setValue(SETTING, 3));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(OPEN, SETTING);
    }

    @Override
    public boolean connects(BlockState state, Direction side) {
        return !state.getValue(OPEN);
    }

    public boolean dc() {
        return dc;
    }

    /** 对这种电网是否有保护作用：直流断路器交直流都能开断，交流断路器只能开断交流（电网未定时也算）。 */
    public boolean protects(io.github.muxue1230.mi.api.energy.@org.jetbrains.annotations.Nullable CurrentType grid) {
        return dc || grid != io.github.muxue1230.mi.api.energy.CurrentType.DC;
    }

    /** 整定值 W。 */
    public long tripPower(BlockState state) {
        return tier().lineCapacity() * (state.getValue(SETTING) + 1) / 4;
    }

    /** 跳闸：断开并让网络重建。 */
    /**
     * 合闸（主规格 4.6 同期）：两侧是两个带电的交流系统时先比相角、频率、电压。
     * 旁边有同期继电器且条件不满足：拒绝合闸；没有继电器：照样合上，并入一方按相角差受损。
     * @return 是否合上
     */
    public static boolean tryClose(ServerLevel level, BlockPos pos, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.player.Player player) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BreakerBlock) || !state.getValue(OPEN)) return false;
        GridSync.Check c = GridSync.across(level, pos);
        if (c != null && !c.ok() && GridSync.hasSyncRelay(level, pos)) {
            if (player != null) player.displayClientMessage(Component.translatable("mi.sync.refused",
                    String.format(java.util.Locale.ROOT, "%.1f", c.phase()), String.format(java.util.Locale.ROOT, "%.2f", c.frequency()),
                    String.format(java.util.Locale.ROOT, "%.1f", c.voltage() * 100)), true);
            level.playSound(null, pos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 1f, 1f);
            return false;
        }
        if (c != null && !c.ok()) {
            GridSync.close(level, pos);
            io.github.muxue1230.mi.machines.effect.MachineEffects.burst(level, pos, true);
            level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.8f, 0.7f);
            if (player != null) player.displayClientMessage(Component.translatable("mi.sync.unsynchronized",
                    String.format(java.util.Locale.ROOT, "%.0f", Math.abs(c.phase()))), true);
        } else if (player != null) {
            player.displayClientMessage(Component.translatable("mi.breaker.closed"), true);
        }
        level.playSound(null, pos, io.github.muxue1230.mi.core.registry.MiSounds.BREAKER_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
        level.setBlock(pos, state.setValue(OPEN, false), 3);
        LineNetworks.get(level).invalidate(pos);
        return true;
    }

    public void trip(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BreakerBlock) || s.getValue(OPEN)) return;
        level.setBlock(pos, s.setValue(OPEN, true), 3);
        level.playSound(null, pos, io.github.muxue1230.mi.core.registry.MiSounds.BREAKER_TRIP.get(), SoundSource.BLOCKS, 1f, 1f);
        io.github.muxue1230.mi.machines.effect.MachineEffects.burst(level, pos, false);
        LineNetworks.get(level).invalidate(pos);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(MiMultiblock.WRENCH.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel sl) {
            BlockState next = state.setValue(SETTING, (state.getValue(SETTING) + 1) % 4);
            sl.setBlock(pos, next, 3);
            player.displayClientMessage(Component.translatable("mi.breaker.setting", tripPower(next) / 1000), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl) {
            if (state.getValue(OPEN)) {
                tryClose(sl, pos, player);
            } else {
                player.displayClientMessage(Component.translatable("mi.breaker.status", tripPower(state) / 1000), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

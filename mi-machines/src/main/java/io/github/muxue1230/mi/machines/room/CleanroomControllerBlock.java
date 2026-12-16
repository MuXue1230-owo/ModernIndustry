package io.github.muxue1230.mi.machines.room;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.power.EnergyEndpoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 洁净室控制器（空间式结构，框架规格 3.4）：嵌在墙里，正面朝向房间内部。从正面那格开始按格泛洪，
 * 碰到 {@code #mi:cleanroom_walls}（洁净墙板、洁净玻璃、洁净过滤单元、关着的铁门）就停。
 * 泛洪走通用房间框架（{@link io.github.muxue1230.mi.api.room.RoomScanner}），墙体、体积和边长上限读结构 JSON
 * {@code data/mi/mi/structure/cleanroom.json}（{@code kind: spatial}），默认每 tick 2048 格、体积 32768、边长 64。
 * 封闭后登记为 {@code mi:cleanroom} 房间，洁净度通过房间属性 {@code mi:cleanliness} 给到房间里的设施。
 * <p>
 * 封闭、通电（每立方米 5 W，最少 100 W）后，经过 30 秒换气，房间里的设施得到洁净度加成：
 * 每台过滤单元每 128 立方米 +1，最多 +4，与设施自己的过滤单元相加。
 */
public class CleanroomControllerBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final com.mojang.serialization.MapCodec<CleanroomControllerBlock> CODEC = simpleCodec(CleanroomControllerBlock::new);
    public static final TagKey<Block> WALLS = TagKey.create(Registries.BLOCK, MiConstants.id("cleanroom_walls"));
    public static final int MAX_VOLUME = 32768;
    public static final int MAX_EDGE = 64;
    public static final int CELLS_PER_TICK = 2048;
    public static final int RESCAN = 100;
    public static final int PURGE_TICKS = 600;
    public static final int MAX_BONUS = 4;
    /** 数据包里没有 cleanroom 空间式结构时的默认房间类型。 */
    public static final io.github.muxue1230.mi.api.room.RoomType DEFAULT_TYPE =
            io.github.muxue1230.mi.api.room.RoomType.of(MiConstants.id("cleanroom"), s -> s.is(WALLS));

    public CleanroomControllerBlock(Properties properties) {
        super(properties.pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(BlockStateProperties.POWERED, false));
    }

    @Override
    protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, BlockStateProperties.POWERED);
    }

    /** 从外面对着墙放：正面朝玩家看的方向，也就是房间里面。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RoomBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof RoomBlockEntity r) r.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof RoomBlockEntity r) player.displayClientMessage(r.statusText(), false);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) io.github.muxue1230.mi.api.MiApi.rooms().withdraw(level, pos);
        super.onRemove(state, level, pos, newState, moved);
    }

    /** 墙：标签里的方块；门和活板门开着就算漏。 */
    public static boolean isWall(BlockState s) {
        if (!s.is(WALLS)) return false;
        return !s.hasProperty(BlockStateProperties.OPEN) || !s.getValue(BlockStateProperties.OPEN);
    }

    public static class RoomBlockEntity extends BlockEntity implements EnergyEndpoint {
        public enum Result { SCANNING, SEALED, LEAK, TOO_BIG }

        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, 200_000, 200_000, 200_000);
        // 正在进行的扫描（通用房间框架，类型取结构 JSON data/mi/mi/structure/cleanroom.json）
        private @Nullable io.github.muxue1230.mi.api.room.RoomScanner scanner;
        // 上一次扫描的结论
        private Result result = Result.SCANNING;
        private int volume, filters, purged, nextScan;
        private boolean powered;

        public RoomBlockEntity(BlockPos pos, BlockState state) {
            super(MiBlocks.CLEANROOM_CONTROLLER_ENTITY.get(), pos, state);
        }

        public Result result() { return result; }
        public int volume() { return volume; }
        public int filters() { return filters; }

        /** 当前给出的洁净度加成。 */
        public int bonus() {
            if (result != Result.SEALED || !powered || purged < PURGE_TICKS || volume == 0) return 0;
            return Math.min(MAX_BONUS, filters * 128 / volume);
        }

        long powerDraw() {
            return Math.max(100, 5L * volume);
        }

        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.LV; }
        @Override public CurrentType currentType() { return CurrentType.AC; }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }
        @Override public long demand() { return electric.capacity() - electric.stored(); }

        @Override
        public long accept(long joules, double rpm) {
            electric.resetTick();
            long n = electric.insert(joules, false);
            if (n > 0) setChanged();
            return n;
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        void tick(ServerLevel level) {
            if (scanner == null && --nextScan <= 0) startScan();
            if (scanner != null) {
                var r = scanner.step(level);
                switch (r) {
                    case SEALED -> finish(Result.SEALED);
                    case LEAK -> finish(Result.LEAK);
                    case TOO_BIG -> finish(Result.TOO_BIG);
                    case SCANNING -> {}
                }
            }
            electric.resetTick();
            long need = result == Result.SEALED ? powerDraw() / 20 : 0;
            boolean fed = need > 0 && electric.stored() >= need;
            if (fed) electric.extract(need, false);
            powered = fed;
            if (result == Result.SEALED && powered) purged = Math.min(PURGE_TICKS, purged + 1);
            else if (result != Result.SCANNING) purged = 0; // 读档后第一次扫描完成前保留换气进度
            BlockState s = getBlockState();
            boolean lit = bonus() > 0;
            if (s.getValue(BlockStateProperties.POWERED) != lit) level.setBlock(worldPosition, s.setValue(BlockStateProperties.POWERED, lit), 3);
        }

        /** 这个控制器的房间类型：数据包里以它为控制器的空间式结构，没有时用内置默认值。 */
        public io.github.muxue1230.mi.api.room.RoomType roomType() {
            return io.github.muxue1230.mi.api.MiApi.rooms().typeFor(getBlockState().getBlock()).orElse(DEFAULT_TYPE);
        }

        private void startScan() {
            BlockPos start = worldPosition.relative(getBlockState().getValue(FACING));
            scanner = new io.github.muxue1230.mi.api.room.RoomScanner(roomType(), worldPosition, start);
        }

        private void finish(Result r) {
            if (r != Result.SEALED) purged = 0;
            result = r;
            var rooms = io.github.muxue1230.mi.api.MiApi.rooms();
            if (r == Result.SEALED && scanner != null) {
                volume = scanner.volume();
                filters = scanner.countWalls(level, st -> st.is(MiBlocks.HEPA_FILTER.get()));
                rooms.publish(level, scanner.toRoom(key -> key.equals(io.github.muxue1230.mi.api.room.RoomApi.CLEANLINESS) ? bonus() : Double.NaN));
            } else {
                volume = 0;
                filters = 0;
                rooms.withdraw(level, worldPosition);
            }
            scanner = null;
            nextScan = RESCAN;
            setChanged();
        }

        public Component statusText() {
            return switch (result) {
                case SCANNING -> Component.translatable("mi.cleanroom.scanning");
                case LEAK -> Component.translatable("mi.cleanroom.leak");
                case TOO_BIG -> Component.translatable("mi.cleanroom.too_big", roomType().maxVolume(), roomType().maxEdge());
                case SEALED -> Component.translatable("mi.cleanroom.sealed", volume, filters, bonus(),
                        powered ? Component.translatable(purged < PURGE_TICKS ? "mi.cleanroom.purging" : "mi.cleanroom.ready", (PURGE_TICKS - purged) / 20)
                                : Component.translatable("mi.cleanroom.no_power", powerDraw()));
            };
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
            tag.putInt("purged", purged);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            electric.load(tag);
            purged = tag.getInt("purged");
        }
    }
}

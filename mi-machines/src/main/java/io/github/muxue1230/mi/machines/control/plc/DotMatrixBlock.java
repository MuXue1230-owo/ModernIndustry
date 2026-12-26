package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** A passive panel. No inventory, retained state, program or software renderer lives here. */
public final class DotMatrixBlock extends Block implements EntityBlock {
    static final int PERIOD = 4;
    public static Consumer<Panel> open = panel -> {};

    public DotMatrixBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HORIZONTAL_FACING, Direction.NORTH));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HORIZONTAL_FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(HORIZONTAL_FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(HORIZONTAL_FACING, rotation.rotate(state.getValue(HORIZONTAL_FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(HORIZONTAL_FACING)));
    }

    @Override public Panel newBlockEntity(BlockPos pos, BlockState state) { return new Panel(pos, state); }

    @Override public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != MiControl.DOT_MATRIX_BLOCK_ENTITY.get()) return null;
        return (world, pos, block, entity) -> {
            if (entity instanceof Panel panel && world instanceof ServerLevel server) panel.tick(server);
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof Panel panel)) return InteractionResult.PASS;
        boolean toggle = player.isShiftKeyDown() && player.getMainHandItem().isEmpty();
        if (level instanceof ServerLevel server) {
            var host = panel.controller(server);
            if (host == null) {
                player.displayClientMessage(Component.translatable("mi.matrix.link"), true);
            } else if (toggle) {
                if (player.isSpectator() || !player.mayBuild() || !server.mayInteract(player, pos)
                        || !server.mayInteract(player, host.getBlockPos())) return InteractionResult.FAIL;
                host.setDebugEnabled(!host.debugEnabled());
                panel.sample(server, host);
                String status = panel.frame.direct()
                        ? (host.debugEnabled() ? "mi.matrix.pin_on" : "mi.matrix.pin_off")
                        : (host.debugEnabled() ? "mi.matrix.enabled" : "mi.matrix.disabled");
                player.displayClientMessage(Component.translatable(status), true);
            } else {
                panel.sample(server, host);
                if (!panel.frame.connected()) player.displayClientMessage(Component.translatable(
                        host.debugEnabled() ? "mi.matrix.signal" : "mi.matrix.disabled"), true);
            }
        } else if (!toggle && panel.frame.connected()) open.accept(panel);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static final class Panel extends BlockEntity {
        private DisplayFrame frame = DisplayFrame.DARK, previous = DisplayFrame.DARK;
        private long next;
        private boolean input;

        public boolean hasInput() { return input; }

        public Panel(BlockPos pos, BlockState state) {
            super(MiControl.DOT_MATRIX_BLOCK_ENTITY.get(), pos, state);
        }

        public DisplayFrame frame() { return frame; }

        /** Prefer the rear connector. A single other adjacent controller is unambiguous. */
        public @Nullable PlcBlockEntity controller(ServerLevel level) {
            var rear = getBlockState().getValue(HORIZONTAL_FACING).getOpposite();
            var behind = worldPosition.relative(rear);
            if (level.isLoaded(behind) && level.getBlockEntity(behind) instanceof PlcBlockEntity host) return host;
            PlcBlockEntity result = null;
            for (var face : Direction.values()) {
                if (face == rear) continue;
                var at = worldPosition.relative(face);
                if (level.isLoaded(at) && level.getBlockEntity(at) instanceof PlcBlockEntity host) {
                    if (result != null) return null;
                    result = host;
                }
            }
            return result;
        }

        private void tick(ServerLevel level) {
            if (level.getGameTime() >= next) sample(level, controller(level));
        }

        private void sample(ServerLevel level, @Nullable PlcBlockEntity host) {
            long now = level.getGameTime();
            next = now + PERIOD;
            var scan = host == null ? DisplayFrame.DARK : host.scanout(now);
            var rack = scan.connected() && host != null ? host.onlineRack(level) : null;
            boolean available = rack != null && rack.keyboard() != null;
            if (frame.same(scan) && input == available) return;
            input = available;
            previous = frame;
            frame = scan;
            var state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }

        private CompoundTag packet(@Nullable DisplayFrame previous) {
            var data = frame.packet(previous);
            if (input) data.putBoolean("hid", true);
            return data;
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return packet(null); }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this, (entity, registries) -> packet(previous));
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (level != null && level.isClientSide) {
                frame = frame.receive(tag);
                input = tag.getBoolean("hid");
            }
        }
    }
}

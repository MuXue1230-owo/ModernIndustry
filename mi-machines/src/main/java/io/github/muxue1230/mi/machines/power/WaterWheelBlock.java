package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 水车（主规格 4.1 机械能的典型来源之一，不用燃料）：轮轴有方向（放置时点哪个面，轴就朝哪个方向）。
 * <p>小水车看轮子四周（和轴垂直的 4 个面）贴着的水，大水车（轮径 3 格）看轮子扫过的那一圈 8 格：
 * 每一格流水沿轮子切线方向的分量算一格，顺转记 +1、逆转记 −1，加起来的净格数决定功率和转向
 * （两边的水对着冲会抵消）；沿轴向流、静止的水源都不算。
 * 小水车每格 500 W（最多 4 格 2 kW），大水车每格 750 W（最多 8 格 6 kW）；轴口都是 60 rpm（内置增速）。
 * 大水车扫过的格子里有实心方块就卡住不转。
 */
public class WaterWheelBlock extends Block implements EntityBlock {
    public static final long POWER_PER_FACE = 500;
    public static final int MAX_FACES = 4;
    public static final long RATED_POWER = POWER_PER_FACE * MAX_FACES;
    public static final long LARGE_POWER_PER_CELL = 750;
    public static final int LARGE_MAX_CELLS = 8;
    public static final double RPM = 60;

    private final boolean large;

    public WaterWheelBlock(Properties properties) {
        this(properties, false);
    }

    public WaterWheelBlock(Properties properties, boolean large) {
        super(properties);
        this.large = large;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
    }

    public boolean large() {
        return large;
    }

    public long powerPerCell() {
        return large ? LARGE_POWER_PER_CELL : POWER_PER_FACE;
    }

    public int maxCells() {
        return large ? LARGE_MAX_CELLS : MAX_FACES;
    }

    public long ratedPower() {
        return powerPerCell() * maxCells();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // 点在哪个面上，轮轴就朝哪个方向（和传动轴一样）；点在顶面 / 底面时按视线方向横放
        Direction.Axis a = ctx.getClickedFace().getAxis();
        if (a == Direction.Axis.Y && ctx.getPlayer() != null && !ctx.getPlayer().isShiftKeyDown()) {
            a = ctx.getHorizontalDirection().getAxis();
        }
        return defaultBlockState().setValue(BlockStateProperties.AXIS, a);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return RotatedPillarBlock.rotatePillar(state, rotation);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WheelBlockEntity(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.block();
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof WheelBlockEntity w) w.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof WheelBlockEntity w) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %d W, %.0f rpm%s", w.power(), w.rpm(), w.jammed ? " ×" : "")), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 和轴垂直的 4 个方向（小水车看这 4 个面）。 */
    static Direction[] around(Direction.Axis axis) {
        return java.util.Arrays.stream(Direction.values()).filter(d -> d.getAxis() != axis).toArray(Direction[]::new);
    }

    /**
     * 一格水对轮子转动的贡献：流向在该处切线方向（轴 × 半径）上的分量，正为顺转（绕轴正方向右手转），
     * 返回 +1 / −1 / 0。
     */
    static int push(Level level, BlockPos cell, Direction.Axis axis, int rx, int ry, int rz) {
        FluidState f = level.getFluidState(cell);
        // 只算流动的水（水源不流，静水不推轮子）
        if (!f.is(FluidTags.WATER) || f.isSource()) return 0;
        Vec3 flow = f.getFlow(level, cell);
        if (flow.lengthSqr() < 1e-6) return 0;
        Vec3 a = switch (axis) {
            case X -> new Vec3(1, 0, 0);
            case Y -> new Vec3(0, 1, 0);
            case Z -> new Vec3(0, 0, 1);
        };
        Vec3 t = a.cross(new Vec3(rx, ry, rz));
        if (t.lengthSqr() < 1e-6) return 0;
        double c = flow.dot(t.normalize());
        return c > 0.1 ? 1 : c < -0.1 ? -1 : 0;
    }

    /** 净推力格数（带正负）；大水车扫过的格子有实心方块返回 null（卡住）。 */
    public @Nullable Integer netPush(Level level, BlockPos pos, Direction.Axis axis) {
        int sum = 0;
        if (!large) {
            for (Direction d : around(axis)) {
                sum += push(level, pos.relative(d), axis, d.getStepX(), d.getStepY(), d.getStepZ());
            }
            return Math.max(-MAX_FACES, Math.min(MAX_FACES, sum));
        }
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                int rx, ry, rz;
                switch (axis) {
                    case X -> { rx = 0; ry = i; rz = j; }
                    case Y -> { rx = i; ry = 0; rz = j; }
                    default -> { rx = i; ry = j; rz = 0; }
                }
                BlockPos cell = pos.offset(rx, ry, rz);
                BlockState s = level.getBlockState(cell);
                if (!s.getFluidState().is(FluidTags.WATER) && !s.canBeReplaced() && !s.getCollisionShape(level, cell).isEmpty()) {
                    return null;
                }
                sum += push(level, cell, axis, rx, ry, rz);
            }
        }
        return Math.max(-LARGE_MAX_CELLS, Math.min(LARGE_MAX_CELLS, sum));
    }

    public static class WheelBlockEntity extends BlockEntity implements EnergyEndpoint, io.github.muxue1230.mi.core.gui.GuiDevice,
            io.github.muxue1230.mi.machines.anim.Spinning {
        final EnergyBuffer shaft;
        /** 净推力格数（带正负，正为绕轴正向转）；-99 表示还没算过。 */
        int pushCells = -99;
        boolean jammed;
        private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();
        private float clientRpm;

        public WheelBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.WATER_WHEEL_BLOCK_ENTITY.get(), pos, state);
            long rated = state.getBlock() instanceof WaterWheelBlock w ? w.ratedPower() : RATED_POWER;
            shaft = new EnergyBuffer(EnergyMedium.MECHANICAL, null, rated, rated, rated);
        }

        private WaterWheelBlock wheel() {
            return (WaterWheelBlock) getBlockState().getBlock();
        }

        /** 有效格数（净推力的绝对值）。 */
        public int faces() {
            return pushCells == -99 ? 0 : Math.abs(pushCells);
        }

        /** 转向：+1 / −1，不转为 0。 */
        public int direction() {
            return pushCells == -99 ? 0 : Integer.signum(pushCells);
        }

        public boolean jammed() {
            return jammed;
        }

        public long power() {
            return faces() * wheel().powerPerCell();
        }

        @Override
        public io.github.muxue1230.mi.machines.anim.Spin spin() {
            return spin;
        }

        /** 看着的转速：小水车每格 8 rpm，大水车每格 3 rpm（轮子大，转得慢）。 */
        @Override
        public float animRpm() {
            return clientRpm;
        }

        float visualRpm() {
            if (pushCells == -99) return 0;
            float v = pushCells * (wheel().large() ? 3f : 8f);
            // 模型按轮轴沿 y 画；轴沿 z 时方块状态把模型 +y 转到世界 −z，转向要反过来才和水流一致
            return getBlockState().getValue(BlockStateProperties.AXIS) == Direction.Axis.Z ? -v : v;
        }

        @Override
        public net.minecraft.nbt.CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return io.github.muxue1230.mi.machines.anim.Spin.syncTag(visualRpm());
        }

        @Override
        public @Nullable net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public double rpm() {
            return faces() > 0 ? RPM : 0;
        }

        @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
        @Override public @Nullable VoltageTier tier() { return null; }
        @Override public boolean isProducer() { return true; }
        @Override public long available() { return shaft.stored(); }
        @Override public long extract(long joules) {
            shaft.resetTick();
            long n = shaft.extract(joules, false);
            if (n > 0) setChanged();
            return n;
        }
        @Override public long ratedPower() { return wheel().ratedPower(); }
        /** 水车转得慢、扭矩大：堵转扭矩 = 2 × 额定扭矩。 */
        @Override public double maxTorque() { return 2 * wheel().ratedPower() / EnergyEndpoint.radPerSecond(RPM); }
        @Override public long demand() { return 0; }
        @Override public long accept(long joules, double rpm) { return 0; }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.bar(Component.translatable("mi.gui.shaft"), (double) shaft.stored() / shaft.capacity(), 0xFFB0703A,
                    Component.literal(String.format(Locale.ROOT, "%,d / %,d J", shaft.stored(), shaft.capacity())));
            out.value(Component.translatable("mi.gui.water_faces"), jammed ? "×" : faces() + " / " + wheel().maxCells());
            out.value(Component.translatable("mi.gui.rpm"), String.format(Locale.ROOT, "%.0f", rpm()));
            out.value(Component.translatable("mi.gui.power"), String.format(Locale.ROOT, "%,d W", power()));
        }

        void tick(ServerLevel level) {
            shaft.resetTick();
            if (pushCells == -99 || level.getGameTime() % 20 == Math.floorMod(worldPosition.hashCode(), 20)) {
                Integer n = wheel().netPush(level, worldPosition, getBlockState().getValue(BlockStateProperties.AXIS));
                boolean j = n == null;
                int v = j ? 0 : n;
                if (v != pushCells || j != jammed) {
                    pushCells = v;
                    jammed = j;
                    setChanged();
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            long gen = power() / 20;
            if (gen > 0) shaft.insert(gen, false);
            if (shaft.stored() > 0) {
                EnergyEndpoints.feedAdjacent(level, worldPosition, this);
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.MECHANICAL);
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            CompoundTag s = new CompoundTag();
            shaft.save(s);
            tag.put("shaft", s);
            tag.putInt("net", pushCells);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (io.github.muxue1230.mi.machines.anim.Spin.isSync(tag)) {
                clientRpm = tag.getFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY);
                return;
            }
            shaft.load(tag.getCompound("shaft"));
            // 旧存档只有 faces（没有转向）：重新算一遍
            pushCells = tag.contains("net") ? tag.getInt("net") : -99;
        }
    }
}

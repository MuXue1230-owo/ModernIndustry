package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 温差发电模块（规格 4.4 烈焰 = 硅锗类高温热电材料）：贴在高温设施外壁或热流体口上，
 * 把穿过它散掉的废热按 6% 转成直流电（现实热电效率的量级），不吃设施自己的热。
 * 通过模块的热流 = 10 W/K × 温差（热面取贴着的最热一面，冷面是环境 20 °C，温差最多按 1200 K 算），
 * 1000 °C 的炉壁上约 590 W。输出直流 LV，接交流电网要经逆变柜。
 */
public class ThermoelectricBlock extends Block implements EntityBlock {
    public static final double CONDUCTANCE = 10;      // W/K
    public static final double EFFICIENCY = 0.06;
    public static final double MAX_DELTA = 1200;       // K
    public static final long BUFFER = 2_000;           // J

    public ThermoelectricBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ModuleBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof ModuleBlockEntity b) b.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ModuleBlockEntity be) {
            player.displayClientMessage(Component.translatable("mi.thermoelectric.status",
                    String.format(Locale.ROOT, "%.0f", be.hotSide), String.format(Locale.ROOT, "%.0f", be.power)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 热面温度 °C：贴着的流体口里流体的温度，或贴着的已成型设施的 temperature 数据点，取最热的；都没有为环境温度。 */
    public static double hotSide(ServerLevel level, BlockPos pos) {
        double wall = wallTemperature(level, pos);
        var component = hottestPart(level, pos, wall);
        return component == null ? wall : component.service().temperature(level.getGameTime());
    }

    /** Unlike pre-existing furnace walls, a component is a finite heat reservoir. */
    private static @Nullable ServiceEntity hottestPart(ServerLevel level, BlockPos pos, double wall) {
        if (!ServiceProfile.enabled()) return null;
        ServiceEntity hottest = null;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!level.isLoaded(n) || !(level.getBlockEntity(n) instanceof ServiceEntity part)) continue;
            double t = part.service().temperature(level.getGameTime());
            if (t > wall) {
                wall = t;
                hottest = part;
            }
        }
        return hottest;
    }

    private static double wallTemperature(ServerLevel level, BlockPos pos) {
        double ambient = Temperature.toCelsius(Temperature.AMBIENT);
        double hot = ambient;
        var world = StructureWorlds.getIfPresent(level);
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!level.isLoaded(n)) continue;
            double t = Double.NaN;
            if (level.getBlockEntity(n) instanceof FluidPortBlockEntity p && !p.tank().isEmpty()) {
                t = Temperature.toCelsius(p.tank().temperature());
            } else {
                var inst = world == null ? null : world.structureAt(n);
                if (inst != null) t = PlcBlock.PlcBlockEntity.dataPoint(inst.controller(), "temperature");
            }
            if (!Double.isNaN(t)) hot = Math.max(hot, t);
        }
        return hot;
    }

    /** 稳态发电功率 W。 */
    public static double powerAt(double hotCelsius) {
        double delta = Math.clamp(hotCelsius - Temperature.toCelsius(Temperature.AMBIENT), 0, MAX_DELTA);
        return CONDUCTANCE * delta * EFFICIENCY;
    }

    public static class ModuleBlockEntity extends BlockEntity implements EnergyEndpoint {
        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, BUFFER, BUFFER, BUFFER);
        private double hotSide = Temperature.toCelsius(Temperature.AMBIENT);
        private double wall = hotSide;
        private double power;
        private double carry;

        public ModuleBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.THERMOELECTRIC_BLOCK_ENTITY.get(), pos, state);
        }

        public double power() {
            return power;
        }

        public long stored() {
            return electric.stored();
        }

        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.LV; }
        @Override public CurrentType currentType() { return CurrentType.DC; }
        @Override public boolean gridForming() { return false; }
        @Override public boolean isProducer() { return true; }
        @Override public long available() { return electric.stored(); }
        @Override public long demand() { return 0; }
        @Override public long accept(long joules, double rpm) { return 0; }

        @Override
        public long extract(long joules) {
            long n = electric.extract(joules, false);
            if (n > 0) setChanged();
            return n;
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        void tick(ServerLevel level) {
            electric.resetTick();
            if (level.getGameTime() % 20 == 0) wall = wallTemperature(level, worldPosition);
            var part = hottestPart(level, worldPosition, wall);
            if (part == null) {
                hotSide = wall;
                power = powerAt(hotSide);
            } else {
                hotSide = part.service().temperature(level.getGameTime());
                double room = Math.max(0, electric.capacity() - electric.stored() - carry);
                double request = Math.min(room, powerAt(hotSide) / 20) / EFFICIENCY;
                power = part.takeHeat(request) * EFFICIENCY * 20;
            }
            double joules = power / 20 + carry;
            long whole = (long) Math.floor(joules);
            carry = joules - whole;
            if (whole > 0 && electric.insert(whole, false) > 0) setChanged();
            if (ServiceProfile.enabled() && electric.stored() > 0) {
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.ELECTRIC);
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            electric.load(tag);
        }
    }
}

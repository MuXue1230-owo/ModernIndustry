package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.power.LineBlock;
import io.github.muxue1230.mi.machines.power.LineNetworks;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 传感器（主规格 5.4：MVP 的 5 种 + 流量、转速、物品计数、结构状态）：贴在设施控制器、端口、储罐、容器、电缆上，读正对着的那一格。
 * 读数是一个数字，供基础控制器的规则表使用；右键查看当前读数。
 */
public class SensorBlock extends Block implements EntityBlock {
    public enum Kind {
        /** 温度 °C：设施的炉温 / 槽温，或流体口里流体的温度。量程到 600 °C，再高读数停在 600（规格 4.4：高温要换高量程传感器）。 */
        TEMPERATURE("temperature"),
        /** 高量程温度（烈焰热电腿，类似硅锗热电元件）：同上，量程到 1300 °C。 */
        HIGH_TEMPERATURE("high_temperature"),
        /** 超高温（铂铑热电偶，B 型）：同上，量程到 1800 °C。 */
        ULTRA_HIGH_TEMPERATURE("ultra_high_temperature"),
        /** 光学高温计（望远镜，主世界就能做）：隔着炉壁看炉温，只读设施控制器，不读流体口；量程到 1300 °C，精度 10 °C。 */
        PYROMETER("pyrometer"),
        /** 压力 bar：流体口里流体的压力。 */
        PRESSURE("pressure"),
        /** 液位 mB：流体口、储罐里的流体量。 */
        LEVEL("level"),
        /** 库存：容器（箱子、物品口……）里的物品总数。 */
        INVENTORY("inventory"),
        /** 功率 W：电缆 / 传动轴网络的实际传输功率，或能源口的缓冲能量（J）。 */
        POWER("power"),
        /** 流量 mB/s：管道网络上次求解的流量。 */
        FLOW("flow"),
        /** 转速 rpm：传动轴网络的转速。 */
        RPM("rpm"),
        /** 物品计数：传送带、机械臂、漏斗累计送出的件数（读数一直累加，PLC 自己做差）。 */
        COUNTER("counter"),
        /** 结构状态：0 未成型，1 停机，2 空闲，3 运行，4 阻塞，5 故障。 */
        STRUCTURE("structure"),
        /**
         * 振动 mm/s（规格 4.4 幽匿感测体 = 压电加速度计）：贴在设施控制器上，按磨损最重的耗损部件折算振动速度有效值，
         * 新件约 0.5，磨尽约 10.5（磨损越重振动越大）；设施不在运行时为 0。精度 1 mm/s，2 mm/s 以下读 0。
         */
        VIBRATION("vibration"),
        /** 高灵敏振动（回响碎片）：同上，精度 0.01 mm/s，没有 2 mm/s 的门槛，能更早看出磨损趋势。 */
        PRECISE_VIBRATION("precise_vibration");

        public final String id;

        Kind(String id) {
            this.id = id;
        }
    }

    private final Kind kind;

    public SensorBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.FACING);
    }

    /** FACING 指向被测的那一格（放置时点中的那一面的方块）。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.FACING, ctx.getClickedFace().getOpposite());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SensorBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) DataNetwork.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock())) DataNetwork.changed();
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Items.NAME_TAG) || !stack.has(DataComponents.CUSTOM_NAME)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof SensorBlockEntity s) {
            s.setLabel(stack.getHoverName().getString());
            player.displayClientMessage(Component.translatable("mi.data.labeled", s.label()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof SensorBlockEntity s) {
            double v = s.read();
            player.displayClientMessage(Component.literal(s.label() + " = ")
                    .append(Double.isNaN(v) ? Component.translatable("mi.sensor.no_target") : Component.literal(String.format(Locale.ROOT, "%.1f", v))), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class SensorBlockEntity extends BlockEntity implements DataLabeled, io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.core.config.MiConfigurable {
        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            double v = read();
            out.value(Component.translatable("mi.gui.reading"), Double.isNaN(v) ? Component.translatable("mi.sensor.no_target")
                    : Component.literal(String.format(Locale.ROOT, "%.1f", v)));
            out.line(Component.translatable("mi.gui.sensor_hint", label()));
            out.editor(0, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 0) return false;
            setLabel(text);
            return true;
        }

        private String label = "";

        public SensorBlockEntity(BlockPos pos, BlockState state) {
            super(MiControl.SENSOR_BLOCK_ENTITY.get(), pos, state);
        }

        public Kind kind() {
            return ((SensorBlock) getBlockState().getBlock()).kind();
        }

        @Override
        public String label() {
            return label.isEmpty() ? kind().id : label;
        }

        @Override
        public void setLabel(String label) {
            this.label = label == null ? "" : label.trim();
            setChanged();
        }

        /** 当前读数；对面没有可读的东西时为 NaN。 */
        public double read() {
            if (!(level instanceof ServerLevel sl)) return Double.NaN;
            Direction f = getBlockState().getValue(BlockStateProperties.FACING);
            BlockPos target = worldPosition.relative(f);
            if (!sl.isLoaded(target)) return Double.NaN;
            BlockEntity be = sl.getBlockEntity(target);
            Map<String, Double> dp = be instanceof ControllerBlockEntity c ? dataPoints(c) : Map.of();
            if (be instanceof io.github.muxue1230.mi.machines.power.ServiceEntity part && part.service().rating() != null) {
                dp = Map.of("temperature", part.service().temperature(sl.getGameTime()),
                        "power", part.service().lastPower(sl.getGameTime()));
            }
            return switch (kind()) {
                case TEMPERATURE, HIGH_TEMPERATURE, ULTRA_HIGH_TEMPERATURE -> Math.min(maxCelsius(kind()), be instanceof FluidPortBlockEntity p
                        ? (p.tank().isEmpty() ? Temperature.toCelsius(Temperature.AMBIENT) : Temperature.toCelsius(p.tank().temperature()))
                        : dp.getOrDefault("temperature", Double.NaN));
                case PYROMETER -> {
                    double t = dp.getOrDefault("temperature", Double.NaN);
                    yield Double.isNaN(t) ? t : Math.round(Math.min(maxCelsius(Kind.PYROMETER), t) / 10) * 10.0;
                }
                case PRESSURE -> be instanceof FluidPortBlockEntity p
                        ? Units.toBar(p.tank().isEmpty() ? Units.ATMOSPHERE_PA : p.tank().content().pressure())
                        : dp.getOrDefault("pressure", Double.NaN);
                case LEVEL -> be instanceof FluidPortBlockEntity p ? p.tank().amount() : dp.getOrDefault("amount", Double.NaN);
                case INVENTORY -> {
                    var view = MiApi.inventory().view(sl, target, f.getOpposite());
                    yield view.slots() == 0 ? Double.NaN : view.count(s -> true);
                }
                case POWER -> {
                    if (sl.getBlockState(target).getBlock() instanceof LineBlock) {
                        var net = LineNetworks.get(sl).netAt(target);
                        yield net == null ? 0 : net.lastPower();
                    }
                    if (be instanceof EnergyPortBlockEntity ep) yield ep.buffer().stored();
                    yield dp.getOrDefault("power", Double.NaN);
                }
                case FLOW -> {
                    var net = io.github.muxue1230.mi.logistics.pipe.FluidNetworks.get(sl).netAt(target);
                    yield net != null ? net.lastFlow() : dp.getOrDefault("flow", Double.NaN);
                }
                case RPM -> {
                    if (sl.getBlockState(target).getBlock() instanceof LineBlock) {
                        var net = LineNetworks.get(sl).netAt(target);
                        yield net == null ? 0 : net.lastRpm();
                    }
                    yield dp.getOrDefault("rpm", Double.NaN);
                }
                case COUNTER -> be instanceof io.github.muxue1230.mi.api.control.ControlPoint cp ? cp.readControl("COUNT") : Double.NaN;
                case VIBRATION, PRECISE_VIBRATION -> {
                    if (!(be instanceof ControllerBlockEntity c)) yield Double.NaN;
                    yield vibration(c, kind() == Kind.PRECISE_VIBRATION);
                }
                case STRUCTURE -> {
                    if (!(be instanceof ControllerBlockEntity c)) yield Double.NaN;
                    if (c.state() != io.github.muxue1230.mi.api.multiblock.StructureState.FORMED) yield 0;
                    yield switch (c.machine().status()) {
                        case OFF -> 1;
                        case IDLE -> 2;
                        case RUNNING -> 3;
                        case BLOCKED -> 4;
                        case FAULT -> 5;
                    };
                }
            };
        }

        /** 温度类传感器的量程上限 °C；超出量程时读数停在上限。 */
        public static double maxCelsius(Kind kind) {
            return switch (kind) {
                case TEMPERATURE -> 600;
                case HIGH_TEMPERATURE, PYROMETER -> 1300;
                case ULTRA_HIGH_TEMPERATURE -> 1800;
                default -> Double.POSITIVE_INFINITY;
            };
        }

        /** 振动速度有效值 mm/s：0.5 + 10 × 磨损²（ISO 10816 量级：新机 1 以下，报废 10 以上）。 */
        public static double vibration(ControllerBlockEntity c, boolean precise) {
            if (c.state() != io.github.muxue1230.mi.api.multiblock.StructureState.FORMED
                    || c.machine().status() != io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING) return 0;
            double worst = 0;
            if (c.logic() instanceof io.github.muxue1230.mi.api.machine.WearView.Provider p) {
                for (var part : p.wearParts()) worst = Math.max(worst, 1 - part.remaining());
            }
            double v = 0.5 + 10 * worst * worst;
            if (precise) return Math.round(v * 100) / 100.0;
            return v < 2 ? 0 : Math.round(v);
        }

        static Map<String, Double> dataPoints(ControllerBlockEntity c) {
            Map<String, Double> out = new HashMap<>();
            if (c.logic() == null) return out;
            c.logic().writeDataPoints(new DataPointSink() {
                @Override public void put(String name, long value) { out.put(name, (double) value); }
                @Override public void put(String name, double value) { out.put(name, value); }
                @Override public void put(String name, boolean value) { out.put(name, value ? 1.0 : 0.0); }
                @Override public void put(String name, String value) {}
            });
            return out;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("label")) setLabel(tag.getString("label"));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            label = tag.getString("label");
        }
    }
}

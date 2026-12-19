package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 遥测看板（主规格 5.5，T6）：贴着数据线缆，显示玩家选定的信号、历史曲线和报警。只展示数据，不给排产建议。
 * 配置每行一个信号：{@code 设备.字段 [> 上限] [< 下限]}，例如 {@code 高炉1.temperature > 1500}；
 * 另可写 {@code SAMPLE 5s} 设采样间隔（默认 1 秒；单位 t / ms / s / min）。有报警时看板输出 15 级红石。
 */
public class TelemetryBoardBlock extends Block implements EntityBlock {
    public static final int MAX_SIGNALS = 6;
    public static final int HISTORY = 60;

    public TelemetryBoardBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BoardBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof BoardBlockEntity b) b.tick(sl);
        };
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof BoardBlockEntity b && b.alarm ? 15 : 0;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 一条信号：设备名、字段、报警上下限与历史。 */
    public static final class Signal {
        public final String device;
        public final @Nullable String field;
        public final double high;
        public final double low;
        final double[] history = new double[HISTORY];
        int count;
        int head;
        public double last = Double.NaN;

        Signal(String device, @Nullable String field, double high, double low) {
            this.device = device;
            this.field = field;
            this.high = high;
            this.low = low;
        }

        public String name() {
            return field == null ? device : device + "." + field;
        }

        public boolean alarm() {
            return !Double.isNaN(last) && (last > high || last < low);
        }

        void push(double v) {
            last = v;
            history[head] = v;
            head = (head + 1) % HISTORY;
            if (count < HISTORY) count++;
        }

        /** 从旧到新。 */
        public double[] history() {
            double[] out = new double[count];
            for (int i = 0; i < count; i++) out[i] = history[(head - count + i + HISTORY) % HISTORY];
            return out;
        }
    }

    /** 解析看板配置。格式错误的行记到 errors。 */
    public static List<Signal> parse(String text, List<String> errors, int[] sample) {
        List<Signal> out = new ArrayList<>();
        int lineNo = 0;
        for (String raw : text.split("\n")) {
            lineNo++;
            String line = raw.replace('＞', '>').replace('＜', '<').trim();
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash).trim();
            if (line.isEmpty()) continue;
            String[] t = line.split("\\s+");
            try {
                if (t[0].equalsIgnoreCase("SAMPLE")) {
                    String v = t.length > 1 ? t[1].toLowerCase(Locale.ROOT) : "";
                    double sec = v.endsWith("min") ? Double.parseDouble(v.substring(0, v.length() - 3)) * 60
                            : v.endsWith("ms") ? Double.parseDouble(v.substring(0, v.length() - 2)) / 1000
                            : v.endsWith("s") ? Double.parseDouble(v.substring(0, v.length() - 1))
                            : v.endsWith("t") ? Double.parseDouble(v.substring(0, v.length() - 1)) / 20
                            : Double.parseDouble(v);
                    sample[0] = (int) Math.max(5, Math.min(12000, Math.round(sec * 20)));
                    continue;
                }
                if (out.size() >= MAX_SIGNALS) {
                    errors.add(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.telemetry_limit", lineNo, MAX_SIGNALS));
                    continue;
                }
                double high = Double.POSITIVE_INFINITY, low = Double.NEGATIVE_INFINITY;
                for (int i = 1; i < t.length; i += 2) {
                    if (i + 1 >= t.length) throw new IllegalArgumentException();
                    double v = Double.parseDouble(t[i + 1]);
                    switch (t[i]) {
                        case ">" -> high = v;
                        case "<" -> low = v;
                        default -> throw new IllegalArgumentException();
                    }
                }
                int dot = t[0].indexOf('.');
                out.add(dot < 0 ? new Signal(t[0], null, high, low)
                        : new Signal(t[0].substring(0, dot), t[0].substring(dot + 1), high, low));
            } catch (RuntimeException e) {
                errors.add(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.telemetry_syntax", lineNo));
            }
        }
        return out;
    }

    public static class BoardBlockEntity extends BlockEntity implements GuiDevice, DataLabeled, io.github.muxue1230.mi.core.config.MiConfigurable {
        private String config = "";
        private List<Signal> signals = List.of();
        private final List<String> errors = new ArrayList<>();
        private int sampleTicks = 20;
        private boolean alarm;
        private String label = "";
        private long cachedVersion = -1;
        private long cachedAt;
        private List<DataLabeled> devices = List.of();

        public BoardBlockEntity(BlockPos pos, BlockState state) {
            super(MiControl.TELEMETRY_BLOCK_ENTITY.get(), pos, state);
        }

        public void setConfig(String text) {
            config = text;
            errors.clear();
            int[] sample = {20};
            signals = parse(text, errors, sample);
            sampleTicks = sample[0];
            setChanged();
        }

        public List<Signal> signals() {
            return signals;
        }

        public boolean alarm() {
            return alarm;
        }

        public int sampleTicks() {
            return sampleTicks;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public void setLabel(String l) {
            label = l == null ? "" : l.trim();
            setChanged();
            DataNetwork.changed();
        }

        void tick(ServerLevel level) {
            long now = level.getGameTime();
            if (signals.isEmpty() || now % sampleTicks != 0) return;
            if (cachedVersion != DataNetwork.version() || now - cachedAt > 100) {
                devices = DataNetwork.collect(level, worldPosition);
                cachedVersion = DataNetwork.version();
                cachedAt = now;
            }
            boolean any = false;
            for (Signal s : signals) {
                double v = Double.NaN;
                for (DataLabeled d : devices) {
                    if (d.label().equals(s.device)) {
                        v = PlcBlock.PlcBlockEntity.readDevice(d, s.field);
                        break;
                    }
                }
                s.push(v);
                any |= s.alarm();
            }
            if (any != alarm) {
                alarm = any;
                level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            }
        }

        @Override
        public void writeGui(GuiWriter out) {
            out.editor(0, config, true, Component.translatable("mi.telemetry.hint"));
            out.value(Component.translatable("mi.telemetry.sample"), String.format(Locale.ROOT, "%.2f s", sampleTicks / 20.0));
            for (String e : errors) out.line(io.github.muxue1230.mi.core.gui.MiText.of(e).withStyle(ChatFormatting.RED));
            for (Signal s : signals) out.trend(Component.literal(s.name()), s.history(), s.last, s.alarm(), s.high, s.low);
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiText(ServerPlayer player, int id, String text) {
            switch (id) {
                case 0 -> setConfig(text);
                case 1 -> setLabel(text);
                default -> {
                    return false;
                }
            }
            return true;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putString("config", config);
            if (!label.isEmpty()) tag.putString("label", label);
            ListTag hist = new ListTag();
            for (Signal s : signals) {
                CompoundTag t = new CompoundTag();
                t.putString("name", s.name());
                for (double v : s.history()) t.putDouble(Integer.toString(t.size()), v);
                hist.add(t);
            }
            tag.put("history", hist);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("config", config);
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("label")) setLabel(tag.getString("label"));
            if (tag.contains("config")) setConfig(tag.getString("config"));
            setChanged();
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            label = tag.getString("label");
            setConfig(tag.getString("config"));
            ListTag hist = tag.getList("history", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(hist.size(), signals.size()); i++) {
                CompoundTag t = hist.getCompound(i);
                if (!t.getString("name").equals(signals.get(i).name())) continue;
                for (int k = 0; t.contains(Integer.toString(k + 1)); k++) signals.get(i).push(t.getDouble(Integer.toString(k + 1)));
            }
        }
    }
}

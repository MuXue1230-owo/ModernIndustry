package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.ChatFormatting;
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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 基础控制器（主规格 5.4 MVP）：按「如果 A 比较 X 则执行 B」的规则表控制数据网络上的设施、阀门和红石。
 * 用书与笔（或成书）右键写入程序；空手右键查看规则数、错误和找不到的名字。
 * 每 plc.scanPeriodTicks（默认 10）tick 扫描一次；规则的指令数超过 plc.budgetPerScan（默认 1024）时报错停机。
 */
public class BasicControllerBlock extends Block implements EntityBlock {
    public static final ReasonCode STOPPED_BY_PLC = ReasonCode.of("stopped_by_plc");

    public BasicControllerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ControllerBE(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof ControllerBE c) c.tick(sl);
        };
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
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof ControllerBE c ? c.signal : 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        String text = bookText(stack);
        if (text == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ControllerBE c) {
            c.setProgram(text);
            c.report(player);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ControllerBE c) c.report(player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 书与笔、成书的全文（每页之间换行）。 */
    public static @Nullable String bookText(ItemStack stack) {
        if (stack.getItem() instanceof ProgramCardItem) return ProgramCardItem.text(stack);
        if (stack.is(Items.WRITABLE_BOOK)) {
            var c = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
            if (c == null) return "";
            StringBuilder sb = new StringBuilder();
            c.pages().forEach(p -> sb.append(p.raw()).append('\n'));
            return sb.toString();
        }
        if (stack.is(Items.WRITTEN_BOOK)) {
            var c = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (c == null) return "";
            StringBuilder sb = new StringBuilder();
            c.pages().forEach(p -> sb.append(p.raw().getString()).append('\n'));
            return sb.toString();
        }
        return null;
    }

    public static class ControllerBE extends BlockEntity implements io.github.muxue1230.mi.core.gui.GuiDevice,
            io.github.muxue1230.mi.machines.control.plc.ProgramHost, io.github.muxue1230.mi.core.config.MiConfigurable {
        private static final int INLINE_PREVIEW_MAX = 2048;

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            String preview = source.length() > INLINE_PREVIEW_MAX ? source.substring(0, INLINE_PREVIEW_MAX) : source;
            out.editor(0, preview, true, Component.translatable("mi.gui.program_hint"));
            if (level instanceof ServerLevel sl && (cachedVersion != DataNetwork.version() || sl.getGameTime() - cachedAt > 100)) {
                devices = DataNetwork.collect(sl, worldPosition);
                cachedVersion = DataNetwork.version();
                cachedAt = sl.getGameTime();
                validateBindings();
            }
            CompoundTag meta = new CompoundTag();
            meta.putInt("rev", programRevision);
            meta.putInt("len", source.length());
            meta.putString("target", programTarget());
            meta.putString("bind_fault", bindFault);
            meta.putInt("cost", program.cost());
            meta.putInt("limit", MiServerConfig.plcBudgetPerScan);
            net.minecraft.nbt.ListTag devList = new net.minecraft.nbt.ListTag();
            for (DataLabeled d : devices) {
                CompoundTag dt = new CompoundTag();
                dt.putString("label", d.label());
                dt.putString("type", io.github.muxue1230.mi.machines.control.plc.ProgramPackage.deviceType(d));
                devList.add(dt);
            }
            meta.put("devices", devList);
            CompoundTag bTag = new CompoundTag();
            bindings.forEach(bTag::putString);
            meta.put("bindings", bTag);
            CompoundTag pTag = new CompoundTag();
            paramOverrides.forEach(pTag::putDouble);
            meta.put("params", pTag);
            net.minecraft.nbt.ListTag errList = new net.minecraft.nbt.ListTag();
            for (ControlProgram.Error e : program.errors()) {
                CompoundTag et = new CompoundTag();
                et.putInt("line", e.line());
                et.putString("msg", e.message());
                errList.add(et);
            }
            meta.put("errors", errList);
            out.meta("plc_meta", meta);
            out.value(Component.translatable("mi.gui.rules"), Integer.toString(program.rules().size()));
            out.value(Component.translatable("mi.gui.cost"), program.cost() + " / " + MiServerConfig.plcBudgetPerScan);
            out.value(Component.translatable("mi.gui.signal"), Integer.toString(signal));
            if (!bindFault.isEmpty()) out.line(Component.translatable("mi.plc.fault.bind_type").withStyle(ChatFormatting.RED));
            int n = 0;
            for (ControlProgram.Error e : program.errors()) {
                if (n++ >= 4) break;
                out.line(Component.translatable("mi.basic_controller.error", e.line(), io.github.muxue1230.mi.core.gui.MiText.of(e.message())).withStyle(ChatFormatting.RED));
            }
            if (overBudget) out.line(Component.translatable("mi.basic_controller.over_budget").withStyle(ChatFormatting.RED));
            if (!missing.isEmpty()) out.line(Component.translatable("mi.basic_controller.missing", String.join(", ", missing)).withStyle(ChatFormatting.GOLD));
            for (int i = 0; i < Math.min(devices.size(), 6); i++) out.line(Component.literal("· " + devices.get(i).label()).withStyle(ChatFormatting.DARK_GRAY));
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 0) return false;
            setProgram(text);
            return true;
        }

        private String source = "";
        private io.github.muxue1230.mi.machines.control.plc.ProgramPackage pkg = io.github.muxue1230.mi.machines.control.plc.ProgramPackage.EMPTY;
        private final java.util.Map<String, String> bindings = new java.util.LinkedHashMap<>();
        private final java.util.Map<String, Double> paramOverrides = new java.util.LinkedHashMap<>();
        private String bindFault = "";
        private int programRevision;
        private ControlProgram program = ControlProgram.EMPTY;
        private int signal;
        private long lastScan = Long.MIN_VALUE / 2;
        private long cachedVersion = -1;
        private long cachedAt;
        private List<DataLabeled> devices = List.of();
        private List<String> missing = List.of();
        private boolean overBudget;

        public ControllerBE(BlockPos pos, BlockState state) {
            super(MiControl.BASIC_CONTROLLER_BLOCK_ENTITY.get(), pos, state);
        }

        @Override
        public String programSource() {
            return source;
        }

        @Override
        public String programTarget() {
            return "basic";
        }

        @Override
        public java.util.Map<String, String> bindings() {
            return java.util.Collections.unmodifiableMap(bindings);
        }

        @Override
        public void setBindings(java.util.Map<String, String> map) {
            bindings.clear();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && !v.isBlank()) bindings.put(k.trim(), v.trim());
            });
            validateBindings();
            setChanged();
        }

        @Override
        public java.util.Map<String, Double> paramOverrides() {
            return java.util.Collections.unmodifiableMap(paramOverrides);
        }

        @Override
        public void setParamOverrides(java.util.Map<String, Double> map) {
            paramOverrides.clear();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && !v.isNaN() && !v.isInfinite()) paramOverrides.put(k.trim(), v);
            });
            setChanged();
        }

        private void validateBindings() {
            bindFault = "";
            for (var b : pkg.binds()) {
                String local = bindings.getOrDefault(b.alias(), b.alias());
                for (DataLabeled d : devices) {
                    if (d.label().equals(local)) {
                        if (!io.github.muxue1230.mi.machines.control.plc.ProgramPackage.matchesType(
                                io.github.muxue1230.mi.machines.control.plc.ProgramPackage.deviceType(d), b.type())) {
                            bindFault = b.alias();
                            return;
                        }
                    }
                }
            }
        }

        @Override
        public void setProgram(String text) {
            source = text == null ? "" : (text.length() > ProgramCardItem.MAX_LENGTH ? text.substring(0, ProgramCardItem.MAX_LENGTH) : text);
            pkg = io.github.muxue1230.mi.machines.control.plc.ProgramPackage.parse(source);
            program = ControlProgram.parse(source);
            validateBindings();
            programRevision++;
            overBudget = false;
            setChanged();
        }

        public ControlProgram program() {
            return program;
        }

        public int signal() {
            return signal;
        }

        public List<String> missing() {
            return missing;
        }

        void tick(ServerLevel level) {
            long now = level.getGameTime();
            if (now - lastScan < Math.max(1, MiServerConfig.plcScanPeriodTicks)) return;
            lastScan = now;
            if (program.rules().isEmpty()) return;
            if (program.cost() > MiServerConfig.plcBudgetPerScan) {
                overBudget = true;
                return;
            }
            if (cachedVersion != DataNetwork.version() || now - cachedAt > 100) {
                devices = DataNetwork.collect(level, worldPosition);
                cachedVersion = DataNetwork.version();
                cachedAt = now;
                validateBindings();
            }
            if (!bindFault.isEmpty()) return;
            Set<String> miss = new LinkedHashSet<>();
            miss.addAll(program.run(new ControlProgram.Io() {
                @Override
                public double read(String name) {
                    if (name.equalsIgnoreCase("redstone")) return level.getBestNeighborSignal(worldPosition);
                    int dot = name.indexOf('.');
                    String rawDev = dot > 0 ? name.substring(0, dot) : name;
                    String dev = resolveAlias(rawDev);
                    String field = dot > 0 ? name.substring(dot + 1) : null;
                    for (DataLabeled d : devices) {
                        if (!d.label().equals(dev)) continue;
                        if (field != null) return io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity.readDevice(d, field);
                        if (d instanceof SensorBlock.SensorBlockEntity s) return s.read();
                        if (d instanceof ControllerBlockEntity c) {
                            if (c.logic() instanceof ControlReadable cr && !Double.isNaN(cr.controlValue())) return cr.controlValue();
                            return c.machine().status() == MachineStatus.RUNNING ? 1 : 0;
                        }
                        if (d instanceof ValveBlock.ValveBlockEntity v) return v.opening();
                    }
                    return Double.NaN;
                }

                @Override
                public boolean act(ControlProgram.Action a) {
                    if (a.verb() == ControlProgram.Verb.SIGNAL) {
                        setSignal(level, a.value());
                        return true;
                    }
                    String target = resolveAlias(a.target());
                    boolean hit = false;
                    for (DataLabeled d : devices) {
                        if (!d.label().equals(target)) continue;
                        switch (a.verb()) {
                            case START -> {
                                if (d instanceof ControllerBlockEntity c) {
                                    hit = true;
                                    if (c.machine().status() == MachineStatus.OFF) c.machine().turnOn(now);
                                }
                            }
                            case STOP -> {
                                if (d instanceof ControllerBlockEntity c) {
                                    hit = true;
                                    if (c.machine().status() != MachineStatus.OFF) c.machine().turnOff(STOPPED_BY_PLC, now);
                                }
                            }
                            case VALVE -> {
                                if (d instanceof ValveBlock.ValveBlockEntity v) {
                                    hit = true;
                                    v.setOpening(Math.max(0, a.value()));
                                } else if (d instanceof ControllerBlockEntity c && c.logic() instanceof ValveControlled vc) {
                                    hit = true;
                                    vc.setValveOpening(a.value());
                                }
                            }
                            case REPLACE -> {
                                if (d instanceof ControllerBlockEntity c && c.logic() instanceof io.github.muxue1230.mi.api.machine.MaintenanceTarget mt) {
                                    hit = true;
                                    mt.requestMaintenance(c.context(), a.arg(), null);
                                    c.setChanged();
                                }
                            }
                            default -> {}
                        }
                    }
                    return hit;
                }
            }));
            missing = List.copyOf(miss);
        }

        private void setSignal(ServerLevel level, int value) {
            if (signal == value) return;
            signal = value;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }

        void report(Player player) {
            player.displayClientMessage(Component.translatable("mi.basic_controller.status", program.rules().size(), program.cost(),
                    MiServerConfig.plcBudgetPerScan, signal), false);
            for (ControlProgram.Error e : program.errors()) {
                player.displayClientMessage(Component.translatable("mi.basic_controller.error", e.line(), io.github.muxue1230.mi.core.gui.MiText.of(e.message())).withStyle(ChatFormatting.RED), false);
            }
            if (overBudget) player.displayClientMessage(Component.translatable("mi.basic_controller.over_budget").withStyle(ChatFormatting.RED), false);
            if (!missing.isEmpty()) {
                player.displayClientMessage(Component.translatable("mi.basic_controller.missing", String.join(", ", missing)).withStyle(ChatFormatting.GOLD), false);
            }
            List<String> names = new ArrayList<>();
            for (DataLabeled d : devices) names.add(d.label());
            if (!names.isEmpty()) player.displayClientMessage(Component.translatable("mi.basic_controller.devices", String.join(", ", names)).withStyle(ChatFormatting.GRAY), false);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "program", source);
            tag.putInt("signal", signal);
            if (!bindings.isEmpty()) {
                CompoundTag b = new CompoundTag();
                bindings.forEach(b::putString);
                tag.put("bindings", b);
            }
            if (!paramOverrides.isEmpty()) {
                CompoundTag p = new CompoundTag();
                paramOverrides.forEach(p::putDouble);
                tag.put("params", p);
            }
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "program", source);
            if (!bindings.isEmpty()) {
                CompoundTag b = new CompoundTag();
                bindings.forEach(b::putString);
                tag.put("bindings", b);
            }
            if (!paramOverrides.isEmpty()) {
                CompoundTag p = new CompoundTag();
                paramOverrides.forEach(p::putDouble);
                tag.put("params", p);
            }
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            String prog = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
            setProgram(prog == null ? "" : prog);
            java.util.Map<String, String> bMap = new java.util.LinkedHashMap<>();
            CompoundTag b = tag.getCompound("bindings");
            for (String k : b.getAllKeys()) bMap.put(k, b.getString(k));
            setBindings(bMap);
            java.util.Map<String, Double> pMap = new java.util.LinkedHashMap<>();
            CompoundTag p = tag.getCompound("params");
            for (String k : p.getAllKeys()) {
                if (p.get(k) instanceof net.minecraft.nbt.NumericTag n) pMap.put(k, n.getAsDouble());
            }
            setParamOverrides(pMap);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            source = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
            pkg = io.github.muxue1230.mi.machines.control.plc.ProgramPackage.parse(source);
            program = ControlProgram.parse(source);
            signal = tag.getInt("signal");
            bindings.clear();
            CompoundTag b = tag.getCompound("bindings");
            for (String k : b.getAllKeys()) bindings.put(k, b.getString(k));
            paramOverrides.clear();
            CompoundTag p = tag.getCompound("params");
            for (String k : p.getAllKeys()) {
                if (p.get(k) instanceof net.minecraft.nbt.NumericTag n) paramOverrides.put(k, n.getAsDouble());
            }
        }
    }
}

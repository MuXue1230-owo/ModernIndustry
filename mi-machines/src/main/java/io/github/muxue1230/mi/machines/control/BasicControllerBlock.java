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

    public static class ControllerBE extends BlockEntity implements io.github.muxue1230.mi.core.gui.GuiDevice {
        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.editor(0, source, true, Component.translatable("mi.gui.program_hint"));
            out.value(Component.translatable("mi.gui.rules"), Integer.toString(program.rules().size()));
            out.value(Component.translatable("mi.gui.cost"), program.cost() + " / " + MiServerConfig.plcBudgetPerScan);
            out.value(Component.translatable("mi.gui.signal"), Integer.toString(signal));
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

        public void setProgram(String text) {
            source = text;
            program = ControlProgram.parse(text);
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
            }
            Set<String> miss = new LinkedHashSet<>();
            miss.addAll(program.run(new ControlProgram.Io() {
                @Override
                public double read(String name) {
                    if (name.equalsIgnoreCase("redstone")) return level.getBestNeighborSignal(worldPosition);
                    int dot = name.indexOf('.');
                    String dev = dot > 0 ? name.substring(0, dot) : name;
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
                    boolean hit = false;
                    for (DataLabeled d : devices) {
                        if (!d.label().equals(a.target())) continue;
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
            tag.putString("program", source);
            tag.putInt("signal", signal);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            source = tag.getString("program");
            program = ControlProgram.parse(source);
            signal = tag.getInt("signal");
        }
    }
}

package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.plc.PlcCommand;
import io.github.muxue1230.mi.api.plc.PlcContext;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.BasicControllerBlock;
import io.github.muxue1230.mi.machines.control.ControlReadable;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.RecipeSelectable;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.control.ValveControlled;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 可编程控制器（主规格 5.4）：梯形图 + 功能块图 + 顺序功能图，见 {@link PlcProgram}。
 * 每台每扫描最多 {@link PlcProgram#MAX_INSTRUCTIONS} 条指令，扫描周期 1–20 tick（程序里 SCAN n，默认 4）。
 * 界面里直接写程序（也可以用书与笔右键写入）；运行 / 停止、清变量用界面按钮。变量随方块存盘。
 */
public class PlcBlock extends Block implements EntityBlock {
    /** 工厂中控（T6）：指令上限 1024、调用预算 4 倍，带订单簿。 */
    private final boolean central;

    public PlcBlock(Properties properties) {
        this(properties, false);
    }

    public PlcBlock(Properties properties, boolean central) {
        super(properties);
        this.central = central;
    }

    public boolean central() {
        return central;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PlcBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof PlcBlockEntity p) p.tick(sl);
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
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof PlcBlockEntity p && p.fastCpu) {
            Block.popResource(level, pos, new ItemStack(io.github.muxue1230.mi.machines.MiItems.HIGH_SPEED_PROCESSOR.get()));
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof PlcBlockEntity p ? p.signal : 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.is(io.github.muxue1230.mi.machines.MiItems.HIGH_SPEED_PROCESSOR.get())) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
                if (p.installProcessor()) {
                    stack.consume(1, player);
                    player.displayClientMessage(Component.translatable("mi.plc.processor_installed", p.instructionLimit()), true);
                } else {
                    player.displayClientMessage(Component.translatable("mi.plc.processor_present"), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.getItem() instanceof io.github.muxue1230.mi.machines.control.ProgramCardItem) {
            String card = io.github.muxue1230.mi.machines.control.ProgramCardItem.text(stack);
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
                if (player.isShiftKeyDown() || card == null) {
                    io.github.muxue1230.mi.machines.control.ProgramCardItem.store(stack, p.label().isEmpty() ? "PLC" : p.label(), p.source);
                    player.displayClientMessage(Component.translatable("mi.program_card.saved", p.source.lines().filter(l -> !l.isBlank()).count()), true);
                } else {
                    p.setProgram(card);
                    player.displayClientMessage(Component.translatable("mi.plc.loaded", p.program.networks().size(), p.program.errors().size()), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        String text = BasicControllerBlock.bookText(stack);
        if (text == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
            p.setProgram(text);
            player.displayClientMessage(Component.translatable("mi.plc.loaded", p.program.networks().size(), p.program.errors().size()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class PlcBlockEntity extends BlockEntity implements GuiDevice, DataLabeled, ProgramHost {
        private static final int INLINE_PREVIEW_MAX = 2048;
        private String source = "";
        private ProgramPackage pkg = ProgramPackage.EMPTY;
        private final Map<String, String> bindings = new java.util.LinkedHashMap<>();
        private final Map<String, Double> paramOverrides = new java.util.LinkedHashMap<>();
        private String bindFault = "";
        private int programRevision;
        private PlcProgram program = PlcProgram.EMPTY;
        private final PlcVm vm = new PlcVm();
        private boolean running = true;
        /** ST 循环超出指令上限被看门狗停机；重新启动或改程序后清除。 */
        private boolean watchdog;
        private boolean indexFault;
        private int signal;
        private String label = "";
        private long lastScan = Long.MIN_VALUE / 2;
        private long cachedVersion = -1;
        private long cachedAt;
        private List<DataLabeled> devices = List.of();
        private List<String> missing = List.of();
        private long scans;
        private final OrderBook orders = new OrderBook();
        private String orderError = "";

        /** 工厂中控才有订单簿。 */
        public @Nullable OrderBook orders() {
            return central() ? orders : null;
        }

        public boolean central() {
            return getBlockState().getBlock() instanceof PlcBlock b && b.central;
        }

        public int instructionLimit() {
            return (central() ? PlcProgram.MAX_INSTRUCTIONS_CENTRAL : PlcProgram.MAX_INSTRUCTIONS) * (fastCpu ? 2 : 1);
        }

        /** 装了高速数据处理器（研究主题）：指令上限和每周期预算翻倍。 */
        private boolean fastCpu;

        public boolean fastCpu() {
            return fastCpu;
        }

        /** 装高速数据处理器；已经装了返回 false。 */
        public boolean installProcessor() {
            if (fastCpu) return false;
            fastCpu = true;
            vm.setInstructionLimit(instructionLimit());
            setChanged();
            return true;
        }

        public PlcBlockEntity(BlockPos pos, BlockState state) {
            super(MiControl.PLC_BLOCK_ENTITY.get(), pos, state);
        }

        @Override
        public String programSource() {
            return source;
        }

        @Override
        public String programTarget() {
            return central() ? "central" : "plc";
        }

        @Override
        public Map<String, String> bindings() {
            return java.util.Collections.unmodifiableMap(bindings);
        }

        @Override
        public void setBindings(Map<String, String> map) {
            bindings.clear();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && !v.isBlank()) bindings.put(k.trim(), v.trim());
            });
            validateBindings();
            setChanged();
        }

        @Override
        public Map<String, Double> paramOverrides() {
            return java.util.Collections.unmodifiableMap(paramOverrides);
        }

        @Override
        public void setParamOverrides(Map<String, Double> map) {
            paramOverrides.clear();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && !v.isNaN() && !v.isInfinite()) paramOverrides.put(k.trim(), v);
            });
            applyPackageParams();
            setChanged();
        }

        public ProgramPackage packageMeta() {
            return pkg;
        }

        public String bindFault() {
            return bindFault;
        }

        private void applyPackageParams() {
            Map<String, Double> resolved = new java.util.LinkedHashMap<>();
            for (ProgramPackage.ParamSpec p : pkg.params()) {
                resolved.put(p.name(), paramOverrides.getOrDefault(p.name(), p.defaultValue()));
            }
            vm.setConstants(resolved);
        }

        private void validateBindings() {
            bindFault = "";
            if (pkg.binds().isEmpty()) return;
            for (ProgramPackage.BindSpec b : pkg.binds()) {
                String local = bindings.getOrDefault(b.alias(), b.alias());
                DataLabeled dev = findDirect(local);
                if (dev != null && !ProgramPackage.matchesType(ProgramPackage.deviceType(dev), b.type())) {
                    bindFault = b.alias();
                    return;
                }
            }
        }

        @Override
        public void setProgram(String text) {
            source = text == null ? "" : (text.length() > io.github.muxue1230.mi.machines.control.ProgramCardItem.MAX_LENGTH
                    ? text.substring(0, io.github.muxue1230.mi.machines.control.ProgramCardItem.MAX_LENGTH) : text);
            pkg = ProgramPackage.parse(source);
            program = PlcProgram.parse(source);
            vm.load(program);
            applyPackageParams();
            validateBindings();
            programRevision++;
            watchdog = false;
            indexFault = false;
            setChanged();
        }

        public PlcProgram program() {
            return program;
        }

        public PlcVm vm() {
            return vm;
        }

        public boolean running() {
            return running;
        }

        public void setRunning(boolean on) {
            running = on;
            if (on) {
                watchdog = false;
                indexFault = false;
            }
            setChanged();
        }

        public int signal() {
            return signal;
        }

        /** 不能运行的原因（语言键）；能运行返回 null。 */
        public @Nullable String fault() {
            if (!program.errors().isEmpty()) return "mi.plc.fault.errors";
            if (!bindFault.isEmpty()) return "mi.plc.fault.bind_type";
            if (watchdog) return "mi.plc.fault.watchdog";
            if (indexFault) return "mi.plc.fault.index";
            if (program.cost() > instructionLimit()) return "mi.plc.fault.budget";
            return null;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public void setLabel(String label) {
            this.label = label;
            setChanged();
            DataNetwork.changed();
        }

        void tick(ServerLevel level) {
            long now = level.getGameTime();
            int period = program.scanTicks();
            if (now - lastScan < period) return;
            // 刚放下 / 刚加载时没有上次扫描：按一个扫描周期计时（不能让定时器一下子走完）
            double dt = (lastScan < 0 ? period : Math.min(now - lastScan, 200)) / 20.0;
            lastScan = now;
            if (!running) return;
            scanOnce(level, now, dt);
        }

        /**
         * 单步执行（主规格 8.2）：停机时按一次扫描一遍，按一个扫描周期计时；运行中或有故障时不动作。
         * @return 是否真的扫描了
         */
        public boolean step(ServerLevel level) {
            if (running || program.isEmpty() || fault() != null) return false;
            scanOnce(level, level.getGameTime(), program.scanTicks() / 20.0);
            setChanged();
            return true;
        }

        public long scans() {
            return scans;
        }

        /** 强制变量；「名字=值」，值可写 TRUE / FALSE。 */
        public void force(String name, double value) {
            vm.force(name, value);
            setChanged();
        }

        public boolean release(String name) {
            boolean r = vm.release(name);
            setChanged();
            return r;
        }

        private void scanOnce(ServerLevel level, long now, double dt) {
            if (cachedVersion != DataNetwork.version() || now - cachedAt > 100) {
                devices = DataNetwork.collect(level, worldPosition);
                cachedVersion = DataNetwork.version();
                cachedAt = now;
                validateBindings();
            }
            if (program.isEmpty() || fault() != null) return;
            vm.setInstructionLimit(instructionLimit());
            vm.scan(new WorldIo(level, now), dt);
            if (vm.indexFault()) {
                indexFault = true;
                running = false;
                setChanged();
            }
            if (vm.watchdogTripped()) {
                watchdog = true;
                running = false;
                setChanged();
            }
            missing = List.copyOf(vm.missing());
            scans++;
            if (scans % 20 == 0) setChanged();
        }

        private @Nullable DataLabeled findDirect(String label) {
            for (DataLabeled d : devices) if (d.label().equals(label)) return d;
            return null;
        }

        private @Nullable DataLabeled find(String name) {
            String mapped = resolveAlias(name);
            DataLabeled d = findDirect(mapped);
            if (d != null) return d;
            return mapped.equals(name) ? null : findDirect(name);
        }

        /** 设施的数据点（按名字，不分大小写）；没有返回 NaN。 */
        public static double dataPoint(ControllerBlockEntity c, String field) {
            double[] found = {Double.NaN};
            DataPointSink sink = new DataPointSink() {
                @Override public void put(String name, long value) { if (name.equalsIgnoreCase(field)) found[0] = value; }
                @Override public void put(String name, double value) { if (name.equalsIgnoreCase(field)) found[0] = value; }
                @Override public void put(String name, boolean value) { if (name.equalsIgnoreCase(field)) found[0] = value ? 1 : 0; }
                @Override public void put(String name, String value) {}
            };
            if (c.logic() != null) c.logic().writeDataPoints(sink);
            c.machine().writeDataPoints(sink);
            return found[0];
        }

        /** 读信息网络上一台设备的字段（PLC 与遥测看板共用）；field 为 null 读主读数。读不到返回 NaN。 */
        public static double readDevice(DataLabeled d, @Nullable String field) {
            String f = field == null ? "" : field.toUpperCase(Locale.ROOT);
            if (d instanceof SensorBlock.SensorBlockEntity s) return s.read();
            if (d instanceof io.github.muxue1230.mi.api.control.ControlPoint cp) return cp.readControl(f);
            if (d instanceof ValveBlock.ValveBlockEntity v) return v.opening();
            if (d instanceof PlcBlockEntity other) {
                if (f.isEmpty()) return other.signal;
                for (Map.Entry<String, Double> e : other.vm.memory().entrySet()) {
                    if (e.getKey().equalsIgnoreCase(field)) return e.getValue();
                }
                return Double.NaN;
            }
            if (d instanceof ControllerBlockEntity c) {
                boolean on = c.machine().status() == MachineStatus.RUNNING;
                return switch (f) {
                    case "" -> c.logic() instanceof ControlReadable cr && !Double.isNaN(cr.controlValue()) ? cr.controlValue() : on ? 1 : 0;
                    case "RUNNING", "RUN" -> on ? 1 : 0;
                    case "ON" -> c.machine().status() != MachineStatus.OFF ? 1 : 0;
                    case "FORMED" -> c.state() == io.github.muxue1230.mi.api.multiblock.StructureState.FORMED ? 1 : 0;
                    case "RECIPE" -> c.logic() instanceof RecipeSelectable rs ? rs.selectedRecipe() : 0;
                    case "QUOTA" -> c.logic() instanceof RecipeSelectable rs ? rs.quota() : Double.NaN;
                    case "BATCHES" -> c.logic() instanceof RecipeSelectable rs ? rs.batchesDone() : Double.NaN;
                    default -> dataPoint(c, field);
                };
            }
            return Double.NaN;
        }

        private final class WorldIo implements PlcVm.Io {
            final ServerLevel level;
            final long now;
            int budget = MiServerConfig.plcBudgetPerScan * (central() ? 4 : 1) * (fastCpu ? 2 : 1);

            WorldIo(ServerLevel level, long now) {
                this.level = level;
                this.now = now;
            }

            @Override
            public double read(String device, @Nullable String field) {
                if (device.equalsIgnoreCase("redstone") && field == null) return level.getBestNeighborSignal(worldPosition);
                DataLabeled d = find(device);
                return d == null ? Double.NaN : readDevice(d, field);
            }

            @Override
            public boolean write(String device, String field, double value) {
                if (device.isEmpty() && field.equals("SIGNAL")) {
                    setSignal(level, (int) Math.max(0, Math.min(15, Math.round(value))));
                    return true;
                }
                DataLabeled d = find(device);
                if (d == null) return false;
                if (d instanceof io.github.muxue1230.mi.api.control.ControlPoint cp) return cp.writeControl(field.toUpperCase(Locale.ROOT), value);
                String up = field.toUpperCase(Locale.ROOT);
                if (d instanceof ControllerBlockEntity mc && mc.logic() instanceof io.github.muxue1230.mi.api.machine.MaintenanceTarget mt
                        && up.endsWith(".REPLACE")) {
                    if (PlcVm.truth(value)) {
                        String part = up.substring(0, up.length() - ".REPLACE".length()).toLowerCase(Locale.ROOT);
                        mt.requestMaintenance(mc.context(), part, null);
                        mc.setChanged();
                    }
                    return true;
                }
                if (d instanceof ControllerBlockEntity wc && wc.logic() instanceof io.github.muxue1230.mi.machines.control.ControlWritable cw
                        && cw.writeControl(up, value)) {
                    wc.setChanged();
                    return true;
                }
                switch (up) {
                    case "RUN" -> {
                        if (!(d instanceof ControllerBlockEntity c)) return false;
                        if (PlcVm.truth(value)) {
                            if (c.machine().status() == MachineStatus.OFF) c.machine().turnOn(now);
                        } else if (c.machine().status() != MachineStatus.OFF) {
                            c.machine().turnOff(BasicControllerBlock.STOPPED_BY_PLC, now);
                        }
                    }
                    case "OPEN" -> {
                        int pct = value < 0 ? -1 : (int) Math.round(Math.min(100, value));
                        if (d instanceof ValveBlock.ValveBlockEntity v) {
                            if (v.opening() != Math.max(0, pct)) v.setOpening(Math.max(0, pct));
                        } else if (d instanceof ControllerBlockEntity c && c.logic() instanceof ValveControlled vc) {
                            vc.setValveOpening(pct);
                        } else {
                            return false;
                        }
                    }
                    case "RECIPE" -> {
                        if (!(d instanceof ControllerBlockEntity c) || !(c.logic() instanceof RecipeSelectable rs)) return false;
                        int n = (int) Math.max(0, Math.round(value));
                        if (rs.selectedRecipe() != n) {
                            rs.selectRecipe(n);
                            c.setChanged();
                        }
                    }
                    case "QUOTA" -> {
                        if (!(d instanceof ControllerBlockEntity c) || !(c.logic() instanceof RecipeSelectable rs)) return false;
                        int n = (int) Math.max(-1, Math.round(value));
                        if (rs.quota() != n) {
                            rs.setQuota(n);
                            c.setChanged();
                        }
                    }
                    default -> {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
                ResourceLocation id = ResourceLocation.tryParse(command);
                PlcCommand cmd = id == null ? null : MiApi.plc().command(id).orElse(null);
                if (cmd == null) {
                    out.put("ERR", 1.0);
                    return PlcVm.CallStatus.FAILED;
                }
                CompoundTag a = new CompoundTag();
                args.forEach((k, v) -> {
                    if (v instanceof String s) {
                        a.putString(k, k.equalsIgnoreCase("DEVICE") ? resolveAlias(s) : s);
                    } else {
                        a.putDouble(k, (Double) v);
                    }
                });
                CompoundTag st = (CompoundTag) state.computeIfAbsent("$tag", k -> new CompoundTag());
                CompoundTag result = new CompoundTag();
                PlcContext ctx = new PlcContext() {
                    @Override public ServerLevel level() { return level; }
                    @Override public BlockPos plcPos() { return worldPosition; }
                    @Override public long gameTime() { return now; }
                    @Override public int budget() { return budget; }
                    @Override public boolean spend(int units) {
                        if (units > budget) return false;
                        budget -= units;
                        return true;
                    }
                    @Override public CompoundTag state() { return st; }
                };
                PlcCommand.Status s = cmd.execute(ctx, a, result);
                for (String k : result.getAllKeys()) {
                    if (result.get(k) instanceof NumericTag n) out.put(k.toUpperCase(Locale.ROOT), n.getAsDouble());
                }
                return switch (s) {
                    case DONE -> PlcVm.CallStatus.DONE;
                    case PENDING -> PlcVm.CallStatus.PENDING;
                    case FAILED -> PlcVm.CallStatus.FAILED;
                };
            }
        }

        private void setSignal(ServerLevel level, int value) {
            if (signal == value) return;
            signal = value;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }

        // ---------------- 界面 ----------------

        @Override
        public void writeGui(GuiWriter out) {
            String preview = source.length() > INLINE_PREVIEW_MAX ? source.substring(0, INLINE_PREVIEW_MAX) : source;
            out.editor(0, preview, true, Component.translatable("mi.plc.hint"));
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
            meta.putInt("limit", instructionLimit());
            net.minecraft.nbt.ListTag devList = new net.minecraft.nbt.ListTag();
            for (DataLabeled d : devices) {
                CompoundTag dt = new CompoundTag();
                dt.putString("label", d.label());
                dt.putString("type", ProgramPackage.deviceType(d));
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
            for (PlcProgram.Error e : program.errors()) {
                CompoundTag et = new CompoundTag();
                et.putInt("line", e.line());
                et.putString("msg", e.message());
                errList.add(et);
            }
            meta.put("errors", errList);
            out.meta("plc_meta", meta);
            String fault = fault();
            Component state = fault != null ? Component.translatable("mi.plc.state.fault").withStyle(ChatFormatting.RED)
                    : running ? Component.translatable("mi.plc.state.run").withStyle(ChatFormatting.DARK_GREEN)
                    : Component.translatable("mi.plc.state.stop").withStyle(ChatFormatting.GOLD);
            out.value(Component.translatable("mi.gui.state"), state);
            out.value(Component.translatable("mi.gui.cost"), program.cost() + " / " + instructionLimit());
            out.value(Component.translatable("mi.plc.scan"), program.scanTicks() + " tick");
            out.value(Component.translatable("mi.gui.signal"), Integer.toString(signal));
            out.button(1, Component.translatable(running ? "mi.plc.stop" : "mi.plc.run"));
            out.button(2, Component.translatable("mi.plc.reset"));
            if (!running) {
                out.button(5, Component.translatable("mi.plc.step"));
                out.value(Component.translatable("mi.plc.scans"), Long.toString(scans));
            }
            if (fault != null) out.line(Component.translatable(fault).withStyle(ChatFormatting.RED));
            int n = 0;
            for (PlcProgram.Error e : program.errors()) {
                if (n++ >= 4) break;
                out.line(Component.translatable("mi.basic_controller.error", e.line(), io.github.muxue1230.mi.core.gui.MiText.of(e.message())).withStyle(ChatFormatting.RED));
            }
            if (!missing.isEmpty()) out.line(Component.translatable("mi.basic_controller.missing", String.join(", ", missing)).withStyle(ChatFormatting.GOLD));
            for (Map.Entry<String, Double> e : vm.forced().entrySet()) {
                out.value(Component.literal(e.getKey()), Component.translatable("mi.plc.forced_value", number(e.getValue()))
                        .withStyle(ChatFormatting.GOLD));
            }
            int shown = 0;
            int maxShown = central() ? 4 : 8;
            for (Map.Entry<String, Double> e : vm.memory().entrySet()) {
                if (e.getKey().contains("$") || shown >= maxShown || isCallFlag(e.getKey()) || vm.forced().containsKey(e.getKey())) continue;
                shown++;
                out.value(Component.literal(e.getKey()), number(e.getValue()));
            }
            out.editor(6, "", false, Component.translatable("mi.plc.force_hint"));
            if (!vm.forced().isEmpty()) out.button(7, Component.translatable("mi.plc.release_all"));
            if (central()) writeOrders(out);
            out.diagram(PlcDiagram.build(program, vm.memory()));
        }

        private static String number(double v) {
            return v == Math.rint(v) && Math.abs(v) < 1e12 ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v);
        }

        /**
         * 强制栏输入：「名字=值」强制（值可写 TRUE / FALSE / 数字），「-名字」解除。
         * @return 输入是否看得懂
         */
        public boolean forceCommand(String text) {
            String t = text.strip();
            if (t.isEmpty()) return false;
            if (t.startsWith("-")) return release(t.substring(1));
            int eq = t.indexOf('=');
            if (eq <= 0) return false;
            String v = t.substring(eq + 1).strip().toUpperCase(Locale.ROOT);
            double value;
            switch (v) {
                case "TRUE", "ON" -> value = 1;
                case "FALSE", "OFF" -> value = 0;
                default -> {
                    try {
                        value = Double.parseDouble(v);
                    } catch (NumberFormatException e) {
                        return false;
                    }
                }
            }
            force(t.substring(0, eq), value);
            return true;
        }

        /** CALL 的 BUSY / OK / DONE / ERR 记账位不进界面变量表。 */
        private static boolean isCallFlag(String key) {
            int dot = key.lastIndexOf('.');
            if (dot < 0) return false;
            String f = key.substring(dot + 1);
            return f.equals("BUSY") || f.equals("OK") || f.equals("ERR") || f.equals("DONE") || f.equals("Q");
        }

        private void writeOrders(GuiWriter out) {
            List<OrderBook.Order> open = orders.open();
            out.value(Component.translatable("mi.factory.orders"), Integer.toString(open.size()));
            long now = level == null ? 0 : level.getGameTime();
            int n = 0;
            for (OrderBook.Order o : open) {
                if (n++ >= 6) break;
                String due = o.deadline == 0 ? "" : " · " + Math.max(0, (o.deadline - now) / 1200) + " min";
                out.line(Component.literal("#" + o.id + " ").append(OrderBook.item(o).getDescription())
                        .append(" " + o.delivered + "/" + o.quantity + " P" + o.priority + due));
            }
            if (!orderError.isEmpty()) out.line(io.github.muxue1230.mi.core.gui.MiText.of(orderError).withStyle(ChatFormatting.RED));
            out.editor(3, "", false, Component.translatable("mi.factory.order_hint"));
            out.button(4, Component.translatable("mi.factory.purge"));
        }

        @Override
        public boolean guiText(ServerPlayer player, int id, String text) {
            if (id == 3 && central()) {
                addOrder(text);
                return true;
            }
            if (id == 6) {
                forceCommand(text);
                return true;
            }
            if (id != 0) return false;
            setProgram(text);
            return true;
        }

        /** 订单栏输入：「物品 数量 [优先级] [期限分钟]」录入，「-编号」删除。 */
        public void addOrder(String text) {
            String t = text.trim();
            if (t.isEmpty()) return;
            orderError = "";
            try {
                if (t.startsWith("-")) {
                    if (!orders.remove(Integer.parseInt(t.substring(1).trim()))) orderError = io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_order");
                } else {
                    orders.add(t, level == null ? 0 : level.getGameTime());
                }
            } catch (NumberFormatException e) {
                orderError = io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_delete");
            } catch (IllegalArgumentException e) {
                orderError = e.getMessage();
            }
            setChanged();
        }

        @Override
        public boolean guiButton(ServerPlayer player, int id) {
            switch (id) {
                case 1 -> setRunning(!running);
                case 2 -> vm.reset();
                case 5 -> {
                    if (!(level instanceof ServerLevel sl)) return false;
                    step(sl);
                }
                case 7 -> {
                    vm.releaseAll();
                    setChanged();
                }
                case 4 -> {
                    if (!central()) return false;
                    orders.purgeDone();
                    setChanged();
                }
                default -> {
                    return false;
                }
            }
            return true;
        }

        // ---------------- 存盘 ----------------

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "program", source);
            tag.putBoolean("running", running);
            tag.putInt("signal", signal);
            if (fastCpu) tag.putBoolean("fast_cpu", true);
            if (!label.isEmpty()) tag.putString("label", label);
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
            CompoundTag mem = new CompoundTag();
            vm.memory().forEach(mem::putDouble);
            tag.put("memory", mem);
            if (!vm.forced().isEmpty()) {
                CompoundTag f = new CompoundTag();
                vm.forced().forEach(f::putDouble);
                tag.put("forced", f);
            }
            CompoundTag cs = vm.saveCallStates();
            if (!cs.isEmpty()) tag.put("call_states", cs);
            if (!orders.all().isEmpty()) tag.put("orders", orders.save());
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            source = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
            running = !tag.contains("running") || tag.getBoolean("running");
            signal = tag.getInt("signal");
            fastCpu = tag.getBoolean("fast_cpu");
            label = tag.getString("label");
            bindings.clear();
            CompoundTag b = tag.getCompound("bindings");
            for (String k : b.getAllKeys()) bindings.put(k, b.getString(k));
            paramOverrides.clear();
            CompoundTag p = tag.getCompound("params");
            for (String k : p.getAllKeys()) {
                if (p.get(k) instanceof NumericTag n) paramOverrides.put(k, n.getAsDouble());
            }
            vm.memory().clear();
            CompoundTag mem = tag.getCompound("memory");
            for (String k : mem.getAllKeys()) {
                if (mem.get(k) instanceof NumericTag n) vm.memory().put(k, n.getAsDouble());
            }
            pkg = ProgramPackage.parse(source);
            program = PlcProgram.parse(source);
            vm.load(program);
            applyPackageParams();
            vm.releaseAll();
            CompoundTag f = tag.getCompound("forced");
            for (String k : f.getAllKeys()) {
                if (f.get(k) instanceof NumericTag n) vm.force(k, n.getAsDouble());
            }
            vm.loadCallStates(tag.getCompound("call_states"));
            orders.load(tag.getCompound("orders"));
        }
    }
}

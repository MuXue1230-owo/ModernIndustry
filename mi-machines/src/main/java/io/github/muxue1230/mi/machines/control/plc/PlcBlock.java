package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.plc.PlcCommand;
import io.github.muxue1230.mi.api.plc.PlcContext;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.BasicControllerBlock;
import io.github.muxue1230.mi.machines.control.ControlReadable;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.machines.control.RecipeSelectable;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.control.ValveControlled;
import io.github.muxue1230.mi.machines.power.EnergyEndpoint;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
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
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
            Containers.dropContents(level, pos, p);
            if (p.pendingDropFastCpu) {
                p.pendingDropFastCpu = false;
                Block.popResource(level, pos, new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get()));
            }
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
        if (PlcHardware.isHardware(stack)) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
                if (p.insertHardware(stack)) {
                    stack.consume(1, player);
                    player.displayClientMessage(Component.translatable("mi.plc.hardware_installed"), true);
                } else {
                    player.displayClientMessage(Component.translatable("mi.plc.hardware_slot_full"), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.getItem() instanceof ProgramCardItem) {
            String card = ProgramCardItem.text(stack);
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
                if (player.isShiftKeyDown() || card == null) {
                    if (p.romSpec() == null) {
                        player.displayClientMessage(Component.translatable("mi.plc.rom.missing"), true);
                    } else {
                        ProgramCardItem.store(stack, p.label().isEmpty() ? "PLC" : p.label(), p.source);
                        player.displayClientMessage(Component.translatable("mi.program_card.saved", p.source.lines().filter(l -> !l.isBlank()).count()), true);
                    }
                } else {
                    if (p.writeProgramToRom(card)) {
                        player.displayClientMessage(Component.translatable("mi.plc.loaded", p.program.networks().size(), p.program.errors().size()), true);
                    } else {
                        player.displayClientMessage(p.romSpec() == null
                                ? Component.translatable("mi.plc.rom.missing")
                                : Component.translatable("mi.plc.rom.too_big", p.romOverflowCost, p.romCapacity()), true);
                    }
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        String text = BasicControllerBlock.bookText(stack);
        if (text == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
            if (p.writeProgramToRom(text)) {
                player.displayClientMessage(Component.translatable("mi.plc.loaded", p.program.networks().size(), p.program.errors().size()), true);
            } else {
                player.displayClientMessage(p.romSpec() == null
                        ? Component.translatable("mi.plc.rom.missing")
                        : Component.translatable("mi.plc.rom.too_big", p.romOverflowCost, p.romCapacity()), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class PlcBlockEntity extends BlockEntity implements GuiDevice, DataLabeled, ProgramHost, Container, EnergyEndpoint, io.github.muxue1230.mi.core.config.MiConfigurable {
        private static final int INLINE_PREVIEW_MAX = 2048;
        private static final int HW_SCHEMA_VERSION = 1;
        /** 硬件插槽：PLC = [0:ROM, 1:RAM, 2:CPU]；工厂中控 = [0:主ROM, 1:库ROM, 2:RAM1, 3:RAM2, 4:CPU]。 */
        private final NonNullList<ItemStack> hw = NonNullList.withSize(5, ItemStack.EMPTY);
        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, 20_000, 20_000, 20_000);
        private boolean powerFault;
        private boolean poweredLastTick;
        private double currentWatts;
        private int romOverflowCost;
        /** 老存档迁移待写入程序（D30）：升级后插槽留空，装齐部件并供电后自动写入主 ROM。 */
        private String pendingProgram = "";
        /** 老存档装过高速处理器：加载后首次 tick 在方块位置掉出 1 个（归类 CISC II，D30）。 */
        boolean pendingDropFastCpu;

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
        private boolean stackFault;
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

        public int mainRomSlot() { return 0; }
        public int libRomSlot() { return central() ? 1 : -1; }
        public int ramSlot1() { return central() ? 2 : 1; }
        public int ramSlot2() { return central() ? 3 : -1; }
        public int cpuSlot() { return central() ? 4 : 2; }

        public @Nullable PlcHardware.RomSpec romSpec() {
            return PlcHardware.romOf(hw.get(mainRomSlot()));
        }

        public @Nullable PlcHardware.RomSpec libRomSpec() {
            int s = libRomSlot();
            return s < 0 ? null : PlcHardware.romOf(hw.get(s));
        }

        public int romCapacity() {
            PlcHardware.RomSpec r = romSpec();
            return r == null ? 0 : r.capacity();
        }

        public int ramCapacity() {
            int cap = 0;
            PlcHardware.RamSpec r1 = PlcHardware.ramOf(hw.get(ramSlot1()));
            if (r1 != null) cap += r1.cells();
            int s2 = ramSlot2();
            if (s2 >= 0) {
                PlcHardware.RamSpec r2 = PlcHardware.ramOf(hw.get(s2));
                if (r2 != null) cap += r2.cells();
            }
            return cap;
        }

        public int maxCallDepth() {
            int depth = 0;
            PlcHardware.RamSpec r1 = PlcHardware.ramOf(hw.get(ramSlot1()));
            if (r1 != null) depth = Math.max(depth, r1.maxCallDepth());
            int s2 = ramSlot2();
            if (s2 >= 0) {
                PlcHardware.RamSpec r2 = PlcHardware.ramOf(hw.get(s2));
                if (r2 != null) depth = Math.max(depth, r2.maxCallDepth());
            }
            return depth;
        }

        public int maxTasks() {
            int t = 0;
            PlcHardware.RamSpec r1 = PlcHardware.ramOf(hw.get(ramSlot1()));
            if (r1 != null) t += r1.maxTasks();
            int s2 = ramSlot2();
            if (s2 >= 0) {
                PlcHardware.RamSpec r2 = PlcHardware.ramOf(hw.get(s2));
                if (r2 != null) t += r2.maxTasks();
            }
            return t;
        }

        public @Nullable PlcHardware.CpuSpec cpuSpec() {
            PlcHardware.CpuSpec raw = PlcHardware.cpuOf(hw.get(cpuSlot()));
            return raw == null ? null : PlcCpuProfiles.ofCpu(raw).toCpuSpec();
        }

        public PlcHardware.Isa currentIsa() {
            PlcHardware.CpuSpec c = cpuSpec();
            return c == null ? PlcHardware.Isa.GENERIC : c.isa();
        }

        /** 按当前处理器架构落地后的主 ROM 占用条数（M5e）。 */
        public int romUsed() {
            return program.isEmpty() ? 0 : vm.bytecode().romInstructions();
        }

        public boolean hasAllHardware() {
            return romSpec() != null && ramCapacity() > 0 && cpuSpec() != null;
        }

        public List<String> missingHardwareParts() {
            List<String> list = new ArrayList<>(3);
            if (romSpec() == null) list.add("ROM");
            if (ramCapacity() <= 0) list.add("RAM");
            if (cpuSpec() == null) list.add("CPU");
            return list;
        }

        public int ramUsed() {
            return vm.usedRamCells();
        }

        public double currentWatts() {
            return currentWatts;
        }

        public String pendingProgram() {
            return pendingProgram;
        }

        public int instructionLimit() {
            PlcHardware.CpuSpec c = cpuSpec();
            return c == null ? 0 : c.budget(central());
        }

        public boolean fastCpu() {
            PlcHardware.CpuSpec c = cpuSpec();
            return c != null && c.tier() >= 2;
        }

        /** 装入一个硬件部件到首个匹配的空插槽；返回是否装入成功。 */
        public boolean insertHardware(ItemStack stack) {
            if (stack.isEmpty()) return false;
            int n = getContainerSize();
            for (int i = 0; i < n; i++) {
                if (hw.get(i).isEmpty() && canPlaceItem(i, stack)) {
                    setItem(i, stack.copyWithCount(1));
                    return true;
                }
            }
            return false;
        }

        /** 兼容便捷方法：尝试往空 CPU 槽装高速处理器（CISC II）。 */
        public boolean installProcessor() {
            return insertHardware(new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get()));
        }

        // ---------------- Container (硬件插槽) ----------------

        @Override
        public int getContainerSize() {
            return central() ? 5 : 3;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < getContainerSize(); i++) {
                if (!hw.get(i).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return slot >= 0 && slot < getContainerSize() ? hw.get(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (slot < 0 || slot >= getContainerSize() || amount <= 0 || hw.get(slot).isEmpty()) return ItemStack.EMPTY;
            ItemStack prev = hw.get(slot).copy();
            ItemStack split = ContainerHelper.removeItem(hw, slot, amount);
            if (!split.isEmpty()) onHardwareSlotChanged(slot, prev, hw.get(slot));
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            if (slot < 0 || slot >= getContainerSize()) return ItemStack.EMPTY;
            ItemStack prev = hw.get(slot);
            hw.set(slot, ItemStack.EMPTY);
            return prev;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot < 0 || slot >= getContainerSize()) return;
            ItemStack prev = hw.get(slot).copy();
            ItemStack next = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Math.min(1, stack.getCount()));
            hw.set(slot, next);
            onHardwareSlotChanged(slot, prev, next);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (stack.isEmpty() || slot < 0 || slot >= getContainerSize()) return false;
            if (slot == mainRomSlot() || slot == libRomSlot()) return PlcHardware.romOf(stack) != null;
            if (slot == ramSlot1() || slot == ramSlot2()) return PlcHardware.ramOf(stack) != null;
            if (slot == cpuSlot()) return PlcHardware.cpuOf(stack) != null;
            return false;
        }

        @Override
        public boolean stillValid(Player player) {
            return !isRemoved() && level != null && level.getBlockEntity(worldPosition) == this
                    && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < getContainerSize(); i++) hw.set(i, ItemStack.EMPTY);
            source = "";
            pkg = ProgramPackage.EMPTY;
            program = PlcProgram.EMPTY;
            vm.reset();
            running = false;
            setChanged();
        }

        private void onHardwareSlotChanged(int slot, ItemStack prev, ItemStack next) {
            if (slot == mainRomSlot()) {
                romOverflowCost = 0;
                if (next.isEmpty()) {
                    // 拔下 ROM：程序随之离开并停机（D20）
                    source = "";
                    pkg = ProgramPackage.EMPTY;
                    program = PlcProgram.EMPTY;
                    vm.load(PlcProgram.EMPTY);
                    running = false;
                    watchdog = false;
                    indexFault = false;
                    programRevision++;
                } else {
                    loadFromRomStack(next);
                }
            } else if (slot == libRomSlot() && libRomSlot() >= 0) {
                if (!source.isEmpty()) {
                    loadFromRomStack(hw.get(mainRomSlot()));
                    if (!program.unresolvedUses().isEmpty()) {
                        running = false;
                    }
                }
            } else if (slot == ramSlot1() || slot == ramSlot2()) {
                if (!prev.isEmpty() && next.isEmpty()) {
                    // 拔下 RAM：数据区清空并停机（D26）
                    vm.reset();
                    running = false;
                    watchdog = false;
                    indexFault = false;
                    stackFault = false;
                }
            } else if (slot == cpuSlot()) {
                if (next.isEmpty()) {
                    running = false;
                    currentWatts = 0;
                    powerFault = false;
                    poweredLastTick = false;
                } else {
                    vm.load(program, currentIsa());
                    vm.setInstructionLimit(instructionLimit());
                    if (romUsed() > romCapacity()) running = false;
                }
            }
            tryFlushPendingProgram();
            setChanged();
        }

        /** 解析 #@use 引用：优先查工厂中控库 ROM（槽 1，独立计容量 D32），再查数据包程序库 PlcLibrary。 */
        private @Nullable PlcProgram.LibrarySource resolveLibrary(String useRef) {
            if (useRef == null || useRef.isBlank()) return null;
            String ref = useRef.strip();
            if (central() && libRomSlot() >= 0) {
                ItemStack libStack = hw.get(libRomSlot());
                String libText = PlcRomItem.readProgram(libStack);
                if (!libText.isEmpty()) {
                    ProgramPackage libPkg = ProgramPackage.parse(libText);
                    String libName = libPkg.name();
                    String prefix = ref.contains("/") ? ref.substring(0, ref.indexOf('/')) : ref;
                    String sym = ref.contains("/") ? ref.substring(ref.lastIndexOf('/') + 1) : ref;
                    if (ref.equalsIgnoreCase("rom") || ref.equalsIgnoreCase("lib") || ref.equalsIgnoreCase("library")
                            || (!libName.isEmpty() && (ref.equalsIgnoreCase(libName) || prefix.equalsIgnoreCase(libName)))
                            || definesSymbol(libText, sym)) {
                        return new PlcProgram.LibrarySource(libText, true);
                    }
                }
            }
            ResourceLocation id = ResourceLocation.tryParse(ref);
            PlcLibrary.Entry entry = id == null ? null : PlcLibrary.INSTANCE.get(id);
            if (entry == null && ref.contains("/")) {
                int slash = ref.lastIndexOf('/');
                ResourceLocation baseId = ResourceLocation.tryParse(ref.substring(0, slash));
                if (baseId != null) entry = PlcLibrary.INSTANCE.get(baseId);
            }
            if (entry != null) return new PlcProgram.LibrarySource(entry.source(), false);
            return null;
        }

        private static boolean definesSymbol(String src, String sym) {
            if (sym.isEmpty()) return false;
            String up = sym.toUpperCase(Locale.ROOT);
            for (String raw : src.replace("\r", "").split("\n")) {
                String line = PlcProgram.stripComment(raw).strip();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                if (parts.length >= 2 && (parts[0].equalsIgnoreCase("FUNCTION") || parts[0].equalsIgnoreCase("FUNCTION_BLOCK"))
                        && parts[1].replace(":", "").replace(";", "").toUpperCase(Locale.ROOT).equals(up)) {
                    return true;
                }
            }
            return false;
        }

        private void loadFromRomStack(ItemStack romStack) {
            String text = PlcRomItem.readProgram(romStack);
            source = text;
            pkg = ProgramPackage.parse(source);
            program = PlcProgram.parse(source, this::resolveLibrary);
            vm.load(program, currentIsa());
            applyPackageParams();
            validateBindings();
            programRevision++;
            watchdog = false;
            indexFault = false;
            stackFault = false;
        }

        private void tryFlushPendingProgram() {
            if (pendingProgram.isEmpty() || !hasAllHardware()) return;
            if (MiServerConfig.plcRequirePower && isPowerStarvedNow()) return;
            ItemStack rom = hw.get(mainRomSlot());
            if (!PlcRomItem.readProgram(rom).isEmpty()) return;
            PlcProgram parsed = PlcProgram.parse(pendingProgram, this::resolveLibrary);
            if (parsed.cost() > romCapacity()) {
                romOverflowCost = parsed.cost();
                return;
            }
            if (writeProgramToRom(pendingProgram)) {
                pendingProgram = "";
                running = true;
                setChanged();
            }
        }

        // ---------------- EnergyEndpoint (LV 供电，D29 / D33) ----------------

        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.LV; }
        @Override public CurrentType currentType() { return CurrentType.ANY; }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }

        @Override
        public long demand() {
            if (!MiServerConfig.plcRequirePower || cpuSpec() == null) return 0;
            return electric.capacity() - electric.stored();
        }

        @Override
        public long accept(long joules, double rpm) {
            electric.resetTick();
            long n = electric.insert(joules, false);
            if (n > 0) {
                if (powerFault && electric.stored() > 0) powerFault = false;
                setChanged();
            }
            return n;
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        private boolean isPowerStarvedNow() {
            if (!MiServerConfig.plcRequirePower || cpuSpec() == null) return false;
            return powerFault || (!poweredLastTick && electric.stored() <= 0);
        }

        @Override
        public @Nullable Container guiContainer() {
            return this;
        }

        @Override
        public List<SlotSpec> guiSlots() {
            if (central()) {
                return List.of(
                        new SlotSpec(0, 16, 22, true),
                        new SlotSpec(1, 48, 22, true),
                        new SlotSpec(2, 80, 22, true),
                        new SlotSpec(3, 112, 22, true),
                        new SlotSpec(4, 144, 22, true));
            }
            return List.of(
                    new SlotSpec(0, 34, 22, true),
                    new SlotSpec(1, 80, 22, true),
                    new SlotSpec(2, 126, 22, true));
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
            vm.setConstants(pkg.resolveParams(paramOverrides));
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
            writeProgramToRom(text);
        }

        /** 把程序写入主 ROM（D20）；无主 ROM 或超出容量返回 false 且保留原 ROM 内容。 */
        public boolean writeProgramToRom(String text) {
            String clipped = text == null ? "" : (text.length() > ProgramCardItem.MAX_LENGTH
                    ? text.substring(0, ProgramCardItem.MAX_LENGTH) : text);
            ItemStack rom = hw.get(mainRomSlot());
            PlcHardware.RomSpec spec = PlcHardware.romOf(rom);
            if (spec == null) return false;
            PlcProgram parsed = PlcProgram.parse(clipped, this::resolveLibrary);
            int loweredCost = io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler.estimateRomInstructions(parsed, currentIsa());
            if (!clipped.isEmpty() && loweredCost > spec.capacity()) {
                romOverflowCost = loweredCost;
                setChanged();
                return false;
            }
            if (!PlcRomItem.writeProgram(rom, clipped, loweredCost)) {
                romOverflowCost = loweredCost;
                setChanged();
                return false;
            }
            romOverflowCost = 0;
            pendingProgram = "";
            source = clipped;
            pkg = ProgramPackage.parse(source);
            program = parsed;
            vm.load(program, currentIsa());
            applyPackageParams();
            validateBindings();
            programRevision++;
            watchdog = false;
            indexFault = false;
            stackFault = false;
            setChanged();
            return true;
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
                stackFault = false;
            }
            setChanged();
        }

        public int signal() {
            return signal;
        }

        /** 不能运行的原因（语言键）；能运行返回 null。 */
        public @Nullable String fault() {
            if (!hasAllHardware()) return "mi.plc.fault.hardware";
            if (!program.unresolvedUses().isEmpty()) return "mi.plc.fault.hardware";
            if (isPowerStarvedNow()) return "mi.plc.fault.power";
            if (!program.errors().isEmpty()) return "mi.plc.fault.errors";
            if (romUsed() > romCapacity()) return "mi.plc.fault.hardware";
            if (ramUsed() > ramCapacity() || program.tasks().size() > maxTasks()) return "mi.plc.fault.ram";
            if (!bindFault.isEmpty()) return "mi.plc.fault.bind_type";
            if (stackFault) return "mi.plc.fault.stack";
            if (watchdog) return "mi.plc.fault.watchdog";
            if (indexFault) return "mi.plc.fault.index";
            if (currentIsa() == PlcHardware.Isa.GENERIC && program.mainCost() > instructionLimit()) return "mi.plc.fault.budget";
            return null;
        }

        /** 停机原因码（对应 ReasonCode 常量）。 */
        public @Nullable ReasonCode reasonCode() {
            if (!hasAllHardware() || !program.unresolvedUses().isEmpty()
                    || romUsed() > romCapacity() || ramUsed() > ramCapacity()
                    || program.tasks().size() > maxTasks()) return ReasonCode.HARDWARE;
            if (isPowerStarvedNow()) return ReasonCode.POWER;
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
            if (pendingDropFastCpu) {
                pendingDropFastCpu = false;
                Block.popResource(level, worldPosition, new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get()));
                setChanged();
            }
            electric.resetTick();
            PlcHardware.CpuSpec cpu = cpuSpec();
            if (!MiServerConfig.plcRequirePower) {
                powerFault = false;
                poweredLastTick = true;
                currentWatts = 0;
            } else if (cpu == null) {
                powerFault = false;
                poweredLastTick = false;
                currentWatts = 0;
            } else {
                double w = running && hasAllHardware() && !program.isEmpty()
                        ? cpu.watts(central(), vm.lastUsed())
                        : cpu.idleWatts();
                long perTick = Math.max(1L, Math.round(w / 20.0));
                if (electric.stored() >= perTick) {
                    electric.extract(perTick, false);
                    powerFault = false;
                    poweredLastTick = true;
                    currentWatts = w;
                } else {
                    powerFault = true;
                    poweredLastTick = false;
                    currentWatts = 0;
                }
            }
            tryFlushPendingProgram();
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
            vm.setRamLimits(ramCapacity(), maxCallDepth());
            vm.scan(new WorldIo(level, now), dt);
            if (vm.stackFault()) {
                stackFault = true;
                running = false;
                setChanged();
            }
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
                switch (f) {
                    case "ROM_USED" -> { return other.romUsed(); }
                    case "ROM_CAP" -> { return other.romCapacity(); }
                    case "RAM_USED" -> { return other.ramUsed(); }
                    case "RAM_CAP" -> { return other.ramCapacity(); }
                    case "SCAN_USED" -> { return other.vm.lastUsed(); }
                    case "SCAN_CAP" -> { return other.instructionLimit(); }
                    case "TASKS_USED" -> { return other.vm.activeTaskCount(); }
                    case "TASKS_CAP" -> { return other.maxTasks(); }
                    case "POWER" -> { return other.currentWatts(); }
                    case "ISA" -> {
                        PlcHardware.CpuSpec c = other.cpuSpec();
                        return c == null ? -1 : c.isa().code;
                    }
                    default -> {}
                }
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
            int budget = MiServerConfig.plcBudgetPerScan * (central() ? 4 : 1)
                    * Math.max(1, instructionLimit() / (central() ? PlcHardware.CPU_GENERIC_1.centralBudget() : PlcHardware.CPU_GENERIC_1.plcBudget()));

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
            meta.putInt("cost", romUsed());
            meta.putInt("limit", instructionLimit());
            meta.putInt("rom_used", romUsed());
            meta.putInt("rom_cap", romCapacity());
            meta.putInt("rom_generic", io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler.estimateRomInstructions(program, PlcHardware.Isa.GENERIC));
            meta.putInt("rom_risc", io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler.estimateRomInstructions(program, PlcHardware.Isa.RISC));
            meta.putInt("rom_cisc", io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler.estimateRomInstructions(program, PlcHardware.Isa.CISC));
            meta.putInt("ram_used", ramUsed());
            meta.putInt("ram_cap", ramCapacity());
            meta.putInt("scan_used", vm.lastUsed());
            meta.putInt("scan_cap", instructionLimit());
            meta.putDouble("power", currentWatts);
            PlcHardware.CpuSpec curCpu = cpuSpec();
            meta.putString("isa", curCpu == null ? "none" : curCpu.isa().id);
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
            for (int i = 0; i < program.diagnostics().size(); i++) {
                var d = program.diagnostics().get(i);
                CompoundTag et = new CompoundTag();
                et.putString("source", d.source());
                et.putInt("line", d.line());
                et.putInt("column", d.column());
                et.putInt("end_column", d.endColumn());
                et.putString("msg", program.errors().get(i).message());
                errList.add(et);
            }
            meta.put("errors", errList);
            out.meta("plc_meta", meta);
            String fault = fault();
            Component state = fault != null ? Component.translatable("mi.plc.state.fault").withStyle(ChatFormatting.RED)
                    : running ? Component.translatable("mi.plc.state.run").withStyle(ChatFormatting.DARK_GREEN)
                    : Component.translatable("mi.plc.state.stop").withStyle(ChatFormatting.GOLD);
            out.value(Component.translatable("mi.gui.state"), state);
            out.value(Component.literal("ROM"), romUsed() + " / " + romCapacity());
            out.value(Component.literal("RAM"), ramUsed() + " / " + ramCapacity());
            out.value(Component.literal("CPU"), vm.lastUsed() + " / " + instructionLimit());
            if (MiServerConfig.plcRequirePower) {
                out.value(Component.translatable("mi.gui.power"), String.format(Locale.ROOT, "%.0f W", currentWatts));
            }
            out.value(Component.translatable("mi.plc.scan"), program.scanTicks() + " tick");
            out.value(Component.translatable("mi.gui.signal"), Integer.toString(signal));
            out.button(1, Component.translatable(running ? "mi.plc.stop" : "mi.plc.run"));
            out.button(2, Component.translatable("mi.plc.reset"));
            out.button(8, Component.translatable("mi.plc.rom_to_card"));
            out.button(9, Component.translatable("mi.plc.card_to_rom"));
            if (!running) {
                out.button(5, Component.translatable("mi.plc.step"));
                out.value(Component.translatable("mi.plc.scans"), Long.toString(scans));
            }
            if (fault != null) {
                if ("mi.plc.fault.hardware".equals(fault) && !missingHardwareParts().isEmpty()) {
                    out.line(Component.translatable("mi.plc.fault.hardware_missing", String.join(" / ", missingHardwareParts())).withStyle(ChatFormatting.RED));
                } else if ("mi.plc.fault.ram".equals(fault)) {
                    out.line(Component.translatable("mi.plc.fault.ram", ramUsed(), ramCapacity()).withStyle(ChatFormatting.RED));
                } else {
                    out.line(Component.translatable(fault).withStyle(ChatFormatting.RED));
                }
            }
            if (romOverflowCost > 0) {
                out.line(Component.translatable("mi.plc.rom.too_big", romOverflowCost, romCapacity()).withStyle(ChatFormatting.RED));
            }
            if (!pendingProgram.isEmpty()) {
                out.line(Component.translatable("mi.plc.pending_migration").withStyle(ChatFormatting.GOLD));
            }
            for (int i = 0; i < Math.min(4, program.diagnostics().size()); i++) {
                var d = program.diagnostics().get(i);
                String prefix = d.source().isEmpty() ? "" : d.source() + " ";
                out.line(Component.translatable("mi.plc.source_error", prefix, d.line(), d.column(),
                        io.github.muxue1230.mi.core.gui.MiText.of(program.errors().get(i).message())).withStyle(ChatFormatting.RED));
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
                case 8 -> {
                    ItemStack card = findProgramCard(player);
                    if (card.isEmpty()) {
                        player.displayClientMessage(Component.translatable("mi.plc.card_missing"), true);
                    } else if (romSpec() == null) {
                        player.displayClientMessage(Component.translatable("mi.plc.rom.missing"), true);
                    } else {
                        ProgramCardItem.store(card, label.isEmpty() ? "PLC" : label, source);
                        player.displayClientMessage(Component.translatable("mi.program_card.saved", source.lines().filter(l -> !l.isBlank()).count()), true);
                    }
                }
                case 9 -> {
                    ItemStack card = findProgramCard(player);
                    String cardText = card.isEmpty() ? null : ProgramCardItem.text(card);
                    if (card.isEmpty() || cardText == null) {
                        player.displayClientMessage(Component.translatable("mi.plc.card_missing"), true);
                    } else if (writeProgramToRom(cardText)) {
                        player.displayClientMessage(Component.translatable("mi.plc.loaded", program.networks().size(), program.errors().size()), true);
                    } else {
                        player.displayClientMessage(romSpec() == null
                                ? Component.translatable("mi.plc.rom.missing")
                                : Component.translatable("mi.plc.rom.too_big", romOverflowCost, romCapacity()), true);
                    }
                }
                default -> {
                    return false;
                }
            }
            return true;
        }

        private static ItemStack findProgramCard(ServerPlayer player) {
            if (player.getMainHandItem().getItem() instanceof ProgramCardItem) return player.getMainHandItem();
            if (player.getOffhandItem().getItem() instanceof ProgramCardItem) return player.getOffhandItem();
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack s = player.getInventory().getItem(i);
                if (s.getItem() instanceof ProgramCardItem) return s;
            }
            return ItemStack.EMPTY;
        }

        // ---------------- 存盘 ----------------

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putInt("hw_v", HW_SCHEMA_VERSION);
            ContainerHelper.saveAllItems(tag, hw, registries);
            electric.save(tag);
            tag.putBoolean("running", running);
            tag.putInt("signal", signal);
            if (!pendingProgram.isEmpty()) io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "pending_program", pendingProgram);
            if (pendingDropFastCpu) tag.putBoolean("pending_drop_fast_cpu", true);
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
            CompoundTag arr = vm.saveArrays();
            if (!arr.isEmpty()) tag.put("arrays", arr);
            if (!vm.forced().isEmpty()) {
                CompoundTag f = new CompoundTag();
                vm.forced().forEach(f::putDouble);
                tag.put("forced", f);
            }
            CompoundTag cs = vm.saveCallStates();
            if (!cs.isEmpty()) tag.put("call_states", cs);
            CompoundTag ts = vm.saveTaskStates();
            if (!ts.isEmpty()) tag.put("task_states", ts);
            if (!orders.all().isEmpty()) tag.put("orders", orders.save());
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            // 纯配置（M6 / D20）：只导程序文本、标签、绑定表和参数，严禁导 ROM/RAM/CPU 物品或电量/内存
            if (!label.isEmpty()) tag.putString("label", label);
            String prog = pendingProgram.isEmpty() ? source : pendingProgram;
            if (!prog.isEmpty()) io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "program", prog);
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
            if (tag.contains("label")) setLabel(tag.getString("label"));
            Map<String, String> copiedBindings = new java.util.LinkedHashMap<>();
            CompoundTag b = tag.getCompound("bindings");
            for (String k : b.getAllKeys()) copiedBindings.put(k, b.getString(k));
            setBindings(copiedBindings);
            Map<String, Double> copiedParams = new java.util.LinkedHashMap<>();
            CompoundTag p = tag.getCompound("params");
            for (String k : p.getAllKeys()) {
                if (p.get(k) instanceof NumericTag n) copiedParams.put(k, n.getAsDouble());
            }
            setParamOverrides(copiedParams);
            String prog = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
            if (!prog.isEmpty()) {
                if (prog.equals(source)) {
                    pendingProgram = "";
                } else if (PlcRomItem.hasProgram(hw.get(mainRomSlot())) || !writeProgramToRom(prog)) {
                    // 复制器不覆盖已有程序。没有可写空片时停机，等玩家提供合适的 ROM。
                    pendingProgram = prog;
                    running = false;
                }
            }
            setChanged();
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            for (int i = 0; i < hw.size(); i++) hw.set(i, ItemStack.EMPTY);
            boolean legacy = !tag.contains("hw_v");
            if (legacy) {
                // 老存档迁移（D22 / D30）：插槽留空、停机，程序保底暂存，高速处理器掉出为 CISC II
                String oldProgram = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
                pendingProgram = oldProgram == null ? "" : oldProgram;
                pendingDropFastCpu = tag.getBoolean("fast_cpu");
                source = "";
                running = false;
            } else {
                ContainerHelper.loadAllItems(tag, hw, registries);
                electric.load(tag);
                pendingProgram = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "pending_program");
                pendingDropFastCpu = tag.getBoolean("pending_drop_fast_cpu");
                source = PlcRomItem.readProgram(hw.get(mainRomSlot()));
                running = !tag.contains("running") || tag.getBoolean("running");
            }
            signal = tag.getInt("signal");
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
            program = PlcProgram.parse(source, this::resolveLibrary);
            vm.load(program, currentIsa());
            vm.loadArrays(tag.getCompound("arrays"));
            applyPackageParams();
            vm.releaseAll();
            CompoundTag f = tag.getCompound("forced");
            for (String k : f.getAllKeys()) {
                if (f.get(k) instanceof NumericTag n) vm.force(k, n.getAsDouble());
            }
            vm.loadCallStates(tag.getCompound("call_states"));
            vm.loadTaskStates(tag.getCompound("task_states"));
            orders.load(tag.getCompound("orders"));
        }
    }
}

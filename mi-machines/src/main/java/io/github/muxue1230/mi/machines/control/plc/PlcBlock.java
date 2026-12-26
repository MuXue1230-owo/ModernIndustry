package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.api.plc.PlcExpansionItem;
import io.github.muxue1230.mi.plc.runtime.RetainChip;
import io.github.muxue1230.mi.plc.runtime.RetainedMemory;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.codegen.ProgramSourceMap;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.ImageException;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.IrCompiler;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.ScanBatch;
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
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** PLC and central controller. Only a validated binary can enter a hardware scan. */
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
        return level.getBlockEntity(pos) instanceof PlcBlockEntity p ? p.pin(direction.getOpposite()) : 0;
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
                    } else if (p.source.isEmpty() && p.romUsed() > 0) {
                        player.displayClientMessage(Component.translatable("mi.plc.no_source"), true);
                    } else {
                        ProgramCardItem.store(stack, p.label().isEmpty() ? "PLC" : p.label(), p.source);
                        player.displayClientMessage(Component.translatable("mi.program_card.saved", p.source.lines().filter(l -> !l.isBlank()).count()), true);
                    }
                } else {
                    if (p.writeProgramToRom(card)) {
                        player.displayClientMessage(Component.translatable("mi.plc.installed", p.romUsed()), true);
                    } else {
                        player.displayClientMessage(p.buildFailure(), true);
                    }
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        String text = BasicControllerBlock.bookText(stack);
        if (text == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PlcBlockEntity p) {
            if (p.writeProgramToRom(text)) {
                player.displayClientMessage(Component.translatable("mi.plc.installed", p.romUsed()), true);
            } else {
                player.displayClientMessage(p.buildFailure(), true);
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
        private static final int HW_SCHEMA_VERSION = 2;
        /** 硬件插槽：PLC = [0:ROM, 1:RAM, 2:CPU]；工厂中控 = [0:主ROM, 1:库ROM, 2:RAM1, 3:RAM2, 4:CPU]。 */
        private final NonNullList<ItemStack> hw = NonNullList.withSize(PlcSocket.MAX, ItemStack.EMPTY);
        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, 20_000, 20_000, 20_000);
        private boolean powerFault;
        private boolean poweredLastTick;
        private double currentWatts;
        private double temperature = 20, ambientC = 20;
        private long nextAmbientSample;
        private int poweredTicks;
        private int romOverflowCost;
        /** 老存档迁移待写入程序（D30）：升级后插槽留空，装齐部件并供电后自动写入主 ROM。 */
        private String pendingProgram = "";
        private @Nullable Settings staged;
        private @Nullable PlcRequirements requiredRom;
        /** 老存档装过高速处理器：加载后首次 tick 在方块位置掉出 1 个（归类 CISC II，D30）。 */
        boolean pendingDropFastCpu;

        private String source = "";
        private ProgramPackage pkg = ProgramPackage.EMPTY;
        private final Map<String, String> bindings = new java.util.LinkedHashMap<>();
        private final Map<String, Double> paramOverrides = new java.util.LinkedHashMap<>();
        private String bindFault = "";
        private boolean bindingMissing;
        private int programRevision;
        // The source is editor metadata. Only a successful POST installs an executable runtime.
        private @Nullable PlcProgram diagramProgram;
        private @Nullable PlcRuntime runtime;
        private @Nullable BoardBios.Result startup;
        private @Nullable BiosDisplay display;
        private boolean videoRecovery;
        private @Nullable DisplayFrame captured;
        private byte[] videoRegisters;
        private boolean debugOff;
        private long panelSeen = Long.MIN_VALUE, panelSample = Long.MIN_VALUE;
        private final PlcRequests requests = new PlcRequests();
        // This latch belongs to the chassis, independent of its replaceable CPU, ROM and firmware.
        private boolean reviewRequired;
        private int imageBytes;
        private String bootFault = "";
        private String buildError = "";
        private @Nullable ProgramSourceMap.Site buildSite;
        private record BiosIssue(ProgramSourceMap.Site site, String reason, boolean runtime) {}
        // A failed trial burn and a fault from the installed B chip can refer to different sources.
        private @Nullable BiosIssue biosDraftIssue, biosBootIssue;
        private record ProgramStop(String reason, String image, int pc, ProgramSourceMap.Site site) {}
        private @Nullable ProgramStop programStop;
        private boolean running = true;
        private boolean recoveryRom;
        private UUID chassisId = UUID.randomUUID();
        private long epoch, bootGeneration, profileVersion, schedulingTick;
        private boolean checkpointDue;
        private @Nullable ScanBatch.Event schedulingFault;
        private boolean pendingTried;
        private boolean migrationStop;
        private int signal;
        private String label = "";
        private long lastScan = Long.MIN_VALUE / 2;
        private long cachedVersion = -1;
        private long cachedAt;
        private List<DataLabeled> devices = List.of();
        private List<String> missing = List.of();
        private long scans;
        private final OrderBook orders = new OrderBook();
        private final PlcRoom room = new PlcRoom(this);
        private String orderError = "";

        public PlcRoom room() { return room; }

        private @Nullable PlcSpiRack spi;

        public int networkRate() { return spi == null ? DataNetwork.BASE : spi.networkRate(); }

        @Nullable PlcSpiRack onlineRack(ServerLevel level) {
            return spi != null && !isRemoved() && getLevel() == level && level.isLoaded(worldPosition)
                    && level.shouldTickBlocksAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                    && (runtime != null || booting()) && bootFault().isEmpty() && !isPowerStarvedNow() ? spi : null;
        }

        private int pin(Direction face) { return spi == null ? signal : spi.signal(face, signal); }

        CompoundTag exchangeSpi(int slot, int frame, long now) {
            if (spi == null) throw new IllegalArgumentException("SPI_NO_CARD");
            return spi.exchange(slot, frame, now);
        }

        private int digestRevision = -1;
        private String digest = "";

        String programDigest() {
            if (imageBytes == 0 || runtime == null) return "";
            if (digestRevision != programRevision) {
                var bytes = installedImage();
                digest = bytes.length == 0 ? "" : Binary.digest(bytes);
                digestRevision = programRevision;
            }
            return digest;
        }

        /** 工厂中控才有订单簿。 */
        public @Nullable OrderBook orders() {
            return central() ? orders : null;
        }

        public boolean central() {
            return getBlockState().getBlock() instanceof PlcBlock b && b.central;
        }

        public int mainRomSlot() { return 0; }
        public int libRomSlot() { return central() ? 1 : -1; }
        public int biosSlot() { return sockets().indexOf(PlcSocket.BIOS); }
        public String biosSource() { return PlcRomItem.readProgram(hw.get(biosSlot())); }
        public byte[] installedBios() {
            try {
                var data = PlcRomItem.readImage(hw.get(biosSlot()));
                if (data.length != 0) Mirm.read(data);
                return data;
            } catch (IllegalArgumentException damaged) {
                return new byte[0];
            }
        }

        private @Nullable BoardBios.Result startBios(byte[] primary) {
            if (model() == null || ramCapacity() == 0) return null;
            var chip = hw.get(biosSlot());
            if (!PlcRomItem.hasProgram(chip)) return null;
            try {
                return BiosChip.reset(hardware(), chip, PlcRomItem.readImage(chip), primary,
                        central() ? hw.get(libRomSlot()) : ItemStack.EMPTY, expansion(0), expansion(1), PlcRomItem.hasLines(chip));
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException("BIOS_POST " + diagnostic(failure), failure);
            }
        }

        public boolean booting() { return startup != null && startup.waiting(); }

        /** The B bank can wait on a hardware clock or hold POST without changing either application chip. */
        private boolean handoff(@Nullable BoardBios.Result boot) {
            startup = boot;
            if (spi != null && !booting()) spi.handoff(boot);
            if (boot == null) return true;
            if (boot.waiting()) return false;
            if (!boot.held()) return true;
            running = false;
            if (spi != null) spi.reset();
            bootFault = "BIOS_HOLD " + boot.hold();
            return false;
        }

        private void activate(@Nullable PlcRuntime prepared) {
            if (prepared != null && startup != null) startup.handoff(prepared.machine().bios());
            runtime = prepared;
        }

        /** No worker or preview can clock a physical pin. All power rails sample before the first TX. */
        void clockBios(ServerLevel level, long now) {
            if (!booting() || !poweredLastTick || !bootFault().isEmpty() || quarantined()) return;
            try {
                if (spi != null) {
                    spi.capture(level);
                    spi.commitReset(startup.machine(), now);
                }
                var next = startup.resume(now, instructionLimit());
                if (next.waiting()) {
                    startup = next;
                    if (spi != null) spi.tick(level, now, true);
                    captured = null;
                    markRuntimeChanged();
                    return;
                }
                display = null;
                captured = null;
                BoardBios.checkConsole(hardware(), next);
                if (handoff(next)) {
                    loadPrimary(PlcRomItem.readImage(hw.get(mainRomSlot())));
                    // A panel can sample later this tick. Bind the new SRAM before it sees
                    // a dark frame and drops the input session that just completed POST.
                    if (panelSeen != Long.MIN_VALUE) {
                        clockDisplay(true, List.of());
                        panelSample = now;
                    }
                }
                if (spi != null) spi.tick(level, now, running && runtime != null && bootFault.isEmpty());
                setChanged();
            } catch (RuntimeException failure) {
                startup = null;
                display = null;
                captured = null;
                safeStop();
                failBoot(new IllegalArgumentException("BIOS_POST " + diagnostic(failure), failure));
                setChanged();
            }
        }

        public String installBios(String listing) {
            biosDraftIssue = null;
            try {
                var program = BiosChip.build(hardware(), listing);
                byte[] bytes = program.image();
                return burnBios(bytes, listing, ProgramSourceMap.encode(program, bytes, listing));
            } catch (RuntimeException failure) {
                var site = compileSite(failure, listing);
                if (site != null) biosDraftIssue = new BiosIssue(site, diagnostic(failure), false);
                return diagnostic(failure);
            }
        }

        public String installBiosImage(byte[] bytes) {
            biosDraftIssue = null;
            return burnBios(bytes, "", new byte[0]);
        }

        private String burnBios(byte[] bytes, String listing, byte[] lines) {
            if (quarantined()) return "FAULT_WORKER_TIMEOUT";
            var socket = hw.get(biosSlot());
            if (!PlcSocket.BIOS.accepts(socket)) return "BIOS_SLOT_EMPTY";
            if (model() == null) return "POST_01_NO_CPU";
            if (ramCapacity() == 0) return "POST_02_NO_RAM";
            try {
                // Dry-run the candidate against copies. No publish, world mutation or partial burn on failure.
                var candidate = BiosChip.reset(hardware(), socket, bytes, installedImage(),
                        central() ? hw.get(libRomSlot()) : ItemStack.EMPTY, expansion(0), expansion(1), lines.length > 0);
                BoardBios.checkConsole(hardware(), candidate);
                var chip = socket.copy();
                if (!PlcRomItem.writeBios(chip, bytes, listing, lines)) return "BIOS_INVALID_IMAGE";
                hw.set(biosSlot(), chip);
                running = false;
                reloadRom();
                setChanged();
                return "";
            } catch (BoardBios.BootFault stop) {
                var site = ProgramSourceMap.locate(lines, Binary.digest(bytes), listing, stop.sourcePc());
                if (site != null) biosDraftIssue = new BiosIssue(site, diagnostic(stop), true);
                return diagnostic(stop);
            } catch (RuntimeException failure) {
                return diagnostic(failure);
            }
        }

        public int ramSlot1() { return central() ? 2 : 1; }
        public int ramSlot2() { return central() ? 3 : -1; }
        public int cpuSlot() { return central() ? 4 : 2; }

        private List<PlcSocket> sockets() { return PlcSocket.sockets(central()); }
        public int backplaneSlot() { return central() ? 5 : 3; }
        public int upsSlot() { return backplaneSlot() + 1; }
        public int nvramSlot(int index) {
            if (index < 0 || index >= 4) throw new IndexOutOfBoundsException(index);
            return (central() ? 9 : 8) + index;
        }
        public boolean hasBackplane() { return hw.get(backplaneSlot()).is(MiItems.PLC_BACKPLANE.get()); }

        private PlcExpansionCard expansion(int slot) {
            if (!central()) return null;
            var item = hw.get(sockets().indexOf(slot == 0 ? PlcSocket.X0 : PlcSocket.X1)).getItem();
            return item instanceof PlcExpansionItem provider ? provider.plcCard() : null;
        }

        private List<Integer> nvramSizes() {
            if (!hasBackplane()) return List.of();
            List<Integer> sizes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                if (hw.get(nvramSlot(i)).getItem() instanceof PlcNvramItem chip) sizes.add(chip.bytes());
            }
            return sizes;
        }

        public int nvramCapacity() { return nvramSizes().stream().mapToInt(Integer::intValue).sum(); }

        private List<RetainChip> readChips() {
            if (!hasBackplane()) return List.of();
            var chips = new ArrayList<RetainChip>();
            for (int i = 0; i < 4; i++) {
                var stack = hw.get(nvramSlot(i));
                if (stack.getItem() instanceof PlcNvramItem chip) chips.add(chip.read(stack));
            }
            return chips;
        }

        private void commitChips(boolean scan, boolean check) {
            var live = runtime;
            if (live == null || !hasBackplane()) return;
            int mask = live.commitChips(scan, check);
            if (mask == 0) return;
            for (int slot = 0, index = 0; slot < 4; slot++) {
                var stack = hw.get(nvramSlot(slot));
                if (!(stack.getItem() instanceof PlcNvramItem chip)) continue;
                if ((mask & (1 << index)) != 0) chip.write(stack, live.chip(index));
                index++;
            }
            setChanged();
            if (live.worn()) throw new IllegalStateException("FAULT_NVRAM_WORN");
        }

        /** Prevent stranding installed chips in sockets that disappear without their backplane. */
        public boolean canUnplug(int slot) {
            if (slot == backplaneSlot()) {
                var layout = sockets();
                for (int i = 0; i < layout.size(); i++) {
                    if (layout.get(i).needsBackplane(central()) && !hw.get(i).isEmpty()) return false;
                }
            }
            return true;
        }

        @Override
        public boolean canTakeItem(Container target, int slot, ItemStack stack) { return canUnplug(slot); }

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

        private int ramBytes(int slot, @Nullable List<Integer> chips) {
            var ram = slot < 0 ? null : PlcHardware.ramOf(hw.get(slot));
            if (ram == null) return 0;
            if (chips != null) chips.add(ram.bytes());
            return ram.bytes();
        }

        /** Fault and power checks only need a total. POST also needs chips in slot order. */
        private int countRam(@Nullable List<Integer> chips) {
            int total = ramBytes(ramSlot1(), chips) + ramBytes(ramSlot2(), chips);
            if (hasBackplane()) {
                for (int slot = upsSlot() + 1; slot < nvramSlot(0); slot++) total += ramBytes(slot, chips);
            }
            return total;
        }

        private List<Integer> installedRam() {
            List<Integer> chips = new ArrayList<>(4);
            countRam(chips);
            return chips;
        }

        public int ramCapacity() { return countRam(null); }

        public int maxTasks() {
            return hardware().taskLimit();
        }

        public @Nullable CpuModel model() { return PlcHardware.modelOf(hw.get(cpuSlot())); }

        public @Nullable PlcHardware.CpuSpec cpuSpec() {
            var model = model();
            return model == null ? null : PlcCpuProfiles.INSTANCE.spec(model);
        }

        public PlcHardware.Isa currentIsa() {
            var cpu = cpuSpec();
            return cpu == null ? PlcHardware.Isa.GENERIC : cpu.isa();
        }

        public int romUsed() { return imageBytes; }

        private Hardware hardware() {
            var cpu = model();
            return new Hardware(cpu == null ? null : cpu.hardware, romCapacity(), installedRam(), nvramSizes());
        }

        private boolean hasMainHardware() {
            return romSpec() != null && ramCapacity() > 0 && cpuSpec() != null;
        }

        public boolean hasAllHardware() {
            return hasMainHardware() || (booting() || startup != null && startup.held())
                    && ramCapacity() > 0 && cpuSpec() != null;
        }

        public List<String> missingHardwareParts() {
            List<String> list = new ArrayList<>(3);
            if (romSpec() == null && !hasAllHardware()) list.add("ROM");
            if (ramCapacity() <= 0) list.add("RAM");
            if (cpuSpec() == null) list.add("CPU");
            return list;
        }

        public int ramUsed() {
            return (runtime == null ? 0 : runtime.ramUsed()) + videoBytes();
        }

        public int videoBytes() { return display == null ? 0 : display.plane().bytes(); }
        public boolean debugEnabled() { return !debugOff; }

        /** Front-panel switch. The firmware samples the pin on the committed CPU only. */
        public void setDebugEnabled(boolean enabled) {
            if (enabled == debugEnabled()) return;
            debugOff = !enabled;
            epoch++;
            if (panelSeen != Long.MIN_VALUE) clockDisplay(true, List.of());
            setChanged();
        }

        DisplayFrame scanout(long now) {
            panelSeen = now;
            // Panel ticks run between Pre and Post. Never draw into an already detached scan here.
            if (captured == null) captured = DisplayFrame.capture(display);
            return captured;
        }

        private int postCode() {
            if (!bindFault.isEmpty()) return ImageException.Code.BINDING_MISMATCH.ordinal() + 1;
            if (reviewRequired) return 255;
            if (bootFault.isEmpty() || bootFault.startsWith("BIOS_HOLD ")) return 0;
            for (var code : ImageException.Code.values()) if (bootFault.startsWith(code.name())) return code.ordinal() + 1;
            return runtime != null && runtime.fault() != null ? 0 : 255;
        }

        private void clockDisplay(boolean connected, List<Bios.Event> events) {
            captured = null;
            var active = runtime;
            var bios = active != null ? active.machine().bios() : booting() ? startup.machine() : null;
            boolean message = false;
            if (display == null) {
                if (!connected || model() == null || isPowerStarvedNow()) return;
                int capacity = ramCapacity();
                if (capacity < 16384 || capacity > io.github.muxue1230.mi.plc.bus.MemoryLayout.MAX_RAM) return;
                var boot = videoRecovery ? null : startup;
                display = new BiosDisplay(hardware(), bios, boot);
                if (videoRegisters != null) display.resume(videoRegisters);
                else message = boot != null && !boot.events().isEmpty();
                videoRegisters = null;
            }
            var pins = new BiosDisplay.Pins(connected, !debugOff, running, postCode(), missing.size(),
                    lastUsed(), instructionLimit(), (int) Math.round(currentWatts), (int) Math.round(temperature * 10),
                    active == null ? 0 : active.ramUsed(), active == null ? 0 : active.machine().stackPeak());
            try {
                if (booting()) display.present(bios, pins, bios.drainEvents());
                else {
                    if (message) display.present(bios, pins, startup.events());
                    if (!message || !events.isEmpty()) display.present(bios, pins, events);
                }
            } catch (RuntimeException failure) {
                if (startup == null || startup.video() == null || videoRecovery) throw failure;
                // A broken B-bank ISR must never take down the tick loop or be retried every tick.
                videoRecovery = true;
                display = null;
                trip("BIOS_VIDEO " + diagnostic(failure));
                clockDisplay(connected, List.of());
                return;
            }
            if (!connected) display = null;
        }

        public double currentWatts() {
            return currentWatts;
        }

        public String pendingProgram() {
            return pendingProgram;
        }

        public int instructionLimit() {
            PlcHardware.CpuSpec c = cpuSpec();
            if (c == null) return 0;
            if (booting()) return PlcSupply.cycles(startup.cycleBudget(), temperature);
            int nominal = c.budget(central());
            return PlcSupply.cycles(runtime == null ? nominal : runtime.machine().cycleBudget(nominal), temperature);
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
            return sockets().size();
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
            if (slot < 0 || slot >= getContainerSize() || amount <= 0 || hw.get(slot).isEmpty() || !canUnplug(slot)) return ItemStack.EMPTY;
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
            if (!prev.isEmpty()) onHardwareSlotChanged(slot, prev, ItemStack.EMPTY);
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
            var socket = sockets().get(slot);
            return (!socket.needsBackplane(central()) || hasBackplane()) && socket.accepts(stack);
        }

        @Override
        public boolean stillValid(Player player) {
            return !isRemoved() && level != null && level.getBlockEntity(worldPosition) == this
                    && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < getContainerSize(); i++) hw.set(i, ItemStack.EMPTY);
            if (central()) room.libraryChanged();
            source = "";
            biosDraftIssue = null;
            pkg = ProgramPackage.EMPTY;
            imageBytes = 0;
            invalidateRuntime();
            spi = null;
            running = false;
            setChanged();
        }

        private void onHardwareSlotChanged(int slot, ItemStack prev, ItemStack next) {
            if (ItemStack.matches(prev, next)) return;
            pendingTried = false;
            if (!prev.isEmpty() || runtime != null) running = false;
            if (slot == libRomSlot()) {
                recoveryRom = PlcRomItem.rescue(next);
                room.libraryChanged();
            }
            if (slot == cpuSlot()) {
                powerFault = poweredLastTick = false;
                currentWatts = 0;
            }
            buildError = "";
            buildSite = null;
            biosDraftIssue = null;
            romOverflowCost = 0;
            reloadRom();
            tryFlushPendingProgram();
            setChanged();
        }

        private void invalidateRuntime() {
            invalidateForecast();
            epoch++;
            bootGeneration++;
            if (runtime != null || booting()) safeStop();
            display = null;
            captured = null;
            startup = null;
            biosBootIssue = null;
            videoRecovery = false;
            videoRegisters = null;
            runtime = null;
            diagramProgram = null;
            if (requests.hasTransactions()) reviewRequired = true;
            if (reviewRequired) running = false;
            requests.clear();
            missing = List.of();
            bootFault = "";
            programStop = null;
        }

        private String libraryDigest() {
            if (!central() || recoveryRom) return "";
            var chip = hw.get(libRomSlot());
            if (!PlcRomItem.hasProgram(chip)) return "";
            String library = PlcRomItem.readProgram(chip);
            if (library.isEmpty()) return "";
            if (!PlcRomItem.legacy(chip)) Mirm.read(PlcRomItem.readImage(chip));
            return Binary.digest(library.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        private PlcRuntime post(byte[] image) {
            byte[] rescue = central() && recoveryRom ? PlcRomItem.readImage(hw.get(libRomSlot())) : null;
            var prepared = PlcRuntime.boot(hardware(), central(), PlcCpuProfiles.INSTANCE.machine(), image,
                    null, libraryDigest(), rescue, readChips(), expansion(0), expansion(1));
            var machine = prepared.machine();
            var fees = new java.util.LinkedHashMap<Integer, Integer>();
            for (var box : machine.bios().cpu().boot().metadata().mailboxes()) {
                var id = ResourceLocation.tryParse(box.name());
                if (id == null) throw new IllegalArgumentException("INVALID_COMMAND " + box.name());
                var command = MiApi.plc().command(id).orElseThrow(() -> new IllegalArgumentException("MISSING_COMMAND " + id));
                fees.put(box.id(), command.schema().cycles());
            }
            for (var call : machine.layout().commands()) {
                var command = MiApi.plc().command(ResourceLocation.parse(call.name())).orElseThrow();
                if (!command.schema().accepts(call.strings().keySet(), call.inputs().keySet())) {
                    throw new IllegalArgumentException("INVALID_ARGUMENTS " + call.name());
                }
            }
            if (!fees.isEmpty()) machine.commandCosts(fees);
            return prepared;
        }

        /** 解析 #@use 引用：优先查工厂中控库 ROM（槽 1，独立计容量 D32），再查数据包程序库 PlcLibrary。 */
        private @Nullable PlcProgram.LibrarySource resolveLibrary(String useRef) {
            if (useRef == null || useRef.isBlank()) return null;
            String ref = useRef.strip();
            if (central() && !recoveryRom) {
                ItemStack libStack = hw.get(libRomSlot());
                String libText = PlcRomItem.readProgram(libStack);
                if (io.github.muxue1230.mi.plc.frontend.ParsedProgram.matchesLibrary(libText, ref)) {
                    return new PlcProgram.LibrarySource(libText, true);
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

        private void reloadRom() { reloadRom(null); }

        private void reloadRom(@Nullable CompoundTag saved) {
            invalidateRuntime();
            if (central()) {
                var rack = new PlcSpiRack(this);
                spi = rack.populated() ? rack : null;
            }
            if (quarantined()) {
                running = false;
                bootFault = "FAULT_WORKER_TIMEOUT";
                return;
            }
            programRevision++;
            var rom = hw.get(mainRomSlot());
            source = PlcRomItem.readProgram(rom);
            pkg = ProgramPackage.parse(source);
            validateBindings();
            imageBytes = 0;
            try {
                var image = PlcRomItem.readImage(rom);
                imageBytes = image.length;
                if (!powerFault) {
                    var boot = startBios(image);
                    if (boot != null && boot.waiting() && saved != null) {
                        if (saved.getBoolean("bios_pending")) throw new IllegalArgumentException("BIOS_INTERRUPTED");
                        if (saved.contains("bios_boundary")) {
                            boot = boot.resumeBoundary(BinaryTags.get(saved, "bios_boundary", boot.boundaryLimit()));
                        } else if (saved.contains("bios_frames") || saved.contains("plc_boundary")) {
                            boot = boot.completed(saved.getString("bios_digest"), saved.getInt("bios_frames"),
                                    saved.getLong("bios_ticks"), saved.getInt("bios_peak"), saved.getInt("bios_video"),
                                    saved.getInt("bios_input"));
                        } else if (saved.contains("plc_fault") || saved.getBoolean("plc_review")) {
                            // A halted machine must not restart a live transaction when its chunk loads.
                            running = false;
                            return;
                        }
                    }
                    if (!handoff(boot)) return;
                }
                loadPrimary(image);
            } catch (RuntimeException failure) {
                failBoot(failure);
            }
        }

        private void loadPrimary(byte[] image) {
            var rom = hw.get(mainRomSlot());
            if (!PlcRomItem.hasProgram(rom)) return;
            if (PlcRomItem.legacy(rom)) {
                bootFault = "LEGACY_ROM";
                running = false;
                return;
            }
            if (image.length == 0) throw new IllegalArgumentException("INVALID_FORMAT");
            if (hasMainHardware() && !powerFault) {
                activate(post(image));
                if (!source.isEmpty()) runtime.machine().traceFaults();
                if (requiredRom != null && requiredRom.equals(PlcRequirements.describe(central(), image))) requiredRom = null;
            }
            validateBindings();
        }

        private void failBoot(RuntimeException failure) {
            bootFault = diagnostic(failure);
            if (failure.getCause() instanceof BoardBios.BootFault stop) {
                var chip = hw.get(biosSlot());
                var site = PlcRomItem.locate(chip, Binary.digest(installedBios()), biosSource(), stop.sourcePc());
                if (site != null) biosBootIssue = new BiosIssue(site, bootFault, true);
            }
            running = false;
        }

        /**
         * Commission a newly placed empty chassis using three real parts held by the construction machine.
         * The caller retains all three parts on failure. The builder is the programmer, so the target may be unpowered.
         */
        public boolean installFactoryKit(ItemStack cpu, ItemStack ram, ItemStack rom) {
            if (!isEmpty() || pendingProgram.isEmpty() || requiredRom != null || runtime != null
                    || cpu.getCount() != 1 || ram.getCount() != 1 || rom.getCount() != 1
                    || !canPlaceItem(cpuSlot(), cpu) || !canPlaceItem(ramSlot1(), ram) || !canPlaceItem(mainRomSlot(), rom)
                    || PlcRomItem.hasProgram(rom) || PlcRomItem.rescue(rom)) return false;
            boolean installed = false;
            running = false;
            try {
                hw.set(cpuSlot(), cpu.copy());
                hw.set(ramSlot1(), ram.copy());
                hw.set(mainRomSlot(), rom.copy());
                var setup = staged == null ? settings() : staged;
                installed = flash(pendingProgram, setup.labels(), setup.parameters());
                return installed;
            } finally {
                if (!installed) {
                    hw.set(mainRomSlot(), ItemStack.EMPTY);
                    hw.set(ramSlot1(), ItemStack.EMPTY);
                    hw.set(cpuSlot(), ItemStack.EMPTY);
                }
                running = false;
                setChanged();
            }
        }

        private void tryFlushPendingProgram() {
            if (pendingTried || pendingProgram.isEmpty() || !hasMainHardware() || isPowerStarvedNow()) return;
            if (PlcRomItem.hasProgram(hw.get(mainRomSlot()))) return;
            pendingTried = true;
            var config = staged == null ? settings() : staged;
            if (flash(pendingProgram, config.labels(), config.parameters())) {
                // Copied settings never confer permission to start the destination line.
                running = false;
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
            if (n > 0) markRuntimeChanged();
            return n;
        }

        // Charge and CPU state must be saved, but neither drives a comparator.
        // Signal and SPI pin transitions notify neighbours at the actual edge.
        private void markRuntimeChanged() {
            if (level != null) level.blockEntityChanged(worldPosition);
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        private boolean isPowerStarvedNow() {
            if (!MiServerConfig.plcRequirePower || cpuSpec() == null) return false;
            return powerFault || (!poweredLastTick && electric.stored() <= 0 && backupJoules() <= 0);
        }

        @Override
        public @Nullable Container guiContainer() {
            return this;
        }

        @Override
        public List<SlotSpec> guiSlots() { return PlcSocket.positions(central()); }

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
            var next = new java.util.LinkedHashMap<String, String>();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && !v.isBlank()) next.put(k.trim(), v.trim());
            });
            if (bindings.equals(next)) return;
            epoch++;
            if (runtime != null && runtime.machine().bios().cpu().scan() > 0) {
                safeStop();
                running = false;
                if (requests.hasTransactions()) reviewRequired = true;
                else if (requests.hasTickets()) reloadRom();
            }
            bindings.clear();
            bindings.putAll(next);
            validateBindings();
            setChanged();
        }

        @Override
        public Map<String, Double> paramOverrides() {
            return java.util.Collections.unmodifiableMap(paramOverrides);
        }

        @Override
        public void setParamOverrides(Map<String, Double> map) {
            var next = new java.util.LinkedHashMap<String, Double>();
            if (map != null) map.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null && Double.isFinite(v)) next.put(k.trim(), v);
            });
            if (PlcRomItem.hasProgram(hw.get(mainRomSlot()))) {
                if (runtime != null && !source.isEmpty()) flash(source, bindings, next);
                return;
            }
            paramOverrides.clear();
            paramOverrides.putAll(next);
            setChanged();
        }

        public ProgramPackage packageMeta() {
            return pkg;
        }

        public String bindFault() {
            return bindFault;
        }

        private Map<String, String> bindingTypes() {
            if (runtime != null) {
                var contract = runtime.machine().layout().contract();
                if (!contract.equals(io.github.muxue1230.mi.plc.runtime.ProgramLayout.Contract.EMPTY))
                    return contract.bindings();
            }
            // MIAB v1 predates embedded device declarations.
            if (pkg.binds().isEmpty()) return Map.of();
            var types = new java.util.LinkedHashMap<String, String>();
            for (var spec : pkg.binds()) types.put(spec.alias(), spec.type());
            return types;
        }

        private void validateBindings() {
            bindFault = "";
            bindingMissing = false;
            if (cachedVersion < 0) return;
            for (var binding : bindingTypes().entrySet()) {
                var dev = find(binding.getKey());
                if (dev == null || !ProgramPackage.matchesType(ProgramPackage.deviceType(dev), binding.getValue())) {
                    bindFault = binding.getKey();
                    bindingMissing = dev == null;
                    if (runtime != null && runtime.machine().bios().cpu().scan() > 0 && running) {
                        running = false;
                        safeStop();
                        setChanged();
                    }
                    return;
                }
            }
        }

        @Override
        public void setProgram(String text) {
            writeProgramToRom(text);
        }

        public boolean writeProgramToRom(String text) {
            return flash(text, bindings, paramOverrides);
        }

        @Override
        public String install(String text, Map<String, String> requested, Map<String, Double> parameters) {
            if (text != null && text.isBlank() && source.isEmpty() && imageBytes > 0) {
                if (runtime == null || !parameters.isEmpty() || !bindingTypes().keySet().containsAll(requested.keySet())) {
                    return "INVALID_BINDINGS";
                }
                if (!requested.isEmpty() && level instanceof ServerLevel server) cacheDevices(server, server.getGameTime());
                for (var entry : requested.entrySet()) {
                    var dev = findDirect(entry.getValue());
                    if (dev != null && !ProgramPackage.matchesType(ProgramPackage.deviceType(dev),
                            bindingTypes().get(entry.getKey()))) return "BINDING_MISMATCH " + entry.getKey();
                }
                setBindings(requested);
                return "";
            }
            return flash(text, requested, parameters) ? "" : buildError;
        }

        private boolean flash(String text, Map<String, String> requested, Map<String, Double> parameters) {
            buildSite = null;
            romOverflowCost = 0;
            if (quarantined()) return reject("FAULT_WORKER_TIMEOUT");
            var cpu = model();
            if (text == null || text.length() > ProgramCardItem.MAX_LENGTH) return reject("SOURCE_LENGTH");
            if (romSpec() == null) return reject("POST_03_NO_ROM");
            if (!text.isEmpty() && cpu == null) return reject("POST_01_NO_CPU");
            if (!text.isEmpty() && ramCapacity() == 0) return reject("POST_02_NO_RAM");
            try {
                var next = ProgramPackage.parse(text);
                var language = next.sourceLanguage();
                if (language == SourceLanguage.BASIC || (!next.target().isEmpty()
                        && !next.target().equalsIgnoreCase(programTarget()))) return reject("TARGET_MISMATCH");
                var map = Map.copyOf(requested);
                var params = Map.copyOf(parameters);
                if (!next.binds().isEmpty() && level instanceof ServerLevel server) cacheDevices(server, server.getGameTime());
                for (var binding : next.binds()) {
                    String label = map.getOrDefault(binding.alias(), binding.alias());
                    var dev = findDirect(label);
                    if (dev != null && !ProgramPackage.matchesType(ProgramPackage.deviceType(dev), binding.type())) {
                        return reject("BINDING_MISMATCH " + binding.alias());
                    }
                }
                var program = text.isEmpty() ? null : PlcToolchain.compile(cpu.hardware, language, text,
                        IoCatalog.offline(), params, this::resolveLibrary, PlcHeaders.INSTANCE.files());
                byte[] image = program == null ? new byte[0] : program.image();
                if (image.length > romCapacity()) {
                    romOverflowCost = image.length;
                    return reject("ROM_INSUFFICIENT " + image.length + " / " + romCapacity() + " B");
                }
                // Stage all error-prone work first. A rejected build leaves the running CPU and chip intact.
                PlcRuntime prepared = image.length == 0 ? null : post(image);
                var boot = startBios(image);
                if (!PlcRomItem.writeProgram(hw.get(mainRomSlot()), program, image, text)) return reject("INVALID_FORMAT");
                if (prepared != null) prepared.machine().traceFaults();
                invalidateRuntime();
                if (handoff(boot)) activate(prepared);
                source = text;
                pkg = next;
                imageBytes = image.length;
                pendingProgram = buildError = "";
                staged = null;
                requiredRom = null;
                pendingTried = false;
                bindings.clear();
                bindings.putAll(map);
                paramOverrides.clear();
                paramOverrides.putAll(params);
                validateBindings();
                programRevision++;
                setChanged();
                return true;
            } catch (RuntimeException failure) {
                buildSite = compileSite(failure, text);
                return reject(diagnostic(failure));
            }
        }

        private static @Nullable ProgramSourceMap.Site compileSite(RuntimeException failure, String text) {
            var position = failure instanceof BuildException asm ? asm.diagnostic
                    : failure instanceof IrCompiler.Failure ir && !ir.diagnostics().isEmpty() ? ir.diagnostics().getFirst() : null;
            return position == null ? null : ProgramSourceMap.buildSite(position, text, PlcHeaders.INSTANCE.files());
        }

        private static String diagnostic(RuntimeException failure) {
            String detail = failure.getMessage();
            if (detail == null || detail.isBlank()) return failure.getClass().getSimpleName();
            return detail.substring(0, Math.min(384, detail.length()));
        }

        private boolean reject(String reason) {
            buildError = reason;
            setChanged();
            return false;
        }

        @Override
        public byte[] installedImage() {
            if (imageBytes == 0) return new byte[0];
            try {
                var image = PlcRomItem.readImage(hw.get(mainRomSlot()));
                Mirm.read(image);
                return image;
            } catch (IllegalArgumentException corrupt) {
                return new byte[0];
            }
        }

        @Override
        public String installImage(byte[] image) {
            return installImage(image, false);
        }

        /** The service port only accepts a stopped, physically provisioned station. */
        String serviceFault() {
            if (reviewRequired || !central() && requests.hasTransactions()) return "review";
            if (quarantined() || temperature > PlcSupply.SHUTDOWN_C) return "fault";
            if (!hasMainHardware()) return "hardware";
            if (isPowerStarvedNow()) return "power";
            if (!pendingProgram.isEmpty() || staged != null || migrationStop) return "migration";
            if (central() && (booting() || !bootFault().isEmpty())) return "fault";
            return "";
        }

        private String stepIssue() {
            if (running) return "stop_first";
            String issue = serviceFault();
            if (!issue.isEmpty()) return issue;
            return runtime == null || !bootFault().isEmpty() || requiredRom != null ? "fault" : "";
        }

        String preflightStep(ServerLevel server) {
            String issue = stepIssue();
            if (!issue.isEmpty()) return issue;
            cachedVersion = -1;
            refreshDevices(server, server.getGameTime());
            return bindFault.isEmpty() ? "" : "binding";
        }

        String remoteStep(ServerLevel server) {
            String issue = preflightStep(server);
            if (!issue.isEmpty()) return issue;
            epoch++; // consume this exact menu reference, even when the scan faults
            return step(server) ? "stepped" : "fault";
        }

        CompoundTag probe(DebugProbe probe) {
            var data = new CompoundTag();
            data.putLong("scans", scans);
            data.putInt("cycles", lastUsed());
            data.putInt("budget", instructionLimit());
            data.putInt("period", scanTicks());
            data.putInt("missing", missing.size());
            if (programStop != null && programStop.reason().equals(bootFault)
                    && programStop.image().equals(programDigest())) {
                data.putInt("line", programStop.site().line());
                data.putInt("pc", programStop.pc());
            }
            if (runtime == null || !serviceFault().isEmpty()) return data;
            var machine = runtime.machine();
            data.putBoolean("ready", true);
            data.putInt("stack", machine.stackPeak());
            data.putInt("used", runtime.ramUsed());
            data.putInt("tasks", runtime.activeTaskCount());
            if (!data.contains("pc")) data.putInt("pc", machine.bios().cpu().pc());
            for (int i = 0; i < probe.names().size(); i++) {
                String name = probe.names().get(i);
                var sample = DebugProbe.read(machine, name);
                data.putString("v" + i, sample.preview());
                if (sample.kind() == DebugProbe.Kind.TEXT) {
                    // A change after the clipped part of a string must still be visible.
                    data.putUUID("text" + i, java.util.UUID.nameUUIDFromBytes(
                            sample.value().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                }
                if (!sample.present()) data.putBoolean("bad", true);
            }
            return data;
        }

        String remoteRun(ServerLevel server, boolean on) {
            if (!on) {
                if (!hasMainHardware()) return "hardware";
                if (isPowerStarvedNow()) return "power";
                if (running) {
                    cachedVersion = -1;
                    refreshDevices(server, server.getGameTime());
                    if (running) safeStop();
                    setRunning(false);
                }
                return "stopped";
            }
            String error = serviceFault();
            if (!error.isEmpty()) return error;
            if (runtime == null || !bootFault().isEmpty() || requiredRom != null) return "fault";
            cachedVersion = -1;
            refreshDevices(server, server.getGameTime());
            if (!bindFault.isEmpty()) return "binding";
            setRunning(true);
            return running ? "started" : "fault";
        }

        String installRemote(byte[] image) {
            if (central() || running) return "stop_first";
            String error = serviceFault();
            if (!error.isEmpty()) return error;
            if (PlcRomItem.rescue(hw.get(mainRomSlot())) || PlcRomItem.legacy(hw.get(mainRomSlot()))) return "protected";
            if (requiredRom != null && !requiredRom.equals(PlcRequirements.describe(false, image))) return "required";
            if (java.util.Arrays.equals(installedImage(), image)) return "same";
            return installImage(image, true);
        }

        private String installImage(byte[] image, boolean remote) {
            if (quarantined()) return "FAULT_WORKER_TIMEOUT";
            if (image.length == 0) return "INVALID_FORMAT";
            if (image.length > romCapacity()) return "ROM_INSUFFICIENT";
            try {
                PlcRuntime prepared = post(image);
                var boot = startBios(image);
                if (remote && level instanceof ServerLevel server) {
                    cachedVersion = -1;
                    refreshDevices(server, server.getGameTime());
                    for (var entry : prepared.machine().layout().contract().bindings().entrySet()) {
                        var dev = find(entry.getKey());
                        if (dev != null && !ProgramPackage.matchesType(ProgramPackage.deviceType(dev), entry.getValue()))
                            return "binding";
                    }
                }
                // writeImage validates into a detached component, then updates the physical stack in place.
                if (!PlcRomItem.writeImage(hw.get(mainRomSlot()), image, "")) return "INVALID_FORMAT";
                invalidateRuntime();
                if (handoff(boot)) activate(prepared);
                imageBytes = image.length;
                source = pendingProgram = buildError = bindFault = "";
                staged = null;
                requiredRom = null;
                pkg = ProgramPackage.EMPTY;
                if (!remote) bindings.clear();
                paramOverrides.clear();
                validateBindings();
                running = false;
                buildSite = null;
                romOverflowCost = 0;
                programRevision++;
                setChanged();
                return "";
            } catch (RuntimeException failure) {
                return diagnostic(failure);
            }
        }

        private Component buildFailure() {
            if (romSpec() == null) return Component.translatable("mi.plc.rom.missing");
            if (romOverflowCost > 0) return Component.translatable("mi.plc.rom.too_big", romOverflowCost, romCapacity());
            return Component.translatable("mi.plc.editor.failed", buildError);
        }

        public String buildError() { return buildError; }
        public String bootFault() { return reviewRequired ? PlcRequests.UNCONFIRMED : bootFault; }

        /** Lazy, read-only source view for the circuit diagram. Never consulted by POST or scan. */
        public PlcProgram program() {
            if (diagramProgram == null) {
                diagramProgram = pkg.language().equals("c") || pkg.language().endsWith("asm")
                        ? PlcProgram.EMPTY : PlcProgram.parse(source, this::resolveLibrary);
            }
            return diagramProgram;
        }

        public @Nullable PlcRuntime runtime() { return runtime; }
        public int scanTicks() { return booting() ? 1 : runtime == null ? 4 : runtime.scanTicks(); }
        public int lastUsed() { return booting() ? startup.busyCycles() : runtime == null ? 0 : runtime.lastUsed(); }
        public long compiledInstructions() {
            if (booting()) return startup.machine().cpu().compiledInstructions();
            return runtime == null ? 0 : runtime.machine().bios().cpu().compiledInstructions();
        }
        public int activeTaskCount() { return runtime == null ? 0 : runtime.activeTaskCount(); }
        public Map<String, Double> variables() { return runtime == null ? Map.of() : runtime.memory(); }
        public Map<String, String> textVariables(int limit) {
            return runtime == null ? Map.of() : runtime.machine().textPreview(limit);
        }
        private Map<String, Double> forced() { return runtime == null ? Map.of() : runtime.forced(); }
        public List<String> missing() { return missing; }
        public boolean running() { return running; }

        private void invalidateForecast() {
            if (level instanceof ServerLevel server) PlcScans.invalidate(server, this);
        }

        public void setRunning(boolean on) {
            if (on && (reviewRequired || quarantined() || temperature > PlcSupply.SHUTDOWN_C)) return;
            if (running != on) {
                invalidateForecast();
                epoch++;
            }
            if (!on && spi != null && !booting()) spi.reset();
            if (on && !bootFault.isEmpty()) reloadRom();
            running = on && bootFault().isEmpty();
            if (running && runtime != null) migrationStop = false;
            setChanged();
        }

        public int signal() { return signal; }

        public @Nullable String fault() {
            if (reviewRequired) return "mi.plc.fault.receipt";
            if (!hasAllHardware()) return "mi.plc.fault.hardware";
            if (isPowerStarvedNow()) return "mi.plc.fault.power";
            if (!bindFault.isEmpty()) return bindingMissing ? "mi.plc.fault.bind_missing" : "mi.plc.fault.bind_type";
            if (temperature > PlcSupply.SHUTDOWN_C || bootFault.startsWith("FAULT_OVERHEAT")) return "mi.plc.fault.heat";
            if (bootFault.startsWith("BIOS_HOLD ")) return "mi.plc.fault.bios_hold";
            if (bootFault.startsWith("BIOS_")) return "mi.plc.fault.bios";
            if (bootFault.startsWith("FAULT_NVRAM_WORN")) return "mi.plc.fault.worn";
            if (bootFault.startsWith("POST_08_")) return "mi.plc.fault.nvram";
            if (bootFault.startsWith("POST_06_")) return "mi.plc.fault.ram";
            if (bootFault.startsWith("FAULT_CALL_DEPTH") || bootFault.startsWith("FAULT_STACK")) return "mi.plc.fault.stack";
            if (bootFault.startsWith("FAULT_WORKER_TIMEOUT")) return "mi.plc.fault.timeout";
            if (bootFault.startsWith("FAULT_WORKER_OVERLOAD")) return "mi.plc.fault.overload";
            if (bootFault.startsWith("FAULT_WATCHDOG")) return "mi.plc.fault.watchdog";
            if (bootFault.startsWith("FAULT_INDEX")) return "mi.plc.fault.index";
            if (bootFault.startsWith("FAULT_DIVIDE_BY_ZERO")) return "mi.plc.fault.divide";
            if (bootFault.startsWith("FAULT_NON_FINITE") || bootFault.startsWith("FAULT_CONVERSION"))
                return "mi.plc.fault.number";
            if (!bootFault.isEmpty()) return "mi.plc.fault.hardware";
            return null;
        }

        public @Nullable ReasonCode reasonCode() {
            if (!hasAllHardware() || !bootFault().isEmpty()) return ReasonCode.HARDWARE;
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

        public UUID chassisId() { return chassisId; }
        public long epoch() { return epoch; }
        public long profileVersion() { return profileVersion; }
        public @Nullable ScanBatch.Event schedulingFault() { return schedulingFault; }

        @Override
        public void clearRemoved() {
            super.clearRemoved();
            if (level instanceof ServerLevel server && server.getServer().isSameThread()) PlcScans.join(server, this);
        }

        @Override
        public void setRemoved() {
            epoch++;
            room.interrupt();
            if (level instanceof ServerLevel server) PlcScans.leave(server, this);
            super.setRemoved();
        }

        private boolean quarantined() {
            return level instanceof ServerLevel sl && PlcScans.quarantined(sl, chassisId);
        }

        void powerTick(ServerLevel level, long now) {
            if (pendingDropFastCpu) {
                pendingDropFastCpu = false;
                Block.popResource(level, worldPosition, new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get()));
                setChanged();
            }
            checkpointDue = false;
            if (!supply(level, now)) return;
            if (spi != null && !booting()) spi.tick(level, now, running && runtime != null && bootFault.isEmpty());
            tryFlushPendingProgram();
            if (panelSeen != Long.MIN_VALUE) {
                if (now - panelSeen > DotMatrixBlock.PERIOD) {
                    panelSeen = Long.MIN_VALUE;
                    clockDisplay(false, List.of());
                } else if (display == null || panelSample == Long.MIN_VALUE || now - panelSample >= DotMatrixBlock.PERIOD) {
                    clockDisplay(true, List.of());
                    panelSample = now;
                }
            }
            checkpointDue = ++poweredTicks >= RetainedMemory.CHECK_TICKS;
            if (checkpointDue) poweredTicks = 0;
        }

        boolean due(long now) {
            if (!running || runtime == null || !poweredLastTick || now - lastScan < scanTicks() || quarantined()) return false;
            lastScan = now;
            return true;
        }

        void checkpoint() {
            if (!checkpointDue || runtime == null || !bootFault.isEmpty()) return;
            checkpointDue = false;
            try {
                commitChips(false, true);
            } catch (RuntimeException fault) {
                trip(diagnostic(fault));
            }
        }

        public double temperatureC() { return temperature; }
        public int backupJoules() { return PlcUpsItem.stored(hw.get(upsSlot())); }

        private double ambient(ServerLevel level) {
            double ambient = level.dimensionType().ultraWarm() ? 50 : 20;
            int heat = 0;
            for (var direction : Direction.values()) {
                var pos = worldPosition.relative(direction);
                if (!level.isLoaded(pos)) continue;
                var state = level.getBlockState(pos);
                if (state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) heat += 115;
                else if (state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK) || state.is(net.minecraft.tags.BlockTags.FIRE)) heat += 70;
                else if (state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) heat -= 7;
                else if (state.is(net.minecraft.tags.BlockTags.ICE)) heat -= 12;
            }
            return Math.clamp(ambient + heat, -20, 250);
        }

        private boolean supply(ServerLevel level, long now) {
            electric.resetTick();
            if (nextAmbientSample <= now) {
                ambientC = ambient(level);
                nextAmbientSample = now + 20;
            }
            var cpu = cpuSpec();
            boolean powered = true;
            currentWatts = 0;
            if (cpu != null && MiServerConfig.plcRequirePower) {
                // A scan can reprogram the next oscillator. Charge the sample taken at its own
                // entry, not the new clock or a newly throttled instruction limit.
                double requested = booting() ? startup.busyWatts()
                        : running && runtime != null ? runtime.lastWatts(cpu.idleWatts()) : cpu.idleWatts();
                var ups = hw.get(upsSlot());
                int stored = backupJoules();
                var draw = PlcSupply.draw(Math.max(1, (int) Math.round(requested / 20)), electric.stored(), stored,
                        ups.getItem() instanceof PlcUpsItem);
                powered = draw.powered();
                if (powered) {
                    electric.extract(draw.mainDraw(), false);
                    if (draw.backupAfter() != stored) PlcUpsItem.set(ups, draw.backupAfter());
                    currentWatts = requested;
                    if (draw.backupAfter() != stored) setChanged();
                    else if (now % 20 == 0) markRuntimeChanged();
                }
            }
            temperature = PlcSupply.nextTemperature(temperature, ambientC, currentWatts);
            poweredLastTick = powered && cpu != null;
            if (!powered) {
                if (!powerFault || runtime != null) {
                    String stopped = bootFault;
                    var position = programStop;
                    boolean hasCpu = runtime != null;
                    invalidateRuntime();
                    if (!hasCpu) setSignal(level, 0);
                    poweredTicks = 0;
                    powerFault = true;
                    bootFault = stopped;
                    if (position != null && position.reason().equals(stopped)) programStop = position;
                    if (!stopped.isEmpty()) running = false;
                    setChanged();
                }
                return false;
            }
            if (powerFault) {
                powerFault = false;
                if (bootFault.isEmpty()) reloadRom();
            }
            if (temperature > PlcSupply.SHUTDOWN_C) {
                if (bootFault.isEmpty()) trip("FAULT_OVERHEAT");
                return false;
            }
            return cpu != null;
        }

        private void locateStop(String image, int pc) {
            if (source.isEmpty() || !bootFault.contains(" PC=0x") || image.isEmpty()) return;
            if (runtime != null && !image.equals(runtime.identity())) return;
            var site = PlcRomItem.locate(hw.get(mainRomSlot()), image, source, pc);
            if (site != null) programStop = new ProgramStop(bootFault, image, pc, site);
        }

        void trip(String reason) {
            invalidateForecast();
            programStop = null;
            if (PlcRequests.UNCONFIRMED.equals(reason) || requests.hasTransactions()) reviewRequired = true;
            bootFault = reason;
            running = false;
            safeStop();
            setChanged();
        }

        public boolean step(ServerLevel level) {
            if (running || runtime == null) return false;
            return scanOnce(level, level.getGameTime());
        }

        public long scans() { return scans; }

        public boolean force(String name, double value) {
            if (runtime == null) return false;
            try {
                if (!runtime.force(name, value)) return false;
                invalidateForecast();
                epoch++;
            } catch (IllegalArgumentException invalid) {
                return false;
            }
            setChanged();
            return true;
        }

        public boolean release(String name) {
            if (runtime == null || !runtime.release(name)) return false;
            invalidateForecast();
            epoch++;
            setChanged();
            return true;
        }

        private void cacheDevices(ServerLevel level, long now) {
            if (cachedVersion != DataNetwork.version() || now - cachedAt > 100) {
                devices = DataNetwork.collect(level, worldPosition);
                cachedVersion = DataNetwork.version();
                cachedAt = now;
            }
        }

        private void refreshDevices(ServerLevel level, long now) {
            cacheDevices(level, now);
            // Renaming a device need not change the cable graph.
            validateBindings();
        }

        private void safeStop() { safeStop(null); }

        private void safeStop(@Nullable Map<String, DataLabeled> targets) {
            if (spi != null) spi.reset();
            if (runtime == null || !(level instanceof ServerLevel server)) return;
            var io = new WorldIo(server, server.getGameTime());
            var required = bindingTypes();
            runtime.machine().safeOutputs().forEach((key, value) -> {
                int dot = key.indexOf('.');
                if (dot > 0) {
                    String alias = key.substring(0, dot);
                    var dev = find(alias);
                    if (targets != null && dev != targets.get(alias)) return;
                    if (dev == null || required.containsKey(alias)
                            && !ProgramPackage.matchesType(ProgramPackage.deviceType(dev), required.get(alias))) return;
                }
                io.publish(key, value);
            });
        }

        /** Main-thread envelope. Only job.work() crosses to a worker. */
        record Prepared(PlcBlockEntity plc, PlcRuntime runtime, WorldIo io,
                        ScanBatch.Job<PlcMachine.Scan> job, Map<String, DataLabeled> targets) {}

        private boolean usesDevices(PlcRuntime active) {
            return !active.points().isEmpty() || !active.machine().layout().commands().isEmpty()
                    || !bindFault.isEmpty() || !bindingTypes().isEmpty() || requests.hasTickets();
        }

        // The only input to a local scan between boundaries is the next tick
        // number. No devices, external commands, panel DMA, SPI or pending
        // replies. Conditions are checked again after the actual power tick.
        private boolean local(long now) {
            return runtime != null && running && poweredLastTick && !booting() && scanTicks() == 1
                    && now == lastScan + 1 && spi == null && panelSeen == Long.MIN_VALUE && display == null
                    && pendingProgram.isEmpty() && !room().busy() && runtime.measured()
                    && !usesDevices(runtime) && fault() == null && !quarantined();
        }

        record Forecast(PlcRuntime runtime, long scans, ScanBatch.Job<PlcMachine.Scan> job) {}

        @Nullable Forecast forecast(long next) {
            if (!local(next)) return null;
            int limit = instructionLimit();
            int estimate = runtime.estimate(limit);
            if (estimate < ScanBatch.DIRECT_LIMIT) return null;
            var work = runtime.prepare(next, Map.of(), PlcCpuProfiles.INSTANCE.machine(), limit, List.of());
            return new Forecast(runtime, scans, new ScanBatch.Job<>(chassisId, epoch, estimate, work));
        }

        boolean matches(Forecast forecast, long now) {
            var job = forecast.job;
            var work = (PlcRuntime.Work) job.work();
            return runtime == forecast.runtime && scans == forecast.scans && epoch == job.epoch()
                    && chassisId.equals(job.id()) && work.tick() == now && local(now)
                    && work.budget() == instructionLimit() && work.profiles() == PlcCpuProfiles.INSTANCE.machine()
                    && work.forces().equals(runtime.forced());
        }

        Prepared adopt(ServerLevel level, long now, Forecast forecast) {
            expireDevices(now);
            return new Prepared(this, forecast.runtime, new WorldIo(level, now), forecast.job, Map.of());
        }

        private void expireDevices(long now) {
            if (cachedVersion >= 0 && (cachedVersion != DataNetwork.version() || now - cachedAt > 100)) {
                devices = List.of();
                cachedVersion = -1;
            }
        }

        @Nullable Prepared prepare(ServerLevel level, long now) {
            if (runtime == null) return null;
            // A purely local scan does not sample the cable graph. Menus, remote control
            // and the physical NIC still discover their own live endpoints independently.
            boolean devicesNeeded = usesDevices(runtime);
            if (devicesNeeded) refreshDevices(level, now);
            else expireDevices(now);
            if (fault() != null || quarantined()) return null;
            var io = new WorldIo(level, now);
            Map<String, Double> inputs = devicesNeeded ? new java.util.LinkedHashMap<>() : Map.of();
            Map<String, DataLabeled> targets = devicesNeeded ? new java.util.LinkedHashMap<>() : Map.of();
            var active = runtime;
            try {
                for (var point : active.points()) {
                    String key = point.name();
                    if (point.output()) {
                        int dot = key.indexOf('.');
                        if (dot > 0) targets.put(key.substring(0, dot), find(key.substring(0, dot)));
                        continue;
                    }
                    if (point.validity()) continue;
                    double value = active.forced().containsKey(key) ? active.forced().get(key) : io.sample(key);
                    if (Double.isFinite(value)) inputs.put(key, value);
                }
                for (var command : active.machine().layout().commands()) {
                    String device = command.strings().get("DEVICE");
                    if (device != null) targets.put(device, find(device));
                }
                for (String alias : bindingTypes().keySet()) targets.putIfAbsent(alias, find(alias));
                int limit = instructionLimit();
                if (spi != null) spi.capture(level);
                var work = active.prepare(now, inputs, PlcCpuProfiles.INSTANCE.machine(), limit, requests.replies());
                return new Prepared(this, active, io, new ScanBatch.Job<>(chassisId, epoch, active.estimate(limit), work), targets);
            } catch (RuntimeException ex) {
                trip(diagnostic(ex));
                return null;
            }
        }

        void complete(Prepared scan, ScanBatch.Result<PlcMachine.Scan> result) {
            var event = result.event();
            if (event.epoch() != epoch || runtime != scan.runtime || !chassisId.equals(event.id())) return;
            if (!result.success()) {
                if (event.status() == ScanBatch.Status.FAILED) {
                    trip(result.error() == null ? "FAULT_WORKER" : diagnostic(result.error()));
                } else {
                    schedulingFault = event;
                    schedulingTick = scan.io.now;
                    epoch++;
                    trip("FAULT_WORKER_" + event.status());
                }
                return;
            }
            if (running) publish(scan, result.value());
        }

        private boolean scanOnce(ServerLevel level, long now) {
            var scan = prepare(level, now);
            if (scan == null) return false;
            try {
                return publish(scan, scan.job.work().run(() -> false));
            } catch (RuntimeException failure) {
                trip(diagnostic(failure));
                return false;
            }
        }

        private boolean publish(Prepared scan, PlcMachine.Scan frame) {
            if (scan.job.epoch() != epoch || runtime != scan.runtime) return false;
            var io = scan.io;
            var active = runtime;
            try {
                if (usesDevices(active) || !frame.requests().isEmpty()) refreshDevices(io.level, io.now);
                for (var target : scan.targets.entrySet()) {
                    if (find(target.getKey()) != target.getValue()) {
                        // Do not apply the previous program's safe output to a newly connected machine.
                        running = false;
                        bootFault = "BINDING_CHANGED " + target.getKey();
                        safeStop(scan.targets);
                        setChanged();
                        return false;
                    }
                }
                if (fault() != null) return false;
                active.accept((PlcRuntime.Work) scan.job.work(), frame);
                scans++;
                profileVersion = frame.profileVersion();
                missing = List.copyOf(frame.missing());
                if (!frame.success()) {
                    trip(frame.fault().code().name() + " PC=0x" + Integer.toHexString(frame.fault().pc()));
                    locateStop(active.identity(), active.machine().faultSourcePc());
                } else {
                    if (!frame.outputs().isEmpty()) {
                        var unavailable = new java.util.LinkedHashSet<>(frame.missing());
                        frame.outputs().forEach((key, value) -> {
                            if (!io.publish(key, active.forced().getOrDefault(key, value))) unavailable.add(key);
                        });
                        missing = List.copyOf(unavailable);
                    }
                    commitChips(true, false);
                    if (spi != null) spi.commit(active, io.now);
                    if (requests.hasTickets() || !frame.requests().isEmpty())
                        requests.commit(active.machine(), frame.requests(), io::execute);
                }
                var events = active.takeEvents();
                if (panelSeen != Long.MIN_VALUE) {
                    clockDisplay(true, events);
                    panelSample = io.now;
                }
                markRuntimeChanged();
                return true;
            } catch (RuntimeException ex) {
                trip(diagnostic(ex));
                return false;
            }
        }

        private @Nullable DataLabeled findDirect(String label) {
            DataLabeled found = null;
            for (DataLabeled d : devices) {
                if (!d.label().equals(label)) continue;
                if (found != null) return null;
                found = d;
            }
            return found;
        }

        private @Nullable DataLabeled find(String name) {
            return findDirect(resolveAlias(name));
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
                    case "SCAN_USED" -> { return other.lastUsed(); }
                    case "SCAN_CAP" -> { return other.instructionLimit(); }
                    case "TASKS_USED" -> { return other.activeTaskCount(); }
                    case "TASKS_CAP" -> { return other.maxTasks(); }
                    case "POWER" -> { return other.currentWatts(); }
                    case "TEMP", "TEMPERATURE" -> { return other.temperatureC(); }
                    case "UPS" -> { return other.backupJoules(); }
                    case "NVRAM_CAP" -> { return other.nvramCapacity(); }
                    case "NVRAM_WARN" -> { return other.runtime != null && other.runtime.lowEndurance() ? 1 : 0; }
                    case "ISA" -> {
                        PlcHardware.CpuSpec c = other.cpuSpec();
                        return c == null ? -1 : c.isa().code;
                    }
                    default -> {}
                }
                for (Map.Entry<String, Double> e : other.variables().entrySet()) {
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

        private final class WorldIo {
            final ServerLevel level;
            final long now;
            int budget;

            WorldIo(ServerLevel level, long now) {
                this.level = level;
                this.now = now;
                var model = model();
                budget = model == null ? 0 : model.worldCalls(MiServerConfig.plcBudgetPerScan, central());
            }

            double sample(String key) {
                int dot = key.indexOf('.');
                return dot < 0 ? read(key, null) : read(key.substring(0, dot), key.substring(dot + 1));
            }

            boolean publish(String key, double value) {
                int dot = key.indexOf('.');
                return dot >= 0 && write(key.substring(0, dot), key.substring(dot + 1), value);
            }
            public double read(String device, @Nullable String field) {
                if (device.equalsIgnoreCase("redstone") && field == null) return level.getBestNeighborSignal(worldPosition);
                DataLabeled d = find(device);
                return d == null ? Double.NaN : readDevice(d, field);
            }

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
                    if (value != 0) {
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
                        if (value != 0) {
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

            PlcCommand.Status execute(PlcMachine.Call call, CompoundTag st, CompoundTag result) {
                ResourceLocation id = ResourceLocation.tryParse(call.command());
                PlcCommand cmd = id == null ? null : MiApi.plc().command(id).orElse(null);
                if (cmd == null || !cmd.schema().accepts(call.strings().keySet(), call.numbers().keySet())
                        || call.numbers().values().stream().anyMatch(v -> !Double.isFinite(v))) return PlcCommand.Status.FAILED;
                CompoundTag a = new CompoundTag();
                call.strings().forEach((key, value) -> a.putString(key,
                        key.equalsIgnoreCase("DEVICE") ? resolveAlias(value) : value));
                call.numbers().forEach(a::putDouble);
                PlcContext ctx = new PlcContext() {
                    @Override public java.util.Optional<RequestId> requestId() {
                        return java.util.Optional.of(new RequestId(chassisId, bootGeneration, call.request().sequence()));
                    }
                    @Override public ServerLevel level() { return level; }
                    @Override public BlockPos plcPos() { return worldPosition; }
                    @Override public long gameTime() { return now; }
                    @Override public int budget() { return budget; }
                    @Override public boolean spend(int units) {
                        if (units < 0 || units > budget) return false;
                        budget -= units;
                        return true;
                    }
                    @Override public CompoundTag state() { return st; }
                };
                return cmd.execute(ctx, a, result);
            }
        }

        private void setSignal(ServerLevel level, int value) {
            if (signal == value) return;
            signal = value;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }

        // ---------------- 界面 ----------------

        private static void addPosition(net.minecraft.nbt.ListTag diagnostics, ProgramSourceMap.Site site,
                                        String message, boolean runtime) {
            var entry = new CompoundTag();
            entry.putString("project", site.project());
            entry.putString("source", site.source());
            entry.putString("digest", site.fileDigest());
            entry.putInt("line", site.line());
            entry.putInt("column", site.column());
            entry.putInt("end_column", site.endColumn());
            entry.putString("msg", message);
            entry.putBoolean("runtime", runtime);
            diagnostics.add(entry);
        }

        @Override
        public void writeGui(GuiWriter out) {
            writeGui(out, 0);
        }

        private void describeBios(CompoundTag meta) {
            var chip = hw.get(biosSlot());
            var spec = PlcHardware.romOf(chip);
            meta.putInt("bios_cap", spec == null ? 0 : spec.capacity());
            meta.putInt("bios_used", PlcRomItem.storedCost(chip));
            if (startup != null) {
                meta.putBoolean("bios_waiting", startup.waiting());
                meta.putInt("bios_frames", startup.frames());
                meta.putLong("bios_cycles", startup.cycles());
                meta.putInt("bios_text", startup.programBytes());
                meta.putInt("bios_stack_peak", startup.stackPeak());
            }
            var biosErrors = new net.minecraft.nbt.ListTag();
            if (biosDraftIssue != null)
                addPosition(biosErrors, biosDraftIssue.site(), biosDraftIssue.reason(), biosDraftIssue.runtime());
            if (biosBootIssue != null && biosBootIssue.reason().equals(bootFault))
                addPosition(biosErrors, biosBootIssue.site(), bootFault, true);
            if (!biosErrors.isEmpty()) meta.put("bios_errors", biosErrors);
        }

        public void writeGui(GuiWriter out, int orderLookup) {
            String preview = source.length() > INLINE_PREVIEW_MAX ? source.substring(0, INLINE_PREVIEW_MAX) : source;
            out.editor(0, preview, true, Component.translatable("mi.plc.hint"));
            if (level instanceof ServerLevel sl) refreshDevices(sl, sl.getGameTime());
            CompoundTag meta = new CompoundTag();
            meta.putInt("rev", programRevision);
            meta.putInt("len", source.length());
            meta.putString("target", programTarget());
            meta.putString("bind_fault", bindFault);
            meta.putInt("cost", romUsed());
            meta.putInt("limit", instructionLimit());
            meta.putInt("rom_used", romUsed());
            meta.putBoolean("binary_only", imageBytes > 0 && source.isEmpty());
            meta.putInt("rom_cap", romCapacity());
            meta.putString("cpu", model() == null ? "" : model().id);
            meta.putString("fault", bootFault());
            meta.putString("build_error", buildError);
            if (runtime != null) meta.putInt("program_text", runtime.machine().layout().programBytes());
            meta.putInt("stack_peak", runtime == null ? 0 : runtime.machine().stackPeak());
            meta.putInt("ram_used", ramUsed());
            meta.putInt("ram_cap", ramCapacity());
            meta.putBoolean("backplane", hasBackplane());
            meta.putBoolean("central", central());
            describeBios(meta);
            meta.putBoolean("rescue", recoveryRom);
            meta.putInt("nvram_cap", nvramCapacity());
            meta.putInt("scan_used", lastUsed());
            meta.putInt("scan_cap", instructionLimit());
            meta.putDouble("power", currentWatts);
            meta.putDouble("temperature", temperatureC());
            meta.putInt("ups", backupJoules());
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
            if (source.isEmpty() && runtime != null) {
                var types = new CompoundTag();
                bindingTypes().forEach(types::putString);
                meta.put("required_devices", types);
            }
            CompoundTag pTag = new CompoundTag();
            paramOverrides.forEach(pTag::putDouble);
            meta.put("params", pTag);
            net.minecraft.nbt.ListTag errList = new net.minecraft.nbt.ListTag();
            if (buildSite != null) addPosition(errList, buildSite, buildError, false);
            if (programStop != null && programStop.reason().equals(bootFault))
                addPosition(errList, programStop.site(), bootFault, true);
            meta.put("errors", errList);
            out.meta("plc_meta", meta);
            String fault = fault();
            Component state = fault != null ? Component.translatable("mi.plc.state.fault").withStyle(ChatFormatting.RED)
                    : running ? Component.translatable("mi.plc.state.run").withStyle(ChatFormatting.DARK_GREEN)
                    : Component.translatable("mi.plc.state.stop").withStyle(ChatFormatting.GOLD);
            out.value(Component.translatable("mi.gui.state"), state);
            out.value(Component.literal("ROM"), romUsed() + " / " + romCapacity() + " B");
            out.value(Component.literal("RAM"), ramUsed() + " / " + ramCapacity() + " B");
            out.value(Component.literal("CPU"), lastUsed() + " / " + instructionLimit() + " cyc");
            if (nvramCapacity() > 0) out.value(Component.literal("NVRAM"), nvramCapacity() + " B");
            out.value(Component.translatable("mi.plc.temperature"), String.format(Locale.ROOT, "%.1f °C", temperatureC()));
            if (temperature > PlcSupply.THROTTLE_C && temperature <= PlcSupply.SHUTDOWN_C)
                out.line(Component.translatable("mi.plc.derated").withStyle(ChatFormatting.GOLD));
            if (runtime != null && runtime.lowEndurance())
                out.line(Component.translatable("mi.plc.endurance").withStyle(ChatFormatting.GOLD));
            if (!hw.get(upsSlot()).isEmpty()) out.value(Component.literal("UPS"), backupJoules() + " J");
            if (MiServerConfig.plcRequirePower) {
                out.value(Component.translatable("mi.gui.power"), String.format(Locale.ROOT, "%.0f W", currentWatts));
            }
            out.value(Component.translatable("mi.plc.scan"), scanTicks() + " tick");
            out.value(Component.translatable("mi.gui.signal"), Integer.toString(signal));
            out.button(1, Component.translatable(running ? "mi.plc.stop" : "mi.plc.run"));
            out.button(PlcRoom.MENU, Component.translatable(central() ? "mi.plc.room.title" : "mi.plc.room.link"));
            if (reviewRequired) out.button(10, Component.translatable("mi.plc.review_reset"));
            else out.button(2, Component.translatable("mi.plc.reset"));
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
            if (requiredRom != null) {
                out.line(Component.translatable("mi.plc.rom.required").withStyle(ChatFormatting.GOLD));
                out.line(Component.literal(requiredRom.hint()));
            }
            if (romOverflowCost > 0) {
                out.line(Component.translatable("mi.plc.rom.too_big", romOverflowCost, romCapacity()).withStyle(ChatFormatting.RED));
            }
            if (!pendingProgram.isEmpty()) {
                out.line(Component.translatable("mi.plc.pending_migration").withStyle(ChatFormatting.GOLD));
            }
            if (!buildError.isEmpty()) out.line(Component.literal(buildError).withStyle(ChatFormatting.RED));
            if (!bootFault().isEmpty()) out.line(Component.literal(bootFault()).withStyle(ChatFormatting.RED));
            if (!missing.isEmpty()) out.line(Component.translatable("mi.basic_controller.missing", String.join(", ", missing)).withStyle(ChatFormatting.GOLD));
            for (Map.Entry<String, Double> e : forced().entrySet()) {
                out.value(Component.literal(e.getKey()), Component.translatable("mi.plc.forced_value", number(e.getValue()))
                        .withStyle(ChatFormatting.GOLD));
            }
            int shown = 0;
            int maxShown = central() ? 4 : 8;
            for (var e : textVariables(maxShown / 2).entrySet()) {
                String text = e.getValue().replaceAll("[\\p{Cc}§]", "�");
                if (text.codePointCount(0, text.length()) > 24) text = text.substring(0, text.offsetByCodePoints(0, 23)) + "…";
                out.value(Component.literal(e.getKey()), "“" + text + "”");
                shown++;
            }
            for (Map.Entry<String, Double> e : variables().entrySet()) {
                if (e.getKey().contains("$") || shown >= maxShown || isCallFlag(e.getKey()) || forced().containsKey(e.getKey())) continue;
                shown++;
                out.value(Component.literal(e.getKey()), number(e.getValue()));
            }
            out.editor(6, "", false, Component.translatable("mi.plc.force_hint"));
            if (!forced().isEmpty()) out.button(7, Component.translatable("mi.plc.release_all"));
            if (central()) writeOrders(out, orderLookup);
            out.diagram(PlcDiagram.build(program(), variables()));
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
            return force(t.substring(0, eq), value);
        }

        /** CALL 的 BUSY / OK / DONE / ERR 记账位不进界面变量表。 */
        private static boolean isCallFlag(String key) {
            int dot = key.lastIndexOf('.');
            if (dot < 0) return false;
            String f = key.substring(dot + 1);
            return f.equals("BUSY") || f.equals("OK") || f.equals("ERR") || f.equals("DONE") || f.equals("Q");
        }

        private void writeOrders(GuiWriter out, int lookup) {
            List<OrderBook.Order> open = orders.open();
            out.value(Component.translatable("mi.factory.orders"), Integer.toString(open.size()));
            long now = level == null ? 0 : level.getGameTime();
            if (lookup == 0) {
                int n = 0;
                for (OrderBook.Order o : open) {
                    if (n++ >= 6) break;
                    String due = o.deadline == 0 ? "" : " · " + Math.max(0, (o.deadline - now) / 1200) + " min";
                    out.line(Component.literal("#" + o.id + " ").append(OrderBook.item(o).getDescription())
                            .append(" " + o.delivered + "/" + o.quantity + " P" + o.priority + due));
                }
                if (!orderError.isEmpty()) out.line(io.github.muxue1230.mi.core.gui.MiText.of(orderError).withStyle(ChatFormatting.RED));
            } else {
                var order = orders.byId(lookup);
                if (order == null) {
                    out.line(Component.translatable(lookup < 0 ? "mi.factory.lookup_hint" : "mi.error.no_order")
                            .withStyle(ChatFormatting.RED));
                } else {
                    out.line(Component.literal("#" + order.id + " ").append(OrderBook.item(order).getDescription()));
                    out.value(Component.translatable("mi.factory.delivered"), order.delivered + "/" + order.quantity);
                    out.value(Component.translatable("mi.factory.remaining"), Integer.toString(order.remaining()));
                    order.previousDelivered().ifPresent(before -> out.value(Component.translatable("mi.factory.last_delivery"),
                            before + " → " + order.delivered));
                }
                out.line(Component.translatable("mi.factory.queue_hint").withStyle(ChatFormatting.GRAY));
            }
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
            if (source.length() > INLINE_PREVIEW_MAX || imageBytes > 0 && source.isEmpty()) return false;
            boolean written = writeProgramToRom(text);
            player.displayClientMessage(written ? Component.translatable("mi.plc.installed", romUsed()) : buildFailure(), true);
            return written;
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
                case 2, 10 -> {
                    // A stale "clear variables" packet must never acknowledge an unknown delivery.
                    if (reviewRequired != (id == 10) || quarantined()) return false;
                    if (reviewRequired) {
                        requests.clear();
                        reviewRequired = false;
                        running = false;
                    }
                    reloadRom();
                    setChanged();
                }
                case 5 -> {
                    if (!(level instanceof ServerLevel sl)) return false;
                    step(sl);
                }
                case 7 -> {
                    if (runtime != null) runtime.releaseAll();
                    invalidateForecast();
                    epoch++;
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
                    } else if (source.isEmpty() && romUsed() > 0) {
                        player.displayClientMessage(Component.translatable("mi.plc.no_source"), true);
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
                        player.displayClientMessage(Component.translatable("mi.plc.installed", romUsed()), true);
                    } else {
                        player.displayClientMessage(buildFailure(), true);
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
            tag.putDouble("cpu_temp", temperature);
            tag.putInt("powered_ticks", poweredTicks);
            if (powerFault) tag.putBoolean("power_loss", true);
            if (booting()) {
                if (startup.pendingTx()) tag.putBoolean("bios_pending", true);
                else BinaryTags.putOwned(tag, "bios_boundary", startup.saveBoundary(), startup.boundaryLimit());
            } else if (startup != null && startup.frames() > 0 && !startup.held()) {
                tag.putString("bios_digest", startup.identity());
                tag.putInt("bios_frames", startup.frames());
                tag.putLong("bios_ticks", startup.cycles());
                tag.putInt("bios_peak", startup.stackPeak());
                tag.putInt("bios_video", startup.videoEntry());
                tag.putInt("bios_input", startup.inputMask());
            }
            if (debugOff) tag.putBoolean("debug_off", true);
            ContainerHelper.saveAllItems(tag, hw, registries);
            electric.save(tag);
            tag.putBoolean("running", running);
            tag.putInt("signal", signal);
            if (!pendingProgram.isEmpty()) io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "pending_program", pendingProgram);
            if (pendingDropFastCpu) tag.putBoolean("pending_drop_fast_cpu", true);
            if (!label.isEmpty()) tag.putString("label", label);
            settings().write(tag);
            if (staged != null) {
                var next = new CompoundTag();
                staged.write(next);
                tag.put("pending_setup", next);
            }
            if (requiredRom != null) requiredRom.write(tag);
            tag.putLong("scan_count", scans);
            tag.putUUID("plc_id", chassisId);
            room.save(tag);
            tag.putLong("plc_epoch", epoch);
            tag.putLong("plc_boot", bootGeneration);
            tag.putLong("plc_profile", profileVersion);
            if (schedulingFault != null) {
                var event = new CompoundTag();
                event.putLong("tick", schedulingTick);
                event.putLong("epoch", schedulingFault.epoch());
                event.putString("status", schedulingFault.status().name());
                event.putInt("depth", schedulingFault.queueDepth());
                event.putLong("start_ns", schedulingFault.started());
                event.putLong("end_ns", schedulingFault.finished());
                event.putLong("wait_ns", schedulingFault.waited());
                event.putBoolean("exited", !quarantined());
                tag.put("plc_schedule", event);
            }
            if (migrationStop) tag.putBoolean("migration_stop", true);
            if (!bootFault.isEmpty()) tag.putString("plc_fault", bootFault);
            if (programStop != null && programStop.reason().equals(bootFault)) {
                tag.putInt("plc_fault_site", programStop.pc());
                tag.putString("plc_fault_image", programStop.image());
            }
            if (reviewRequired) tag.putBoolean("plc_review", true);
            else if (!powerFault && runtime != null && runtime.fault() == null && bootFault.isEmpty()) {
                if (startup != null) tag.putString("bios_digest", startup.identity());
                BinaryTags.putOwned(tag, "plc_boundary", runtime.machine().save(), runtime.machine().snapshotLimit());
                if (videoRegisters != null) tag.putByteArray("video_regs", videoRegisters);
                else if (display != null && display.active() && !display.direct()) tag.putByteArray("video_regs", display.registers());
                requests.save(tag);
            } else if (requests.hasTransactions()) tag.putBoolean("plc_review", true);
            if (!forced().isEmpty()) {
                var f = new CompoundTag();
                forced().forEach(f::putDouble);
                tag.put("forced", f);
            }
            // An empty queue can still have delayed senders referencing its former IDs.
            if (central()) tag.put("orders", orders.save());
        }

        private record Settings(Map<String, String> labels, Map<String, Double> parameters) {
            static Settings read(CompoundTag src) {
                var labels = new java.util.LinkedHashMap<String, String>();
                var b = src.getCompound("bindings");
                for (String name : b.getAllKeys()) {
                    String value = b.getString(name);
                    if (!name.isBlank() && !value.isBlank()) labels.put(name, value);
                }
                var parameters = new java.util.LinkedHashMap<String, Double>();
                var p = src.getCompound("params");
                for (String name : p.getAllKeys()) {
                    if (!name.isBlank() && p.get(name) instanceof NumericTag n && Double.isFinite(n.getAsDouble())) {
                        parameters.put(name, n.getAsDouble());
                    }
                }
                return new Settings(labels, parameters);
            }

            void write(CompoundTag dst) {
                if (!labels.isEmpty()) {
                    var b = new CompoundTag();
                    labels.forEach(b::putString);
                    dst.put("bindings", b);
                }
                if (!parameters.isEmpty()) {
                    var p = new CompoundTag();
                    parameters.forEach(p::putDouble);
                    dst.put("params", p);
                }
            }
        }

        private Settings settings() { return new Settings(bindings, paramOverrides); }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (!label.isEmpty()) tag.putString("label", label);
            if (requiredRom != null) {
                requiredRom.write(tag);
                return;
            }
            String prog = pendingProgram.isEmpty() ? source : pendingProgram;
            if (!prog.isEmpty()) {
                io.github.muxue1230.mi.core.nbt.LongTextNbt.write(tag, "program", prog);
            } else if (PlcRomItem.hasProgram(hw.get(mainRomSlot()))) {
                byte[] image = installedImage();
                if (image.length != 0) PlcRequirements.describe(central(), image).write(tag);
                return;
            }
            (staged == null ? settings() : staged).write(tag);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("label")) setLabel(tag.getString("label"));
            if (tag.contains(PlcRequirements.KEY)) {
                var hint = PlcRequirements.read(tag);
                if (hint != null && hint.central() == central()) {
                    byte[] image = installedImage();
                    requiredRom = image.length > 0 && hint.equals(PlcRequirements.describe(central(), image)) ? null : hint;
                    pendingProgram = "";
                    staged = null;
                    setChanged();
                }
                return;
            }
            var copied = Settings.read(tag);
            String prog = io.github.muxue1230.mi.core.nbt.LongTextNbt.read(tag, "program");
            boolean occupied = PlcRomItem.hasProgram(hw.get(mainRomSlot()));
            if (occupied && !prog.isEmpty() && (!prog.equals(source) || !paramOverrides.equals(copied.parameters()))) {
                // Keep the destination program, its bindings and the physical chip together until a blank is supplied.
                if (running) safeStop();
                running = false;
                pendingProgram = prog;
                staged = copied;
                requiredRom = null;
                pendingTried = false;
                setChanged();
                return;
            }
            setBindings(copied.labels());
            if (!occupied) {
                paramOverrides.clear();
                paramOverrides.putAll(copied.parameters());
            }
            if (!prog.isEmpty()) {
                pendingTried = false;
                staged = null;
                requiredRom = null;
                pendingProgram = occupied ? "" : prog;
                tryFlushPendingProgram();
                if (!pendingProgram.isEmpty()) running = false;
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
            // Loading a saved boundary is not a live hardware change. In particular, never write
            // the previous program's outputs to the bindings just read from the new save.
            runtime = null;
            startup = null;
            spi = null;
            requests.clear();
            biosDraftIssue = null;
            buildError = "";
            buildSite = null;
            reviewRequired = tag.getBoolean("plc_review") || PlcRequests.UNCONFIRMED.equals(tag.getString("plc_fault"));
            devices = List.of();
            cachedVersion = -1;
            currentWatts = 0;
            for (int i = 0; i < hw.size(); i++) hw.set(i, ItemStack.EMPTY);
            temperature = tag.contains("cpu_temp") ? tag.getDouble("cpu_temp") : 20;
            if (!Double.isFinite(temperature)) temperature = 20;
            nextAmbientSample = 0;
            poweredTicks = Math.clamp(tag.getInt("powered_ticks"), 0, RetainedMemory.CHECK_TICKS - 1);
            powerFault = tag.getBoolean("power_loss");
            debugOff = tag.getBoolean("debug_off");
            display = null;
            captured = null;
            videoRegisters = null;
            panelSeen = panelSample = Long.MIN_VALUE;
            poweredLastTick = false;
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
            var saved = Settings.read(tag);
            bindings.clear();
            bindings.putAll(saved.labels());
            paramOverrides.clear();
            paramOverrides.putAll(saved.parameters());
            staged = !pendingProgram.isEmpty() && tag.contains("pending_setup") ? Settings.read(tag.getCompound("pending_setup")) : null;
            requiredRom = PlcRequirements.read(tag);
            scans = Math.max(0, tag.getLong("scan_count"));
            if (tag.hasUUID("plc_id")) chassisId = tag.getUUID("plc_id");
            room.load(tag);
            epoch = Math.max(epoch, tag.getLong("plc_epoch"));
            bootGeneration = Math.max(bootGeneration, tag.getLong("plc_boot"));
            profileVersion = Math.max(0, tag.getLong("plc_profile"));
            schedulingFault = null;
            if (tag.contains("plc_schedule")) {
                var event = tag.getCompound("plc_schedule");
                schedulingTick = event.getLong("tick");
                String kind = event.getString("status");
                if (kind.equals("TIMEOUT") || kind.equals("OVERLOAD")) {
                    schedulingFault = new ScanBatch.Event(chassisId, event.getLong("epoch"), ScanBatch.Status.valueOf(kind),
                            Math.max(0, event.getInt("depth")), event.getLong("start_ns"), event.getLong("end_ns"),
                            Math.max(0, event.getLong("wait_ns")));
                }
            }
            if (central() && tag.getBoolean("recovery_rom")) PlcRomItem.setRescue(hw.get(libRomSlot()), true);
            recoveryRom = central() && PlcRomItem.rescue(hw.get(libRomSlot()));
            migrationStop = tag.getBoolean("migration_stop") || tag.getInt("hw_v") < HW_SCHEMA_VERSION;
            pendingTried = false;
            reloadRom(tag);
            if (tag.contains("plc_fault", Tag.TAG_STRING) && bootFault.isEmpty()) {
                bootFault = tag.getString("plc_fault");
                if (tag.contains("plc_fault_site", Tag.TAG_INT))
                    locateStop(tag.getString("plc_fault_image"), tag.getInt("plc_fault_site"));
                if (!bootFault.isEmpty()) running = false;
            }
            if (migrationStop) {
                running = false;
                signal = 0;
            }
            if (tag.contains("plc_requests") && (runtime == null || migrationStop || !bootFault.isEmpty()))
                reviewRequired = true;
            if (runtime != null && !migrationStop && !reviewRequired) {
                try {
                    if (tag.contains("plc_boundary")) {
                        if (!tag.getString("bios_digest").equals(startup == null ? "" : startup.identity())) {
                            throw new IllegalArgumentException("BIOS_CHANGED");
                        }
                        runtime.machine().restore(BinaryTags.get(tag, "plc_boundary", runtime.machine().snapshotLimit()));
                        if (tag.contains("plc_boot")) bootGeneration = tag.getLong("plc_boot");
                        requests.restore(tag, runtime.machine());
                        byte[] regs = tag.getByteArray("video_regs");
                        if (regs.length == 3 && !debugOff) videoRegisters = regs;
                    } else if (tag.contains("plc_requests")) throw new IllegalStateException(PlcRequests.UNCONFIRMED);
                    CompoundTag forces = tag.getCompound("forced");
                    for (String key : forces.getAllKeys()) {
                        if (forces.get(key) instanceof NumericTag n) runtime.force(key, n.getAsDouble());
                    }
                } catch (RuntimeException failure) {
                    running = false;
                    signal = 0;
                    bootFault = diagnostic(failure);
                    reviewRequired = tag.contains("plc_requests") || PlcRequests.UNCONFIRMED.equals(bootFault);
                    requests.clear();
                }
            }
            if (reviewRequired) {
                running = false;
                signal = 0;
            }
            orders.load(tag.getCompound("orders"));
        }
    }
}

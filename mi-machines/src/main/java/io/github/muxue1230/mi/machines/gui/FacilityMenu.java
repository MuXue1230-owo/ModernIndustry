package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.logic.LabSession;
import io.github.muxue1230.mi.machines.logic.ResearchLabLogic;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 多方块设施的通用界面：左边是进料口（3×3，可在多个进料口之间切换），右边是出料口，中间进度与开关，
 * 侧栏是流体、能量和数据点。物品槽直接对应端口方块里的物品，玩家可以手动放取。
 */
public class FacilityMenu extends AbstractContainerMenu implements SyncedMenu {
    public static final int IN = 0, OUT = 9, PLAYER = 18;
    public static final int BTN_PREV_IN = 0, BTN_NEXT_IN = 1, BTN_PREV_OUT = 2, BTN_NEXT_OUT = 3, BTN_POWER = 4;

    private final BlockPos pos;
    private final @Nullable ControllerBlockEntity be;
    private final @Nullable ServerPlayer player;
    private final List<ItemPortBlockEntity> inPorts = new ArrayList<>();
    private final List<ItemPortBlockEntity> outPorts = new ArrayList<>();
    private int selIn, selOut;
    private CompoundTag data = new CompoundTag();
    private int tick;
    private final @Nullable LabSession lab;
    private long lastRequest;
    private int requests;
    private final GuiLayout layout;

    /** 客户端。 */
    public FacilityMenu(int id, Inventory inv, BlockPos pos, GuiLayout layout) {
        this(id, inv, pos, null, layout);
    }

    /** 服务端按设施当前的端口与数据算布局。 */
    public static GuiLayout layoutOf(ControllerBlockEntity be) {
        int in = 0, out = 0;
        if (be.state() == StructureState.FORMED && be.getLevel() != null) {
            for (PortInfo p : be.context().ports()) {
                if (!(be.getLevel().getBlockEntity(p.pos()) instanceof ItemPortBlockEntity)) continue;
                if (p.role() == PortRole.INPUT || p.role() == PortRole.CATALYST) in++;
                else if (p.role() == PortRole.OUTPUT || p.role() == PortRole.BYPRODUCT) out++;
            }
            var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(be.getLevel(), be.getBlockPos());
            if (fs != null && fs.hasItems()) {
                in++;
                out++;
            }
        }
        return GuiLayout.facility(FacilitySync.build(be), in, out);
    }

    public GuiLayout layout() {
        return layout;
    }

    /** 服务端。 */
    public FacilityMenu(int id, Inventory inv, BlockPos pos, @Nullable ControllerBlockEntity be, GuiLayout layout) {
        super(MiMenus.FACILITY.get(), id);
        this.layout = layout;
        this.pos = pos;
        this.be = be;
        this.player = inv.player instanceof ServerPlayer sp ? sp : null;
        this.lab = be != null && be.logic() instanceof ResearchLabLogic logic ? new LabSession(be, logic) : null;
        if (be != null) collectPorts();
        if (lab != null) {
            // Open at the controller's own staging inventory, never a network-fed port.
            selIn = Math.max(0, inPorts.size() - 1);
            selOut = Math.max(0, outPorts.size() - 1);
        }
        Container inC = be != null ? new PortSlotContainer(() -> pick(inPorts, selIn)) : new SimpleContainer(9);
        Container outC = be != null ? new PortSlotContainer(() -> pick(outPorts, selOut)) : new SimpleContainer(9);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                addSlot(new PortSlot(inC, c + r * 3, 8 + c * 18, 30 + r * 18, () -> count("in") > 0, true));
            }
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                addSlot(new PortSlot(outC, c + r * 3, 116 + c * 18, 30 + r * 18, () -> count("out") > 0, false));
            }
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c + r * 9 + 9, 8 + c * 18, layout.invY() + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, 8 + c * 18, layout.invY() + 58));
    }

    public BlockPos pos() {
        return pos;
    }

    private static @Nullable Container pick(List<ItemPortBlockEntity> list, int i) {
        return i >= 0 && i < list.size() && !list.get(i).isRemoved() ? list.get(i) : null;
    }

    /** 进料口、出料口数：服务端按端口列表，客户端按同步数据。 */
    private int count(String which) {
        if (be != null) return which.equals("in") ? inPorts.size() : outPorts.size();
        return data.getInt(which);
    }

    private void collectPorts() {
        inPorts.clear();
        outPorts.clear();
        if (be == null || be.state() != StructureState.FORMED || be.getLevel() == null) return;
        for (PortInfo p : be.context().ports()) {
            if (!(be.getLevel().getBlockEntity(p.pos()) instanceof ItemPortBlockEntity ip)) continue;
            if (p.role() == PortRole.INPUT || p.role() == PortRole.CATALYST) inPorts.add(ip);
            else if (p.role() == PortRole.OUTPUT || p.role() == PortRole.BYPRODUCT) outPorts.add(ip);
        }
        // 设施自带存储排在最后一页：没有进出料口时就是唯一一页
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(be.getLevel(), be.getBlockPos());
        if (fs != null && fs.hasItems()) {
            inPorts.add(fs.itemIn());
            outPorts.add(fs.itemOut());
        }
        selIn = Math.min(selIn, Math.max(0, inPorts.size() - 1));
        selOut = Math.min(selOut, Math.max(0, outPorts.size() - 1));
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (be == null) return false;
        switch (id) {
            case BTN_PREV_IN -> selIn = cycle(selIn, -1, inPorts.size());
            case BTN_NEXT_IN -> selIn = cycle(selIn, 1, inPorts.size());
            case BTN_PREV_OUT -> selOut = cycle(selOut, -1, outPorts.size());
            case BTN_NEXT_OUT -> selOut = cycle(selOut, 1, outPorts.size());
            case BTN_POWER -> {
                long now = be.getLevel().getGameTime();
                if (be.machine().status() == MachineStatus.OFF) be.machine().turnOn(now);
                else be.machine().turnOff(ReasonCode.STOPPED_BY_USER, now);
                be.setChanged();
            }
            default -> {
                return false;
            }
        }
        tick = 0;
        broadcastChanges();
        return true;
    }

    public void research(ServerPlayer sender, LabPayload packet) {
        if (lab == null || player != sender || packet.containerId() != containerId || sender.containerMenu != this
                || !packet.valid() || !stillValid(sender) || sender.isSpectator() || !sender.mayBuild()
                || !sender.level().mayInteract(sender, pos)) return;
        long now = sender.level().getGameTime();
        if (lastRequest != now) {
            requests = 0;
            lastRequest = now;
        }
        if (++requests > 4) return;
        lab.handle(packet);
        tick = 0;
        broadcastChanges();
    }

    private static int cycle(int i, int d, int n) {
        return n <= 0 ? 0 : Math.floorMod(i + d, n);
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (be == null || player == null) return;
        if (tick++ % 10 != 0) return;
        if (tick % 40 == 1) collectPorts(); // 结构重新成型后端口可能变了
        CompoundTag tag = FacilitySync.build(be);
        tag.putInt("in", inPorts.size());
        tag.putInt("out", outPorts.size());
        tag.putInt("sel_in", selIn);
        tag.putInt("sel_out", selOut);
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(be.getLevel(), be.getBlockPos());
        tag.putBoolean("internal", fs != null && fs.hasItems());
        if (lab != null && be.state() == StructureState.FORMED) tag.put("lab", lab.view());
        MiPlatform.get().sendToPlayer(player, new FacilitySyncPayload(containerId, tag));
    }

    @Override
    public void receive(CompoundTag data) {
        this.data = data;
    }

    @Override
    public CompoundTag data() {
        return data;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < PLAYER) {
            if (!moveItemStackTo(stack, PLAYER, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!slots.get(IN).isActive() || !moveItemStackTo(stack, IN, IN + 9, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player p) {
        if (be == null) return true;
        return !be.isRemoved() && be.getLevel() == p.level() && p.level().getBlockEntity(pos) == be
                && (lab == null || be.state() == StructureState.FORMED)
                && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }

    /** 端口槽：没有对应端口时隐藏；出料口只能取不能放。 */
    static final class PortSlot extends Slot {
        private final BooleanSupplier active;
        private final boolean input;

        PortSlot(Container c, int index, int x, int y, BooleanSupplier active, boolean input) {
            super(c, index, x, y);
            this.active = active;
            this.input = input;
        }

        @Override
        public boolean isActive() {
            return active.getAsBoolean();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return input && isActive();
        }
    }
}

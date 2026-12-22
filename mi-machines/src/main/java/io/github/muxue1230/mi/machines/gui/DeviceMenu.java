package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.machines.control.plc.OrderBook;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRoom;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 单方块设备的通用界面：上半是设备的物品槽，右侧信息栏由 {@link GuiDevice#writeGui} 填写。 */
public class DeviceMenu extends AbstractContainerMenu implements SyncedMenu {
    private final BlockPos pos;
    private final @Nullable BlockEntity be;
    private final @Nullable ServerPlayer player;
    private final List<GuiDevice.SlotSpec> specs;
    private final int deviceSlots;
    private final GuiLayout layout;
    private CompoundTag data = new CompoundTag();
    private int tick;
    private final OrderBook.Lookup orderLookup = new OrderBook.Lookup();
    private boolean roomOpen;
    private @Nullable DebugProbe roomProbe;
    private String roomResult = "";
    private long lastRoomCommand = Long.MIN_VALUE;
    private final ProgramTransferPayloads.Assembler c2sAssembler = new ProgramTransferPayloads.Assembler();

    /** 客户端：从打开时附带的数据读出槽位布局。 */
    public static DeviceMenu client(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int n = buf.readVarInt();
        List<GuiDevice.SlotSpec> specs = new ArrayList<>();
        for (int i = 0; i < n; i++) specs.add(new GuiDevice.SlotSpec(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
        return new DeviceMenu(id, inv, pos, null, specs, GuiLayout.read(buf));
    }

    /** 服务端按设备当前的界面内容算布局。 */
    public static GuiLayout layoutOf(BlockEntity be) {
        GuiDevice d = (GuiDevice) be;
        GuiWriter w = new GuiWriter(be.getLevel().registryAccess());
        d.writeGui(w);
        return GuiLayout.device(d.guiSlots(), w.build());
    }

    public static void writeOpen(RegistryFriendlyByteBuf buf, BlockEntity be, GuiLayout layout) {
        buf.writeBlockPos(be.getBlockPos());
        List<GuiDevice.SlotSpec> specs = ((GuiDevice) be).guiSlots();
        buf.writeVarInt(specs.size());
        for (GuiDevice.SlotSpec s : specs) {
            buf.writeVarInt(s.index());
            buf.writeVarInt(s.x());
            buf.writeVarInt(s.y());
            buf.writeBoolean(s.insert());
        }
        layout.write(buf);
    }

    public DeviceMenu(int id, Inventory inv, BlockPos pos, @Nullable BlockEntity be, List<GuiDevice.SlotSpec> specs, GuiLayout layout) {
        super(MiMenus.DEVICE.get(), id);
        this.layout = layout;
        this.pos = pos;
        this.be = be;
        this.player = inv.player instanceof ServerPlayer sp ? sp : null;
        this.specs = specs;
        Container c;
        if (be instanceof GuiDevice d && d.guiContainer() != null) {
            c = d.guiContainer();
        } else {
            int size = 0;
            for (GuiDevice.SlotSpec s : specs) size = Math.max(size, s.index() + 1);
            c = new SimpleContainer(Math.max(1, size));
        }
        for (GuiDevice.SlotSpec s : specs) {
            boolean insert = s.insert();
            addSlot(new Slot(c, s.index(), s.x(), s.y()) {
                @Override
                public boolean mayPickup(Player player) {
                    return !(container instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity plc)
                            || plc.canUnplug(getContainerSlot());
                }

                @Override
                public boolean mayPlace(ItemStack stack) {
                    return insert && container.canPlaceItem(getContainerSlot(), stack);
                }
            });
        }
        deviceSlots = specs.size();
        for (int r = 0; r < 3; r++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col + r * 9 + 9, 8 + col * 18, layout.invY() + r * 18));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col, 8 + col * 18, layout.invY() + 58));
    }

    public GuiLayout layout() {
        return layout;
    }

    public BlockPos pos() {
        return pos;
    }

    public int deviceSlots() {
        return deviceSlots;
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (!(be instanceof GuiDevice d) || player == null) return;
        if (tick++ % 10 != 0) return;
        GuiWriter w = new GuiWriter(player.registryAccess());
        if (orderLookup.id() != 0 && be instanceof PlcBlockEntity plc) plc.writeGui(w, orderLookup.id());
        else d.writeGui(w);
        var snapshot = w.build();
        if (roomOpen && be instanceof PlcBlockEntity plc) {
            var room = plc.room().view(player, roomProbe);
            room.putString("reply", roomResult);
            snapshot.put("plc_room", room);
        }
        MiPlatform.get().sendToPlayer(player, new FacilitySyncPayload(containerId, snapshot));
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (!(be instanceof GuiDevice d) || !(p instanceof ServerPlayer sp) || !stillValid(p)) return false;
        boolean ok = d.guiButton(sp, id);
        if (ok) {
            be.setChanged();
            tick = 0;
            broadcastChanges();
        }
        return ok;
    }

    void text(ServerPlayer p, int id, String text) {
        if (!(be instanceof GuiDevice d) || !stillValid(p)) return;
        if (id == PlcRoom.MENU && be instanceof PlcBlockEntity plc && p == player) {
            if (text.equals("close")) {
                roomOpen = false;
                roomProbe = null;
                roomResult = "";
                return;
            }
            if (roomOpen && text.equals("unwatch")) {
                roomProbe = null;
                roomResult = "";
                return; // never lose an unsubscribe to the per-tick command throttle
            }
            long now = p.level().getGameTime();
            if (now == lastRoomCommand) return;
            lastRoomCommand = now;
            if (text.equals("open")) {
                roomOpen = true;
                roomProbe = null;
                roomResult = "";
            } else if (roomOpen && plc.central() && text.startsWith("watch ")) {
                try {
                    roomProbe = DebugProbe.parse(text.substring(6));
                    roomResult = "";
                } catch (IllegalArgumentException invalid) {
                    roomProbe = null;
                    roomResult = "bad_watch";
                }
            } else if (roomOpen) roomResult = plc.room().action(p, text);
            else return;
            tick = 0;
            broadcastChanges();
            return;
        }
        if (id == 3 && be instanceof PlcBlockEntity plc && plc.central() && orderLookup.accept(text)) {
            tick = 0;
            broadcastChanges();
            return;
        }
        if (d.guiText(p, id, text)) {
            be.setChanged();
            tick = 0;
            broadcastChanges();
        }
    }

    private final FirmwareTransfer.Receiver binary = new FirmwareTransfer.Receiver();

    void receiveFirmware(ServerPlayer player, FirmwareTransfer.Upload part) {
        if (!(be instanceof io.github.muxue1230.mi.machines.control.plc.ProgramHost host) || !stillValid(player)) return;
        boolean bios = FirmwareTransfer.isBios(part.id());
        String result;
        try {
            byte[] image = binary.accept(part.id(), part.index(), part.length(), part.bytes());
            if (image == null) return;
            if (bios) result = host instanceof PlcBlockEntity plc ? plc.installBiosImage(image) : "TARGET_MISMATCH";
            else result = host.installImage(image);
            tick = 0;
            broadcastChanges();
        } catch (IllegalArgumentException malformed) {
            result = "INVALID_FORMAT";
        }
        ProgramTransferPayloads.sendToPlayer(player, containerId,
                bios ? ProgramTransferPayloads.S2C_BIOS_RESULT : ProgramTransferPayloads.S2C_RESULT, result);
    }

    void receiveChunk(ServerPlayer p, ProgramTransferPayloads.ProgramChunkC2SPayload payload) {
        if (!(be instanceof io.github.muxue1230.mi.machines.control.plc.ProgramHost host) || !stillValid(p)) return;
        String full = c2sAssembler.accept(payload.containerId(), payload.kind(), payload.transferId(), payload.index(), payload.total(), payload.chunk());
        if (full == null) return;
        switch (payload.kind()) {
            case ProgramTransferPayloads.C2S_REQUEST_BIOS, ProgramTransferPayloads.C2S_INSTALL_BIOS,
                    ProgramTransferPayloads.C2S_EXPORT_BIOS -> {
                if (!(host instanceof PlcBlockEntity plc) || !plc.central()) return;
                if (payload.kind() == ProgramTransferPayloads.C2S_REQUEST_BIOS) {
                    ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_BIOS_SOURCE,
                            plc.biosSource());
                } else if (payload.kind() == ProgramTransferPayloads.C2S_EXPORT_BIOS) {
                    var data = plc.installedBios();
                    if (data.length > 0) FirmwareTransfer.send(p, containerId, data, true);
                    else ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_BIOS_RESULT, "NO_IMAGE");
                } else {
                    String result = plc.installBios(full);
                    tick = 0;
                    broadcastChanges();
                    ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_BIOS_RESULT, result);
                }
            }
            case ProgramTransferPayloads.C2S_EXPORT -> {
                byte[] image = host.installedImage();
                if (image.length > 0) FirmwareTransfer.send(p, containerId, image);
                else ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_RESULT, "NO_IMAGE");
            }
            case ProgramTransferPayloads.C2S_INSTALL -> {
                String result;
                try {
                    var draft = io.github.muxue1230.mi.machines.control.plc.ProgramHost.Draft.decode(full);
                    result = host.install(draft.source(), draft.bindings(), draft.params());
                } catch (IllegalArgumentException invalid) {
                    result = "INVALID_DRAFT";
                }
                be.setChanged();
                tick = 0;
                broadcastChanges();
                ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_RESULT, result);
            }
            case ProgramTransferPayloads.C2S_SAVE_SOURCE -> {
                if (full.length() > 32000) return;
                host.setProgram(full);
                be.setChanged();
                tick = 0;
                broadcastChanges();
            }
            case ProgramTransferPayloads.C2S_SAVE_BINDINGS -> {
                try {
                    host.applyBindingsText(full);
                } catch (IllegalArgumentException invalid) {
                    return;
                }
                be.setChanged();
                tick = 0;
                broadcastChanges();
            }
            case ProgramTransferPayloads.C2S_REQUEST_SOURCE -> {
                ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_SOURCE, host.programSource());
            }
            case ProgramTransferPayloads.C2S_HEADERS -> {
                if ("basic".equals(host.programTarget())) return;
                ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_HEADERS,
                        io.github.muxue1230.mi.machines.control.plc.PlcHeaders.INSTANCE.index());
            }
            case ProgramTransferPayloads.C2S_HEADER_BODY -> {
                if ("basic".equals(host.programTarget()) || full.length() > 160) return;
                String body = io.github.muxue1230.mi.machines.control.plc.PlcHeaders.INSTANCE.files().get(full);
                ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_HEADER_BODY,
                        body == null ? "" : full + "\n" + body);
            }
            case ProgramTransferPayloads.C2S_LIBRARY -> {
                var library = io.github.muxue1230.mi.machines.control.plc.PlcLibrary.INSTANCE;
                for (String page : library.metadataPages(host.programTarget())) {
                    ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_LIBRARY_META, page);
                }
            }
            case ProgramTransferPayloads.C2S_REQUEST_LIBRARY_BODY -> {
                var id = net.minecraft.resources.ResourceLocation.tryParse(full.strip());
                var entry = id == null ? null : io.github.muxue1230.mi.machines.control.plc.PlcLibrary.INSTANCE.get(id);
                if (entry != null) {
                    ProgramTransferPayloads.sendToPlayer(p, containerId, ProgramTransferPayloads.S2C_LIBRARY_BODY, entry.source());
                }
            }
            case ProgramTransferPayloads.C2S_WRITE_LIBRARY_TO_CARD -> {
                var id = net.minecraft.resources.ResourceLocation.tryParse(full.strip());
                var entry = id == null ? null : io.github.muxue1230.mi.machines.control.plc.PlcLibrary.INSTANCE.get(id);
                if (entry != null) {
                    ItemStack card = p.getMainHandItem().getItem() instanceof io.github.muxue1230.mi.machines.control.ProgramCardItem
                            ? p.getMainHandItem()
                            : (p.getOffhandItem().getItem() instanceof io.github.muxue1230.mi.machines.control.ProgramCardItem ? p.getOffhandItem() : ItemStack.EMPTY);
                    if (!card.isEmpty()) {
                        io.github.muxue1230.mi.machines.control.ProgramCardItem.store(card, entry.id().toString(), entry.source());
                        p.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.program_card.saved"), true);
                    }
                }
            }
            default -> {}
        }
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
        if (!slot.hasItem() || !slot.mayPickup(p)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < deviceSlots && be instanceof io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity) {
            // Move a detached copy so setItem sees the pre-removal chip, even when the stack becomes empty.
            var remaining = stack.copy();
            if (!moveItemStackTo(remaining, deviceSlots, slots.size(), true)) return ItemStack.EMPTY;
            slot.setByPlayer(remaining.isEmpty() ? ItemStack.EMPTY : remaining);
            return copy;
        } else if (index < deviceSlots) {
            if (!moveItemStackTo(stack, deviceSlots, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            boolean moved = false;
            for (int i = 0; i < deviceSlots && !stack.isEmpty(); i++) {
                if (slots.get(i).mayPlace(stack)) moved |= moveItemStackTo(stack, i, i + 1, false);
            }
            if (!moved) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player p) {
        if (be == null) return true;
        return !be.isRemoved() && p.level().getBlockEntity(pos) == be
                && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }
}

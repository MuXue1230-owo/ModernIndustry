package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.gui.FacilitySyncPayload;
import io.github.muxue1230.mi.machines.gui.MiMenus;
import io.github.muxue1230.mi.machines.gui.SyncedMenu;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

/** 客户端界面入口：数据包处理器与菜单 → 界面的对应关系。平台的客户端部分调用。 */
public final class MiClientGui {
    private MiClientGui() {}

    public interface ScreenSink {
        <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void register(MenuType<? extends M> type, ScreenFactory<M, S> ctor);
    }

    /** 原版的 MenuScreens.ScreenConstructor 不公开，这里用同形的接口。 */
    public interface ScreenFactory<M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> {
        S create(M menu, net.minecraft.world.entity.player.Inventory inventory, net.minecraft.network.chat.Component title);
    }

    private static final io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.Assembler S2C_ASSEMBLER =
            new io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.Assembler();

    public static void init() {
        MiPlatform.get().setClientHandler(io.github.muxue1230.mi.machines.env.WaterTintPayload.TYPE, WaterTint::receive);
        MiPlatform.get().setClientHandler(io.github.muxue1230.mi.machines.gui.FirmwareTransfer.Download.TYPE, p -> {
            var mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.containerMenu.containerId == p.container()
                    && mc.screen instanceof PlcEditorScreen editor) editor.receiveImage(p);
        });
        MiPlatform.get().setClientHandler(FacilitySyncPayload.TYPE, p -> {
            var player = Minecraft.getInstance().player;
            if (player != null && player.containerMenu.containerId == p.containerId() && player.containerMenu instanceof SyncedMenu m) {
                m.receive(p.data());
            }
        });
        MiPlatform.get().setClientHandler(io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.ProgramChunkS2CPayload.TYPE, p -> {
            var player = Minecraft.getInstance().player;
            if (player == null || player.containerMenu.containerId != p.containerId()) return;
            String full = S2C_ASSEMBLER.accept(p.containerId(), p.kind(), p.transferId(), p.index(), p.total(), p.chunk());
            if (full == null) return;
            if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_LIBRARY_META) {
                try {
                    var tag = net.minecraft.nbt.TagParser.parseTag(full);
                    if (Minecraft.getInstance().screen instanceof PlcEditorScreen editor) editor.receiveLibrary(tag);
                } catch (Exception ignored) {}
                return;
            }
            var screen = Minecraft.getInstance().screen;
            if (screen instanceof PlcEditorScreen editor) {
                if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_SOURCE) editor.receiveSource(full);
                else if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_LIBRARY_BODY) editor.receiveLibraryBody(full);
                else if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_HEADERS) editor.receiveHeaders(full);
                else if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_HEADER_BODY) editor.receiveHeader(full);
                else if (p.kind() == io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads.S2C_RESULT) editor.receiveResult(full);
            }
        });
    }

    public static void registerScreens(ScreenSink sink) {
        sink.register(MiMenus.FACILITY.get(), FacilityScreen::new);
        sink.register(MiMenus.DEVICE.get(), DeviceScreen::new);
    }
}

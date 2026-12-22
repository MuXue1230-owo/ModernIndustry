package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.control.plc.MatrixInput;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.Registrar;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuType;

/** 界面：菜单类型与数据包。 */
public final class MiMenus {
    public static final Registrar<MenuType<?>> MENUS = MiPlatform.get().registrar(Registries.MENU, MiConstants.MOD_ID);

    public static final RegistryRef<MenuType<FacilityMenu>> FACILITY = MENUS.register("facility",
            () -> MiPlatform.get().createMenuType((id, inv, buf) -> new FacilityMenu(id, inv, buf.readBlockPos(), GuiLayout.read(buf))));

    public static final RegistryRef<MenuType<DeviceMenu>> DEVICE = MENUS.register("device",
            () -> MiPlatform.get().createMenuType(DeviceMenu::client));

    private MiMenus() {}

    public static void init() {
        MatrixInput.register();
        MiPlatform.get().registerClientbound(FacilitySyncPayload.TYPE, FacilitySyncPayload.CODEC);
        MiPlatform.get().registerClientbound(FirmwareTransfer.Download.TYPE, FirmwareTransfer.Download.CODEC);
        MiPlatform.get().registerServerbound(FirmwareTransfer.Upload.TYPE, FirmwareTransfer.Upload.CODEC, (p, player) -> {
            if (player.containerMenu.containerId == p.container() && player.containerMenu instanceof DeviceMenu menu)
                menu.receiveFirmware(player, p);
        });
        MiPlatform.get().registerClientbound(ProgramTransferPayloads.ProgramChunkS2CPayload.TYPE, ProgramTransferPayloads.ProgramChunkS2CPayload.CODEC);
        MiPlatform.get().registerServerbound(LabPayload.TYPE, LabPayload.CODEC, (p, player) -> {
            if (player.containerMenu instanceof FacilityMenu m) m.research(player, p);
        });
        MiPlatform.get().registerServerbound(DeviceTextPayload.TYPE, DeviceTextPayload.CODEC, (p, player) -> {
            if (player.containerMenu.containerId == p.containerId() && player.containerMenu instanceof DeviceMenu m) m.text(player, p.id(), p.text());
        });
        MiPlatform.get().registerServerbound(ProgramTransferPayloads.ProgramChunkC2SPayload.TYPE, ProgramTransferPayloads.ProgramChunkC2SPayload.CODEC, (p, player) -> {
            if (player.containerMenu.containerId == p.containerId() && player.containerMenu instanceof DeviceMenu m) m.receiveChunk(player, p);
        });
        ControllerBlockEntity.menuOpener = (player, be) -> {
            GuiLayout layout = FacilityMenu.layoutOf(be);
            MiPlatform.get().openMenu(player,
                    new SimpleMenuProvider((id, inv, p) -> new FacilityMenu(id, inv, be.getBlockPos(), be, layout), title(be)),
                    buf -> {
                        buf.writeBlockPos(be.getBlockPos());
                        layout.write(buf);
                    });
        };
        io.github.muxue1230.mi.core.gui.GuiDevices.setOpener((player, be) -> {
            GuiLayout layout = DeviceMenu.layoutOf(be);
            var specs = ((io.github.muxue1230.mi.core.gui.GuiDevice) be).guiSlots();
            MiPlatform.get().openMenu(player,
                    new SimpleMenuProvider((id, inv, p) -> new DeviceMenu(id, inv, be.getBlockPos(), be, specs, layout),
                            be.getBlockState().getBlock().getName()),
                    buf -> DeviceMenu.writeOpen(buf, be, layout));
        });
    }

    static Component title(ControllerBlockEntity be) {
        if (be.hasCustomLabel()) return Component.literal(be.label());
        if (be.definitionId() != null) return Component.translatable(ControllerBlockEntity.structureNameKey(be.definitionId()));
        return be.getBlockState().getBlock().getName();
    }
}

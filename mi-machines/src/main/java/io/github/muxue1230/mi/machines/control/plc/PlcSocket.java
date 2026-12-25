package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcExpansionItem;
import io.github.muxue1230.mi.core.gui.GuiDevice.SlotSpec;
import io.github.muxue1230.mi.machines.MiItems;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Keep the first three/five indices stable for existing inventories and templates. */
public enum PlcSocket {
    ROM, LIB, S1, S2, CPU, BP, UPS, S3, S4, N1, N2, N3, N4, BIOS, X0, X1;

    private static final List<PlcSocket> PLC = List.of(ROM, S1, CPU, BP, UPS, S2, S3, S4, N1, N2, N3, N4, BIOS);
    private static final List<PlcSocket> HUB = List.of(ROM, LIB, S1, S2, CPU, BP, UPS, S3, S4, N1, N2, N3, N4, BIOS, X0, X1);
    public static final int MAX = HUB.size();

    public String key() { return "mi.plc.slot." + name().toLowerCase(Locale.ROOT); }

    public static List<PlcSocket> sockets(boolean central) { return central ? HUB : PLC; }

    public boolean needsBackplane(boolean central) {
        return switch (this) {
            case S2 -> !central;
            case S3, S4, N1, N2, N3, N4 -> true;
            default -> false;
        };
    }

    boolean accepts(ItemStack stack) {
        return switch (this) {
            case ROM, LIB -> stack.getItem() instanceof PlcRomItem && !PlcRomItem.bios(stack);
            case S1, S2, S3, S4 -> PlcHardware.ramOf(stack) != null;
            case N1, N2, N3, N4 -> stack.getItem() instanceof PlcNvramItem;
            case CPU -> PlcHardware.modelOf(stack) != null;
            case BP -> stack.is(MiItems.PLC_BACKPLANE.get());
            case UPS -> stack.getItem() instanceof PlcUpsItem;
            case X0, X1 -> stack.getItem() instanceof PlcExpansionItem;
            case BIOS -> stack.getItem() instanceof PlcRomItem && (PlcRomItem.bios(stack)
                    || !PlcRomItem.hasProgram(stack) && !PlcRomItem.rescue(stack));
        };
    }

    public static List<SlotSpec> positions(boolean central) {
        int split = central ? 7 : 5;
        var sockets = sockets(central);
        var result = new ArrayList<SlotSpec>();
        for (int i = 0; i < sockets.size(); i++) {
            int count = i < split ? split : sockets.size() - split;
            int col = i < split ? i : i - split;
            int x = 8 + 144 * col / (count - 1);
            result.add(new SlotSpec(i, x, i < split ? 23 : 51, true));
        }
        return List.copyOf(result);
    }
}

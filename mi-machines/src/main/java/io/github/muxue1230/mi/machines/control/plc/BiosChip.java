package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.codegen.NativeProgram;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/** B-socket transaction. The role label routes the physical chip, never authorises its payload. */
final class BiosChip {
    private BiosChip() {}

    static NativeProgram build(Hardware board, String source) {
        if (source == null || source.isBlank() || source.length() > ProgramText.MAX_LENGTH) {
            throw new IllegalArgumentException("BIOS_SOURCE");
        }
        var pkg = ProgramText.parse(source);
        if (!pkg.target().equals("bios")) throw new IllegalArgumentException("TARGET_MISMATCH bios");
        if (board.cpu() == null) throw new IllegalArgumentException("POST_01_NO_CPU");
        if (!pkg.binds().isEmpty() || !pkg.uses().isEmpty()) throw new IllegalArgumentException("BIOS_BOOT_LAYOUT");
        return PlcToolchain.compile(board.cpu(), pkg.sourceLanguage(), source, IoCatalog.offline(),
                Map.of(), key -> null, PlcHeaders.INSTANCE.files());
    }

    static BoardBios.Result reset(Hardware board, ItemStack socket, byte[] firmware, byte[] primary,
                                  ItemStack secondary, PlcExpansionCard first, PlcExpansionCard second, boolean traceFaults) {
        var spec = PlcHardware.romOf(socket);
        if (spec == null) throw new IllegalArgumentException("BIOS_SLOT_EMPTY");
        if (firmware.length == 0) throw new IllegalArgumentException("BIOS_INVALID_IMAGE");
        var recovery = PlcRomItem.rescue(secondary) ? PlcRomItem.readImage(secondary) : null;
        var library = recovery == null && PlcRomItem.hasProgram(secondary) && !PlcRomItem.legacy(secondary)
                ? PlcRomItem.readImage(secondary) : new byte[0];
        return BoardBios.reset(board, spec.capacity(), firmware, primary, library,
                new Bios.Options(f -> true, f -> true, recovery, first, second), PlcCpuProfiles.INSTANCE.machine(), traceFaults);
    }
}

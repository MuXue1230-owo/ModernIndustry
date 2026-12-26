package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.runtime.Binary;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/** Portable installation hint. Deliberately incapable of creating a chip or authorizing an operation. */
record PlcRequirements(boolean central, int risc, int cisc, int rom, int ram, int retain, String digest) {
    static final String KEY = "required_rom";

    static PlcRequirements describe(boolean central, byte[] image) {
        var fw = Mirm.read(image);
        var r = fw.text(Target.Isa.RISC);
        var c = fw.text(Target.Isa.CISC);
        return new PlcRequirements(central, r == null ? 0 : r.target().bits(), c == null ? 0 : c.target().bits(),
                image.length, fw.minRamBytes(), fw.retainBytes(), Binary.digest(image));
    }

    void write(CompoundTag dst) {
        var t = new CompoundTag();
        t.putBoolean("central", central);
        t.putInt("risc", risc);
        t.putInt("cisc", cisc);
        t.putInt("rom", rom);
        t.putInt("ram", ram);
        t.putInt("retain", retain);
        t.putString("digest", digest);
        dst.put(KEY, t);
    }

    private static boolean width(int n) {
        return n == 0 || n == 8 || n == 16 || n == 32;
    }

    static @Nullable PlcRequirements read(CompoundTag src) {
        if (!src.contains(KEY)) return null;
        var t = src.getCompound(KEY);
        var r = new PlcRequirements(t.getBoolean("central"), t.getInt("risc"), t.getInt("cisc"),
                t.getInt("rom"), t.getInt("ram"), t.getInt("retain"), t.getString("digest"));
        if (!width(r.risc) || !width(r.cisc) || (r.risc | r.cisc) == 0 || r.rom < 1 || r.rom > Mirm.MAX_BYTES
                || r.ram < 0 || r.ram > io.github.muxue1230.mi.plc.bus.MemoryLayout.MAX_RAM || r.retain < 0 || r.retain > 8192
                || !r.digest.matches("[a-f0-9]{64}")) return null;
        return r;
    }

    String hint() {
        return (risc == 0 ? "" : "RISC " + risc) + (risc != 0 && cisc != 0 ? " / " : "")
                + (cisc == 0 ? "" : "CISC " + cisc) + " · " + rom + " B · " + digest.substring(0, 8);
    }
}

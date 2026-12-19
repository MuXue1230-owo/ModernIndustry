package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Arrays;

/** Server-to-client scanout. Only pixels and the signal pin cross the wire.
 * This is never a controller save, program, configuration or block item component. */
public final class DisplayFrame {
    public static final DisplayFrame DARK = new DisplayFrame(new byte[0]);
    private final byte[] image;

    private DisplayFrame(byte[] image) { this.image = image; }

    public boolean connected() { return image.length != 0; }

    public boolean lit(int x, int y) {
        if (!connected() || x < 0 || x >= BiosDisplay.WIDTH || y < 0 || y >= BiosDisplay.HEIGHT) return false;
        return (image[y * (BiosDisplay.WIDTH / 8) + x / 8] & (1 << (x & 7))) != 0;
    }

    static DisplayFrame capture(BiosDisplay display) {
        return display == null || !display.active() ? DARK : new DisplayFrame(display.pixels());
    }

    boolean same(DisplayFrame other) { return this == other || Arrays.equals(image, other.image); }

    /** A new viewer receives the full frame. Deltas use absolute byte values, including zero erasures. */
    public CompoundTag packet(DisplayFrame previous) {
        var packet = new CompoundTag();
        packet.putBoolean("signal", connected());
        if (!connected()) return packet;
        if (previous != null && previous.connected()) {
            int changes = 0;
            for (int i = 0; i < image.length; i++) if (image[i] != previous.image[i]) changes++;
            if (changes * 4 + 16 < image.length) {
                int[] patch = new int[changes];
                for (int i = 0, j = 0; i < image.length; i++) {
                    if (image[i] != previous.image[i]) patch[j++] = (i << 8) | (image[i] & 255);
                }
                packet.putIntArray("patch", patch);
                return packet;
            }
        }
        packet.putByteArray("plane", image.clone());
        return packet;
    }

    public DisplayFrame receive(CompoundTag packet) {
        if (!packet.getBoolean("signal")) return DARK;
        if (packet.contains("patch", Tag.TAG_INT_ARRAY)) {
            int[] patch = packet.getIntArray("patch");
            if (!connected() || patch.length > BiosDisplay.BYTES / 4) return DARK;
            if (patch.length == 0) return this;
            byte[] pixels = image.clone();
            for (int change : patch) {
                int index = change >>> 8;
                if (index >= pixels.length) return DARK;
                pixels[index] = (byte) change;
            }
            return new DisplayFrame(pixels);
        }
        byte[] pixels = packet.getByteArray("plane");
        return pixels.length == BiosDisplay.BYTES ? new DisplayFrame(pixels.clone()) : DARK;
    }
}

package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Arrays;

/** Server-to-client scanout. Only pixels and the signal pin cross the wire.
 * This is never a controller save, program, configuration or block item component. */
public final class DisplayFrame {
    public static final DisplayFrame DARK = new DisplayFrame(new byte[0], false);
    private final byte[] image;

    private final boolean direct;

    private DisplayFrame(byte[] image, boolean direct) {
        this.image = image;
        this.direct = direct;
    }

    public boolean direct() { return direct; }

    public boolean connected() { return image.length != 0; }

    public boolean color() { return image.length == BiosDisplay.COLOR_BYTES; }

    /** NativeImage.setPixelRGBA on 1.21.1 accepts packed AABBGGRR. */
    public int abgr(int x, int y) {
        if (!color()) return lit(x, y) ? 0xffa2ff87 : 0xff10190b;
        if (x < 0 || x >= BiosDisplay.WIDTH || y < 0 || y >= BiosDisplay.HEIGHT) return 0xff000000;
        int i = (y * BiosDisplay.WIDTH + x) * 3;
        return 0xff000000 | (image[i + 1] & 255) << 16 | (image[i] & 255) << 8 | (image[i + 2] & 255);
    }

    public boolean lit(int x, int y) {
        if (color()) return (abgr(x, y) & 0xffffff) != 0;
        if (!connected() || x < 0 || x >= BiosDisplay.WIDTH || y < 0 || y >= BiosDisplay.HEIGHT) return false;
        return (image[y * (BiosDisplay.WIDTH / 8) + x / 8] & (1 << (x & 7))) != 0;
    }

    static DisplayFrame capture(BiosDisplay display) {
        return display == null || !display.active() ? DARK : new DisplayFrame(display.pixels(), display.direct());
    }

    boolean same(DisplayFrame other) { return this == other || direct == other.direct && Arrays.equals(image, other.image); }

    /** A new viewer receives the full frame. Deltas use absolute byte values, including zero erasures. */
    public CompoundTag packet(DisplayFrame previous) {
        var packet = new CompoundTag();
        packet.putBoolean("signal", connected());
        if (!connected()) return packet;
        if (color()) packet.putBoolean("gbr", true);
        else if (direct) packet.putBoolean("raw", true);
        if (previous != null && direct == previous.direct && image.length == previous.image.length) {
            int changes = 0;
            // Dense changes are cheaper as one raster with transport compression.
            for (int i = 0; i < image.length; i++) {
                if (image[i] != previous.image[i] && ++changes > 4096) break;
            }
            if (changes <= 4096) {
                int[] patch = new int[changes];
                for (int i = 0, j = 0; i < image.length; i++) {
                    if (image[i] != previous.image[i]) patch[j++] = (i << 8) | (image[i] & 255);
                }
                packet.putIntArray("patch", patch);
                return packet;
            }
        }
        if (color()) BinaryTags.put(packet, "plane", image, BiosDisplay.COLOR_BYTES);
        else packet.putByteArray("plane", image.clone());
        return packet;
    }

    public DisplayFrame receive(CompoundTag packet) {
        if (!packet.getBoolean("signal")) return DARK;
        boolean gbr = packet.getBoolean("gbr");
        boolean raw = gbr || packet.getBoolean("raw");
        if (packet.contains("patch", Tag.TAG_INT_ARRAY)) {
            int[] patch = packet.getIntArray("patch");
            if (!connected() || direct != raw || color() != gbr || patch.length > BiosDisplay.BYTES / 4) return DARK;
            if (patch.length == 0) return this;
            byte[] pixels = image.clone();
            for (int change : patch) {
                int index = change >>> 8;
                if (index >= pixels.length) return DARK;
                pixels[index] = (byte) change;
            }
            return new DisplayFrame(pixels, raw);
        }
        if (gbr) {
            try {
                byte[] pixels = BinaryTags.get(packet, "plane", BiosDisplay.COLOR_BYTES);
                return pixels.length == BiosDisplay.COLOR_BYTES ? new DisplayFrame(pixels, raw) : DARK;
            } catch (IllegalArgumentException malformed) {
                return DARK;
            }
        }
        byte[] pixels = packet.getByteArray("plane");
        return pixels.length == BiosDisplay.BYTES ? new DisplayFrame(pixels.clone(), raw) : DARK;
    }
}

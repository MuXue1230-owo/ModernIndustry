package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.ToDoubleFunction;

/** Integrated RISC I with soldered 16 KiB RAM and 16 KiB ROM. The rule editor is its only programmer. */
public final class BasicFirmware {
    private static final Hardware DEVICE = Hardware.minimum(CpuModel.RISC_1.hardware);
    private static final String ROM = "basic_image", EDITOR = "basic_source";
    private final byte[] image;
    private final PlcRuntime runtime;
    private final String fault;
    private final CompoundTag preserved;

    public static final BasicFirmware EMPTY = new BasicFirmware(new byte[0], "", null);

    private BasicFirmware(byte[] image, String fault, CompoundTag preserved) {
        this.image = image;
        this.fault = fault;
        this.preserved = preserved;
        runtime = image.length == 0 ? null : PlcRuntime.boot(DEVICE, false, PlcCpuProfiles.INSTANCE.machine(),
                image, null, "", null);
    }

    public static BasicFirmware compile(String source) {
        if (source == null || source.length() > ProgramText.MAX_LENGTH) throw new IllegalArgumentException("SOURCE_LENGTH");
        var pkg = ProgramText.parse(source);
        if (!pkg.target().isBlank() && !pkg.target().equalsIgnoreCase("basic"))
            throw new IllegalArgumentException("TARGET_MISMATCH");
        if (source.isBlank()) return EMPTY;
        byte[] image = PlcToolchain.compile(DEVICE.cpu(), SourceLanguage.BASIC, source).image();
        return new BasicFirmware(image, "", null);
    }

    public static int budget() {
        return PlcCpuProfiles.INSTANCE.machine().select(DEVICE.cpu()).profile().budget(false);
    }

    public byte[] image() { return image.clone(); }
    public int bytes() { return image.length; }
    public int cycles() { return runtime == null ? 0 : runtime.lastUsed(); }
    public String fault() { return fault; }
    public boolean ready() { return runtime != null; }

    /** The CPU sees one frozen sensor table. Output writes are restricted to BASIC actions by the host. */
    public List<String> scan(long tick, ToDoubleFunction<String> sample, BiPredicate<String, Double> write) {
        if (runtime == null) return List.of();
        var input = new LinkedHashMap<String, Double>();
        for (var io : runtime.points()) {
            if (io.output() || io.validity()) continue;
            double value = sample.applyAsDouble(io.name());
            if (Double.isFinite(value)) input.put(io.name(), value);
        }
        var result = runtime.scan(tick, input, PlcCpuProfiles.INSTANCE.machine(), 0, List.of());
        if (!result.success()) throw new IllegalStateException(result.fault().code().name());
        var missing = new LinkedHashSet<>(result.missing());
        result.outputs().forEach((key, value) -> {
            if (!write.test(key, value)) missing.add(key);
        });
        return List.copyOf(missing);
    }

    public void save(CompoundTag tag, String source) {
        if (preserved != null) {
            tag.merge(preserved);
            return;
        }
        BinaryTags.put(tag, ROM, image, DEVICE.romBytes());
        BinaryTags.put(tag, EDITOR, source.isEmpty() ? new byte[0] : ProgramText.compressSource(source),
                ProgramText.MAX_UNCOMPRESSED_BYTES);
    }

    public record Loaded(BasicFirmware firmware, String source) {}

    /** Old saves keep their rules for an explicit rebuild. A damaged chip cannot turn into a text program. */
    public static Loaded load(CompoundTag tag) {
        boolean legacy = !tag.contains(ROM) && !tag.contains(EDITOR) && LongTextNbt.contains(tag, "program");
        String source = "";
        try {
            if (legacy) source = LongTextNbt.read(tag, "program");
            else if (tag.contains(EDITOR)) source = ProgramText.decompressSource(
                    BinaryTags.get(tag, EDITOR, ProgramText.MAX_UNCOMPRESSED_BYTES));
        } catch (IllegalArgumentException ignored) {
            // A damaged attachment must not alter program execution.
        }
        if (source.length() > ProgramText.MAX_LENGTH) source = "";
        if (!tag.contains(ROM) && source.isEmpty() && !tag.contains(EDITOR)) return new Loaded(EMPTY, "");
        if (tag.contains(ROM)) {
            try {
                return new Loaded(new BasicFirmware(BinaryTags.get(tag, ROM, DEVICE.romBytes()), "", null), source);
            } catch (RuntimeException ignored) {
                // Preserve the original bytes unchanged until the player explicitly rebuilds.
            }
        }
        var raw = new CompoundTag();
        for (String key : List.of(ROM, EDITOR, "program", "program_chunks")) {
            if (tag.contains(key)) raw.put(key, tag.get(key).copy());
        }
        return new Loaded(new BasicFirmware(new byte[0], legacy ? "LEGACY_ROM" : "INVALID_FORMAT", raw), source);
    }
}

package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.risc.RiscForm;
import io.github.muxue1230.mi.plc.risc.RiscWord;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.image.Firmware.NEED_FPU;
import static io.github.muxue1230.mi.plc.link.ObjectFile.Segment.*;

/** 先确定所有物理段和符号地址，后打补丁。所有写入发生在本次链接私有的段副本中。 */
public final class Linker {
    private record Symbol(int address, boolean executable) {}
    private record Unit(ObjectFile object, int[] offsets, Map<String, Symbol> locals) {
        int offset(ObjectFile.Segment segment) { return offsets[segment.ordinal()]; }
    }

    private final Target target;
    private final LinkScript script;
    private final List<Unit> units = new ArrayList<>();
    private final int[] sizes = new int[ObjectFile.Segment.values().length];
    private final int[] bases = new int[sizes.length];
    private final Map<String, Symbol> globals = new HashMap<>();
    private final Map<String, Integer> exports = new LinkedHashMap<>();
    private final List<LinkedProgram.Location> lines = new ArrayList<>();
    private int stackBottom;
    private int minRam;

    private Linker(List<ObjectFile> objects, LinkScript script) {
        if (objects.isEmpty()) throw new BuildException("link.no_objects");
        var first = objects.getFirst().target();
        this.target = new Target(first.isa(), first.bits(), objects.stream().anyMatch(o -> o.target().fpu()));
        this.script = script;
        for (var obj : objects) {
            if (obj.target().isa() != target.isa()) throw new BuildException("link.cross_isa", obj.source());
            if (obj.target().bits() != target.bits()) throw new BuildException("link.wrong_width", obj.source());
            int[] offsets = new int[sizes.length];
            for (var seg : ObjectFile.Segment.values()) {
                int i = seg.ordinal();
                int start = seg == TEXT || obj.size(seg) == 0 ? sizes[i] : align4(sizes[i]);
                offsets[i] = start;
                sizes[i] = start + obj.size(seg);
                int limit = switch (seg) {
                    case TEXT, RODATA -> Mirm.MAX_BYTES;
                    case DATA, BSS -> ObjectFile.MAX_RAM;
                    case RETAIN -> NVRAM.size();
                };
                if (sizes[i] > limit) throw new BuildException("link.segment_too_large", seg.name());
            }
            units.add(new Unit(obj, offsets, new HashMap<>()));
        }
        layout();
    }

    public static LinkedProgram link(List<ObjectFile> objects) { return link(objects, "main", LinkScript.standard()); }

    public static LinkedProgram link(List<ObjectFile> objects, String entry, LinkScript script) {
        return new Linker(objects, script).finish(entry);
    }

    public record MaskCode(byte[] code, Map<String, Integer> exports) {
        public MaskCode {
            code = code.clone();
            exports = Map.copyOf(exports);
        }
        @Override public byte[] code() { return code.clone(); }
    }

    /** 只给内置 RISC 例程使用。用户 MIRM 仍须位于可安装的用户 ROM。 */
    public static MaskCode linkMask(ObjectFile module, String entry) {
        if (module.target().isa() != Target.Isa.RISC || module.target().fpu()
                || module.size(TEXT) > MASK_ROM.size() || module.size(RODATA) != 0 || module.size(DATA) != 0
                || module.size(BSS) != 0 || module.size(RETAIN) != 0) {
            throw new BuildException("link.invalid_mask", module.source());
        }
        var script = new LinkScript(MASK_ROM.base, 0, 0, 0, 0, 0, 0, Map.of(), List.of());
        var linker = new Linker(List.of(module), script);
        linker.defineSymbols(entry);
        byte[] code = module.text();
        for (var r : module.relocations()) linker.apply(code, linker.units.getFirst(), r);
        linker.verifyBranches(code);
        return new MaskCode(code, linker.exports);
    }

    private static int align4(int n) { return (n + 3) & ~3; }
    private int base(ObjectFile.Segment segment) { return bases[segment.ordinal()]; }
    private int size(ObjectFile.Segment segment) { return sizes[segment.ordinal()]; }

    private void layout() {
        if (size(TEXT) == 0) throw new BuildException("link.empty_text");
        int text = script.text() != 0 ? script.text() : size(TEXT) <= USER_ROM.size() ? USER_ROM.base : EXT_ROM.base;
        int ro = script.rodata() != 0 ? script.rodata() : align4(text + size(TEXT));
        if (script.rodata() == 0 && text < USER_ROM.end && ro + size(RODATA) > USER_ROM.end) ro = EXT_ROM.base;
        int stackBytes = Math.ceilDiv(script.stackBytes(), target.stackBytes()) * target.stackBytes();
        int lowEnd = LOW_RAM.end - stackBytes;
        int data = script.data() != 0 ? script.data() :
                size(DATA) <= lowEnd - LOW_RAM.base ? LOW_RAM.base : EXT_RAM.base;
        int bss = script.bss() != 0 ? script.bss() : align4(data + size(DATA));
        if (script.bss() == 0 && data < LOW_RAM.end && bss + size(BSS) > lowEnd) bss = EXT_RAM.base;
        bases[TEXT.ordinal()] = text;
        bases[RODATA.ordinal()] = ro;
        bases[DATA.ordinal()] = data;
        bases[BSS.ordinal()] = bss;
        bases[RETAIN.ordinal()] = script.retain() == 0 ? NVRAM.base : script.retain();
        stackBottom = LOW_RAM.base;
        int highBytes = 0;
        for (ObjectFile.Segment seg : ObjectFile.Segment.values()) {
            if (size(seg) == 0) continue;
            int end = base(seg) + size(seg);
            if (end - 1 > target.addressLimit()) throw new BuildException("link.unreachable", seg.name());
            if (seg == DATA || seg == BSS) {
                if (LOW_RAM.contains(base(seg), size(seg))) stackBottom = Math.max(stackBottom, end);
                else if (EXT_RAM.contains(base(seg), size(seg))) highBytes = Math.max(highBytes, end - EXT_RAM.base);
                else throw new BuildException("link.ram_range", seg.name());
            }
        }
        stackBottom = Math.ceilDiv(stackBottom, target.stackBytes()) * target.stackBytes();
        if (stackBottom > lowEnd) throw new BuildException("link.stack_overlap");
        minRam = highBytes > 0 ? LOW_RAM.size() + highBytes : stackBottom - LOW_RAM.base + stackBytes;
    }

    private void defineSymbols(String entry) {
        script.absolute().forEach((name, address) -> globals.put(name, new Symbol(address, systemCode(address))));
        for (var unit : units) {
            for (var s : unit.object.symbols()) {
                int address = base(s.segment()) + unit.offset(s.segment()) + s.offset();
                var symbol = new Symbol(address, s.segment() == TEXT);
                unit.locals.put(s.name(), symbol);
                if (s.global()) {
                    if (globals.putIfAbsent(s.name(), symbol) != null) {
                        throw unit.object.error(s.offset(), "link.duplicate_symbol", s.name());
                    }
                    exports.put(s.name(), address);
                }
            }
        }
        Symbol start = globals.get(entry);
        if (start == null || !start.executable || start.address != base(TEXT)) {
            throw new BuildException("link.invalid_entry", entry);
        }
    }

    private static boolean systemCode(long a) { return a >= BIOS.base && a < MASK_ROM.end; }

    private LinkedProgram finish(String entry) {
        defineSymbols(entry);
        byte[] code = new byte[size(TEXT)], ro = new byte[size(RODATA)];
        byte[] data = new byte[size(DATA)], retain = new byte[size(RETAIN)];
        for (var unit : units) {
            var obj = unit.object;
            copy(obj.text(), code, unit.offset(TEXT));
            copy(obj.rodata(), ro, unit.offset(RODATA));
            copy(obj.data(), data, unit.offset(DATA));
            copy(obj.retain(), retain, unit.offset(RETAIN));
            for (var r : obj.relocations()) apply(code, unit, r);
            int start = base(TEXT) + unit.offset(TEXT);
            for (int i = 0; i < obj.lines().size(); i++) {
                var line = obj.lines().get(i);
                int end = i + 1 < obj.lines().size() ? obj.lines().get(i + 1).offset() : obj.size(TEXT);
                lines.add(new LinkedProgram.Location(start + line.offset(), start + end, obj.source(), line));
            }
        }
        verifyBranches(code);
        var sections = new ArrayList<Section>();
        sections.add(Section.text(target, base(TEXT), code));
        if (ro.length != 0) sections.add(Section.data(Section.Type.RODATA, base(RODATA), ro));
        if (data.length != 0) sections.add(Section.data(Section.Type.DATA_INIT, base(DATA), data));
        if (size(BSS) != 0) sections.add(Section.bss(base(BSS), size(BSS)));
        if (retain.length != 0) sections.add(Section.data(Section.Type.RETAIN_INIT, base(RETAIN), retain));
        sections.addAll(script.metadata());
        Firmware firmware = Firmware.of(script.flags(), minRam, sections);
        Mirm.write(firmware);
        return new LinkedProgram(target, firmware, exports, lines, stackBottom);
    }

    private static void copy(byte[] src, byte[] dest, int offset) {
        System.arraycopy(src, 0, dest, offset, src.length);
    }

    private void apply(byte[] code, Unit unit, Relocation r) {
        var obj = unit.object;
        Symbol symbol = unit.locals.getOrDefault(r.symbol(), globals.get(r.symbol()));
        if (symbol == null) throw obj.error(r.offset(), "link.undefined_symbol", r.symbol());
        if (r.kind().relative() && !symbol.executable) throw obj.error(r.offset(), "link.data_branch", r.symbol());
        long value = (long) symbol.address + r.addend();
        if (value < 0 || value > target.addressLimit()) throw obj.error(r.offset(), "link.unreachable", r.symbol());
        int pos = unit.offset(TEXT) + r.offset();
        int pc = base(TEXT) + pos;
        if (r.kind().isa == Target.Isa.RISC) {
            var bytes = ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN);
            int patch;
            if (r.kind() == Relocation.Kind.R_BRANCH22) {
                long delta = value - (pc + 4L);
                if ((delta & 3) != 0 || delta < -8388608 || delta > 8388604) {
                    throw obj.error(r.offset(), "link.relative_overflow", r.symbol());
                }
                patch = (int) (delta >> 2) & 0x3fffff;
            } else {
                int shift = r.kind() == Relocation.Kind.R_HI16 ? 16 : 0;
                patch = ((int) (value >> shift) & 0xffff) << 2;
            }
            bytes.putInt(pos, bytes.getInt(pos) | patch);
        } else {
            int n = r.kind().bytes;
            if (r.kind().relative()) {
                value -= pc + n;
                long limit = 1L << (8 * n - 1);
                if (value < -limit || value >= limit) {
                    throw obj.error(r.offset(), "link.relative_overflow", r.symbol());
                }
            } else if (value >= (1L << (8 * n))) {
                throw obj.error(r.offset(), "link.absolute_overflow", r.symbol());
            }
            for (int i = 0; i < n; i++) code[pos + i] = (byte) (value >>> (i * 8));
        }
    }

    /** 数字位移和符号位移都必须落在可执行指令边界。间接跳转在实际执行时检查。 */
    private void verifyBranches(byte[] code) {
        var starts = new BitSet(code.length);
        var jumps = new LinkedHashMap<Integer, Long>();
        for (int i = 0; i < code.length;) {
            int pc = base(TEXT) + i;
            starts.set(i);
            if (target.isa() == Target.Isa.RISC) {
                var word = RiscWord.decode(code, i);
                if (word.op().form == RiscForm.RELATIVE) jumps.put(i, word.branchAddress(pc));
                i += 4;
            } else {
                var insn = CiscInstruction.decode(target, code, i);
                if (insn.op().form().relative()) jumps.put(i, insn.branchAddress(pc));
                i += insn.length();
            }
        }
        jumps.forEach((offset, destination) -> {
            long index = destination - base(TEXT);
            if (index >= 0 && index < code.length && starts.get((int) index)) return;
            if (base(TEXT) != MASK_ROM.base && systemCode(destination)) return;
            for (var unit : units) {
                int local = offset - unit.offset(TEXT);
                if (local >= 0 && local < unit.object.size(TEXT)) {
                    throw unit.object.error(local, "link.invalid_branch", Long.toString(destination));
                }
            }
            throw new AssertionError();
        });
    }

    public record Fat(LinkedProgram risc, LinkedProgram cisc, Firmware firmware) {
        public byte[] image() { return Mirm.write(firmware); }
    }

    public static Fat linkFat(List<ObjectFile> risc, List<ObjectFile> cisc, String entry, LinkScript script) {
        var r = new Linker(risc, script);
        var c = new Linker(cisc, script);
        if (r.target.isa() != Target.Isa.RISC || c.target.isa() != Target.Isa.CISC) {
            throw new BuildException("link.cross_isa");
        }
        if (script.rodata() == 0 && (r.size(RODATA) != 0 || c.size(RODATA) != 0)) {
            int shared = Math.max(r.base(RODATA), c.base(RODATA));
            if (r.base(RODATA) != shared) r = new Linker(risc, script.withRodata(shared));
            if (c.base(RODATA) != shared) c = new Linker(cisc, script.withRodata(shared));
        }
        return pack(r.finish(entry), c.finish(entry));
    }

    public static Fat pack(LinkedProgram risc, LinkedProgram cisc) {
        var r = risc.firmware();
        var c = cisc.firmware();
        if (r.arch() != 1 || c.arch() != 2) throw new BuildException("link.cross_isa");
        var sharedR = shared(r);
        var sharedC = shared(c);
        if (!sharedR.equals(sharedC) || ((r.flags() ^ c.flags()) & ~(NEED_FPU | Firmware.PROBES)) != 0) {
            throw new BuildException("link.fat_layout_mismatch");
        }
        var sections = new ArrayList<Section>();
        sections.add(r.text(Target.Isa.RISC));
        sections.add(c.text(Target.Isa.CISC));
        sections.addAll(sharedR);
        for (var single : List.of(r, c)) {
            single.sections().stream().filter(s -> s.type() == Section.Type.DEBUG_PROBES).forEach(sections::add);
        }
        Firmware fat = Firmware.of((r.flags() | c.flags()) & ~NEED_FPU,
                Math.max(r.minRamBytes(), c.minRamBytes()), sections);
        Mirm.write(fat);
        return new Fat(risc, cisc, fat);
    }

    private static List<Section> shared(Firmware fw) {
        return fw.sections().stream().filter(s -> !s.type().text() && s.type() != Section.Type.DEBUG_PROBES).toList();
    }
}

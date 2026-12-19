package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscForm;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.risc.RiscForm;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.risc.RiscWord;

import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;

/** 首版目标对象。所有偏移均相对所在段，链接前未解析的字段保持为零。 */
public record ObjectFile(Target target, String source, byte[] text, byte[] rodata, byte[] data, int bss,
                         byte[] retain, List<Symbol> symbols, List<Relocation> relocations, List<Line> lines) {
    public enum Segment { TEXT, RODATA, DATA, BSS, RETAIN }

    public record Symbol(String name, Segment segment, int offset, boolean global) {
        public Symbol {
            Objects.requireNonNull(segment);
            if (!Relocation.validName(name) || offset < 0) throw new IllegalArgumentException("Invalid symbol " + name);
        }
    }

    /** 同一源行展开多条指令时共用一个起始偏移，行列从 1 开始。 */
    public record Line(int offset, int number, int column, int endColumn) {
        public Line {
            if (offset < 0 || number < 1 || column < 1 || endColumn < column) {
                throw new IllegalArgumentException("Invalid line range");
            }
        }
    }

    public static final int MAX_ROWS = 262144;
    public static final int MAX_RAM = Region.LOW_RAM.size() + Region.EXT_RAM.size();

    public ObjectFile {
        Objects.requireNonNull(target);
        Objects.requireNonNull(source);
        if (text.length > Mirm.MAX_BYTES || rodata.length > Mirm.MAX_BYTES || data.length > MAX_RAM
                || bss < 0 || bss > MAX_RAM - data.length || retain.length > Region.NVRAM.size()
                || symbols.size() > MAX_ROWS || relocations.size() > MAX_ROWS || lines.size() > MAX_ROWS) {
            throw new IllegalArgumentException("Object size limit");
        }
        text = text.clone();
        rodata = rodata.clone();
        data = data.clone();
        retain = retain.clone();
        symbols = List.copyOf(symbols);
        relocations = List.copyOf(relocations);
        lines = List.copyOf(lines);
        var starts = validateCode(target, text, relocations);
        var names = new HashSet<String>();
        for (Symbol s : symbols) {
            int limit = switch (s.segment) {
                case TEXT -> text.length;
                case RODATA -> rodata.length;
                case DATA -> data.length;
                case BSS -> bss;
                case RETAIN -> retain.length;
            };
            if (!names.add(s.name) || s.offset > limit || s.segment == Segment.TEXT && !starts.get(s.offset)) {
                throw new IllegalArgumentException("Invalid or duplicate symbol " + s.name);
            }
        }
        int previous = -1;
        for (Line line : lines) {
            if (line.offset <= previous || line.offset >= text.length || !starts.get(line.offset)) {
                throw new IllegalArgumentException("Invalid line offset " + line.offset);
            }
            previous = line.offset;
        }
    }

    @Override public byte[] text() { return text.clone(); }
    @Override public byte[] rodata() { return rodata.clone(); }
    @Override public byte[] data() { return data.clone(); }
    @Override public byte[] retain() { return retain.clone(); }

    public int size(Segment segment) {
        return switch (segment) {
            case TEXT -> text.length;
            case RODATA -> rodata.length;
            case DATA -> data.length;
            case BSS -> bss;
            case RETAIN -> retain.length;
        };
    }

    public BuildException error(int offset, String code, String... args) {
        int lo = 0, hi = lines.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).offset() <= offset) lo = mid + 1;
            else hi = mid;
        }
        if (lo == 0) return new BuildException(code, source, 0, 0, 0, args);
        Line line = lines.get(lo - 1);
        return new BuildException(code, source, line.number, line.column, line.endColumn, args);
    }

    /** 仅允许在真实指令的对应操作数上重定位，禁止修改操作码、保留位或半个指令。 */
    private static BitSet validateCode(Target t, byte[] text, List<Relocation> relocations) {
        var pending = new HashMap<Integer, Relocation.Kind>();
        for (var r : relocations) {
            if (r.kind().isa != t.isa() || r.offset() > text.length - r.kind().bytes
                    || pending.put(r.offset(), r.kind()) != null) {
                throw new IllegalArgumentException("Invalid relocation " + r);
            }
        }
        var starts = new BitSet(text.length + 1);
        for (int pc = 0; pc < text.length;) {
            starts.set(pc);
            if (t.isa() == Target.Isa.RISC) {
                var insn = RiscWord.decode(text, pc);
                if (insn.op().needsFpu() && !t.fpu()) throw new IllegalArgumentException("Missing RISC FPU");
                if (insn.op().form == RiscForm.RELATIVE && insn.immediate() == 0) pending.remove(pc, R_BRANCH22);
                if (insn.op() == RiscOp.MOVW && insn.immediate() == 0) pending.remove(pc, R_LO16);
                if (insn.op() == RiscOp.MOVT && insn.immediate() == 0) pending.remove(pc, R_HI16);
                pc += 4;
            } else {
                var insn = CiscInstruction.decode(t, text, pc);
                if (insn.op().needsFpu() && !t.fpu()) throw new IllegalArgumentException("Missing CISC FPU");
                var form = insn.op().form();
                int end = pc + insn.length(), bytes = form.immediateBytes(t.bits());
                if (form.relative() && insn.immediate() == 0) pending.remove(end - bytes, bytes == 1 ? C_REL8 : C_REL16);
                if (insn.absolute() && insn.displacement() == 0) {
                    var kind = t.bits() == 32 ? C_ABS24 : C_ABS16;
                    pending.remove(end - bytes - kind.bytes, kind);
                }
                if ((form == CiscForm.IW || form == CiscForm.AW) && bytes > 1 && insn.immediate() == 0) {
                    pending.remove(end - bytes, bytes == 2 ? C_IMM16 : C_IMM32);
                }
                pc = end;
            }
        }
        if (!pending.isEmpty()) throw new IllegalArgumentException("Relocation does not match instruction");
        starts.set(text.length);
        return starts;
    }
}

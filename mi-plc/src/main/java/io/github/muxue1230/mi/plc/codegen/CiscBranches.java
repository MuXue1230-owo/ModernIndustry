package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.cisc.CiscForm;
import io.github.muxue1230.mi.plc.link.ObjectFile;

import java.util.HashMap;

/** Shorten only compiler-emitted local branches. Keep source line numbers and the
 * hand assembler's long-by-default relocations. Shrinking other branches in the
 * interval can only reduce the absolute displacement. */
final class CiscBranches {
    private CiscBranches() {}

    static String shorten(String source, ObjectFile object) {
        if (object.relocations().isEmpty()) return source;
        var labels = new HashMap<String, Integer>();
        for (var s : object.symbols()) if (s.segment() == ObjectFile.Segment.TEXT) labels.put(s.name(), s.offset());
        var code = object.text();
        var rows = source.split("\n", -1);
        boolean changed = false;
        for (var line : object.lines()) {
            int i = line.number() - 1;
            String row = rows[i];
            if (!row.startsWith("J")) continue;
            var ins = CiscInstruction.decode(object.target(), code, line.offset());
            if (ins.op().form() != CiscForm.REL16 || !(ins.op().conditionalJump() || ins.op().code() == 0xc7)) continue;
            int space = row.indexOf(' ');
            if (space < 0 || row.indexOf('.') >= 0) continue;
            Integer to = labels.get(row.substring(space + 1));
            if (to == null) continue;
            // Forward targets move with the end of this instruction; backward targets stay put.
            int distance = to - line.offset() - (to > line.offset() ? ins.length() : 2);
            if (distance < Byte.MIN_VALUE || distance > Byte.MAX_VALUE) continue;
            rows[i] = row.substring(0, space) + ".S" + row.substring(space);
            changed = true;
        }
        return changed ? String.join("\n", rows) : source;
    }
}

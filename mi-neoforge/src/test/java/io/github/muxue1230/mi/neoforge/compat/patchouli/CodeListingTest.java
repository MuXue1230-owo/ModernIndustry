package io.github.muxue1230.mi.neoforge.compat.patchouli;

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class CodeListingTest {
    private static String text(CodeListing.Row row) {
        return row.spans().stream().map(CodeListing.Span::text).collect(Collectors.joining());
    }

    @Test
    void bodyAndFullFileShareLineNumbersAndClipboardSource() {
        String file = "#!MI-PLC 2\r\n#@language c\r\n#@name 排水联锁\r\n\r\n#include <miplcstd.h>\r\n"
                + "void scan(void) {\r\n\tint n = 5 % 3; // $(br)\r\n}\r\n";
        var code = new CodeListing(file, "c");
        var body = code.rows(false, 145, String::length);
        assertEquals(5, body.getFirst().line());
        assertEquals("#include <miplcstd.h>", text(body.getFirst()));
        assertEquals("    int n = 5 % 3; // $(br)", text(body.get(2)));
        assertEquals(8, code.rows(true, 145, String::length).size());
        assertEquals(file, code.source());
    }

    @Test
    void stFunctionsAndQuotedTextRetainTokenBoundaries() {
        String line = "FUNCTION Tag : STRING[8]";
        String literal = "'it''s // 水泵'";
        var code = new CodeListing(line + "\nRETURN " + literal + ";", "st");
        var rows = code.rows(false, 145, String::length);
        assertEquals(line, text(rows.getFirst()));
        assertEquals(new CodeListing.Span("FUNCTION", CodeListing.KEYWORD), rows.getFirst().spans().getFirst());
        assertTrue(rows.get(1).spans().contains(new CodeListing.Span(literal, CodeListing.VALUE)));
        assertEquals("RETURN " + literal + ";", text(rows.get(1)));
    }

    @Test
    void wrapAtTokenBoundariesBeforeDividingLongLiteralByCodePoint() {
        var code = new CodeListing("a := rig.FLOODED\n\n\"水泵🟢水泵🟢水泵\"", "st");
        var rows = code.rows(false, 11, String::length);
        assertEquals(1, rows.get(0).line());
        assertEquals("rig.FLOODED", text(rows.get(1)));
        assertEquals(0, rows.get(1).line());
        assertEquals("", text(rows.get(2)));
        assertEquals(2, rows.get(2).line());
        assertEquals(3, rows.get(3).line());
        assertEquals("\"水泵🟢水泵🟢水泵\"", text(rows.get(3)) + text(rows.get(4)));
        for (var row : rows) {
            assertTrue(text(row).length() <= 11);
            assertTrue(text(row).codePoints().noneMatch(c -> c >= 0xD800 && c <= 0xDFFF));
        }
    }

    @Test
    void assemblyImmediateIsNotAComment() {
        var code = new CodeListing("    MOV R1, #57344\n    HLT", "risc_asm");
        var rows = code.rows(false, 145, String::length);
        assertEquals(CodeListing.VALUE, rows.getFirst().spans().getLast().color());
        assertEquals(CodeListing.KEYWORD, rows.getLast().spans().getLast().color());
        assertFalse(code.hasHeader());
    }
}

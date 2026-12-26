package io.github.muxue1230.mi.neoforge.compat.patchouli;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/** Visual rows are a view of a listing. Copy always uses the original, unwrapped text. */
record CodeListing(String source, String language) {
    static final int INK = 0xFF302932, KEYWORD = 0xFF69397C, POINT = 0xFF006465,
            VALUE = 0xFF973917, NOTE = 0xFF57623E;
    record Span(String text, int color) {}
    record Row(int line, List<Span> spans) {} // zero marks a wrapped line

    private static final Pattern TOKEN = Pattern.compile(
            "//.*|#(?:!|@|include\\b).*|#(?![0-9+-]).*|\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^']++|'')*+'|[\\p{L}_][\\p{L}_0-9.]*"
            + "|#?[0-9]+(?:\\.[0-9]+)?(?:ms|s|m)?|\\s+|:=|->|<>|[<>!=]=|&&|\\|\\||.");
    private static final Set<String> KEYWORDS = Set.of(
            "VOID", "BOOL", "INT", "REAL", "FLOAT", "STATIC", "RETURN", "TRUE", "FALSE", "VAR",
            "STRING", "FUNCTION", "FUNCTION_BLOCK", "END_FUNCTION", "END_FUNCTION_BLOCK",
            "VAR_INPUT", "VAR_OUTPUT", "VAR_TEMP", "TASK", "END_TASK",
            "LEN", "FIND", "CONCAT", "LEFT", "RIGHT", "MID", "CHR", "CODE_AT",
            "RETAIN", "END_VAR", "SCAN", "IF", "THEN", "ELSIF", "ELSE", "END_IF", "AND", "OR", "XOR", "NOT",
            "CASE", "OF", "END_CASE", "FOR", "TO", "BY", "DO", "END_FOR", "WHILE", "END_WHILE",
            "REPEAT", "UNTIL", "END_REPEAT", "EXIT",
            "START", "STOP", "SIGNAL", "VALVE", "REPLACE", "CALL", "STEP", "INITIAL", "TRANS",
            "TON", "TOF", "TP", "CTU", "CTD", "CTUD", "R_TRIG", "F_TRIG", "SR", "RS", "PID", "ALARM", "RAMP", "AVG", "SCALE",
            "STRUCT", "UNION", "ENUM", "TYPEDEF", "CONST", "VOLATILE", "INLINE", "SWITCH", "BREAK", "CONTINUE", "DEFAULT",
            "UINT8_T", "INT8_T", "UINT16_T", "INT16_T", "UINT32_T", "INT32_T", "SIZE_T",
            "MOV", "MOV.S", "MOVW", "MOVW.NE", "MOVT", "MVN", "ADD", "ADC", "SUB", "SBC", "ADDA", "SUBA",
            "ORR", "EOR", "BIC", "CMP", "CMN", "TST", "TEQ", "MUL", "SDIV", "UDIV",
            "LSL", "LSR", "ASR", "ROR", "SHL", "SHR", "SAR",
            "LDR", "LDRB", "LDRSB", "LDRH", "LDRSH", "STR", "STRB", "STRH",
            "B", "BL", "BEQ", "BNE", "BGE", "BLT", "BGT", "BLE", "RET", "PUSH", "POP",
            "SVC", "IRET", "TRAP", "WFI", "HLT", "PROBE",
            "FADD", "FSUB", "FMUL", "FDIV", "FSQRT", "FCMP", "I2F", "F2I", "FROUND",
            "JMP", "JE", "JNE", "JZ", "JNZ", "JL", "JLE", "JG", "JGE", "JB", "JAE", "LOOP",
            "INC", "DEC", "LEA", "XCHG", "RDCR", "WRCR", "SETCC", "JR", "JNR", "REP",
            "RLO.LD", "RLO.LDN", "RLO.AND", "RLO.ANDN", "RLO.OR", "RLO.ORN", "RLO.ST", "RLO.SET", "RLO.RST", "RLO.PUSH", "RLO.POP",
            "ARR_SUM", "ARR_FIND", "ARR_COPY", "MMIO.R32", "MMIO.W32",
            "如果", "则", "启动", "停止", "否则", "并且", "或者", "更换");

    String title() {
        return switch (language) {
            case "ladder" -> "LD";
            case "risc_asm" -> "RISC ASM";
            case "risc_3_asm" -> "RISC III";
            case "cisc_asm" -> "CISC ASM";
            case "cisc_2_asm" -> "CISC II";
            case "cisc_3_asm" -> "CISC III";
            case "io" -> "I/O";
            default -> language.toUpperCase(Locale.ROOT);
        };
    }

    boolean hasHeader() {
        return source.startsWith("#!MI-PLC ");
    }

    private int color(String token) {
        if (token.startsWith("#include")) return KEYWORD;
        if (token.startsWith("//") || token.startsWith("#@") || token.startsWith("#!")) return NOTE;
        if (token.startsWith("#") && !language.endsWith("_asm")) return NOTE;
        if (token.startsWith("\"") || token.startsWith("'") || token.startsWith("#") || Character.isDigit(token.charAt(0))) return VALUE;
        if (KEYWORDS.contains(token.toUpperCase(Locale.ROOT)) || token.startsWith("mi_")) return KEYWORD;
        if (token.contains(".") || token.equals(":=") || token.equals("->")) return POINT;
        return INK;
    }

    List<Row> rows(boolean showHeader, int width, ToIntFunction<String> measure) {
        List<Row> rows = new ArrayList<>();
        String[] lines = source.split("\\R");
        int first = 0;
        if (hasHeader() && !showHeader) {
            while (first < lines.length && (lines[first].startsWith("#!") || lines[first].startsWith("#@")
                    || lines[first].isBlank())) first++;
        }
        for (int i = first; i < lines.length; i++) {
            int number = i + 1;
            var spans = new ArrayList<Span>();
            var matcher = TOKEN.matcher(lines[i].replace("\t", "    "));
            int used = 0;
            while (matcher.find()) {
                String token = matcher.group();
                int color = color(token);
                if (used > 0 && used + measure.applyAsInt(token) > width) {
                    rows.add(new Row(number, spans));
                    number = 0;
                    spans = new ArrayList<>();
                    used = 0;
                    if (token.isBlank()) continue;
                }
                // Unusually long identifiers, literals and comments can exceed the whole page.
                int start = 0;
                for (int at = 0; at < token.length();) {
                    int end = token.offsetByCodePoints(at, 1);
                    int advance = measure.applyAsInt(token.substring(at, end));
                    if (used + advance > width && at > start) {
                        spans.add(new Span(token.substring(start, at), color));
                        rows.add(new Row(number, spans));
                        number = 0;
                        spans = new ArrayList<>();
                        used = 0;
                        start = at;
                    }
                    used += advance;
                    at = end;
                }
                spans.add(new Span(token.substring(start), color));
            }
            rows.add(new Row(number, spans));
        }
        return rows;
    }
}

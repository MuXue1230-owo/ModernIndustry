package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.cisc.CiscForm.*;
import static io.github.muxue1230.mi.plc.isa.Fee.*;

/** 首版 CISC 编码表，含 0F、F3 两个不可单独解码的前缀。 */
public record CiscOp(int code, String mnemonic, CiscForm form, Fee fee, String flags,
                     String traps) implements InstructionSpec {
    private static final Map<Integer, CiscOp> BY_CODE;
    private static final Map<String, List<CiscOp>> BY_NAME;

    private static final class Table {
        final Map<Integer, CiscOp> codes = new LinkedHashMap<>();

        void add(int code, String name, CiscForm form, Fee fee) {
            add(code, name, form, fee, "—", form.hasModRm() || form.relative() ? "address" : "—");
        }

        void add(int code, String name, CiscForm form, Fee fee, String flags, String traps) {
            if (codes.put(code, new CiscOp(code, name, form, fee, flags, traps)) != null) {
                throw new ExceptionInInitializerError("Duplicate CISC code " + code);
            }
        }
    }

    static {
        Table t = new Table();
        String[] alu = {"ADD", "ADC", "SUB", "SBB", "AND", "OR", "XOR", "CMP"};
        CiscForm[] forms = {M8, MW, R8, RW, A8, AW, I8, IW};
        for (int group = 0; group < alu.length; group++) {
            for (int i = 0; i < 8; i++) {
                int code = group * 8 + i;
                t.add(code == 0x0f ? 0x60 : code, alu[group], forms[i], ONE, "SZPCO", i < 4 ? "address" : "—");
            }
        }
        for (int i = 0; i < 8; i++) {
            t.add(0x40 + i, "INC", REG, ONE, "SZPO", "—");
            t.add(0x48 + i, "DEC", REG, ONE, "SZPO", "—");
            t.add(0x50 + i, "PUSH", REG, ONE, "—", "stack");
            t.add(0x58 + i, "POP", REG, ONE, "—", "stack");
        }
        t.add(0x61, "ARR_SUM", NONE, ARRAY, "—", "block");
        t.add(0x62, "ARR_FIND", NONE, ARRAY, "—", "block");
        t.add(0x63, "ARR_COPY", NONE, ARRAY, "—", "block");
        t.add(0x64, "MMIO.R32", MMIO_READ, ONE, "—", "mmio");
        t.add(0x65, "MMIO.W32", MMIO_WRITE, ONE, "—", "mmio");
        t.add(0x66, "MUL", RW, MUL, "SZP", "address");
        t.add(0x67, "SDIV", RW, DIV, "SZP", "address,divide");
        t.add(0x68, "UDIV", RW, DIV, "SZP", "address,divide");
        t.add(0x69, "SHL", RW, ONE, "SZPC", "address");
        t.add(0x6a, "SHR", RW, ONE, "SZPC", "address");
        t.add(0x6b, "SAR", RW, ONE, "SZPC", "address");
        for (CiscCondition cc : CiscCondition.values()) {
            t.add(0x70 + cc.ordinal(), "J" + cc, REL8, BRANCH);
            t.add(0x0f70 + cc.ordinal(), "J" + cc, REL16, BRANCH);
        }
        t.add(0x86, "XCHG", M8, EXCHANGE);
        t.add(0x87, "XCHG", MW, EXCHANGE);
        t.add(0x88, "MOV", M8, ONE);
        t.add(0x89, "MOV", MW, ONE);
        t.add(0x8a, "MOV", R8, ONE);
        t.add(0x8b, "MOV", RW, ONE);
        t.add(0x8c, "LEA", LEA, ONE);
        t.add(0x8d, "MOV", IW, ONE);
        t.add(0xc2, "RET", IMM16, TWO, "—", "stack");
        t.add(0xc3, "RET", NONE, TWO, "—", "stack");
        t.add(0xc4, "CALL", REL16, TWO, "—", "stack,address");
        t.add(0xc5, "CALL", RM, TWO, "—", "stack,address");
        t.add(0xc6, "JMP", REL8, TWO);
        t.add(0xc7, "JMP", REL16, TWO);
        t.add(0xc8, "JMP", RM, TWO);
        t.add(0xc9, "LOOP", REL8, BRANCH);
        t.add(0xca, "INT", IMM8, FOUR, "—", "irq");
        t.add(0xcb, "IRET", NONE, FOUR, "restore", "irq");
        t.add(0xcc, "TRAP", NONE, FOUR, "—", "trap");
        t.add(0xcd, "SVC", IMM8, FOUR, "—", "service");
        t.add(0xce, "WFI", NONE, ONE);
        t.add(0xf4, "HLT", NONE, ONE);
        t.add(0xf3a5, "REP MOVSD", NONE, REP, "—", "block");
        t.add(0xf3ab, "REP STOSD", NONE, REP, "—", "block");
        t.add(0x0f01, "RDCR", CONTROL, TWO, "—", "control");
        String[] fp = {"FADD", "FSUB", "FMUL", "FDIV", "FSQRT", "FCMP", "I2F", "F2I", "FROUND"};
        Fee[] fpFee = {FOUR, FOUR, FIVE, TWELVE, SIXTEEN, FOUR, FOUR, FOUR, FOUR};
        for (int i = 0; i < fp.length; i++) {
            t.add(0x0f10 + i, fp[i], FLOAT, fpFee[i], i == 5 ? "SZPCO" : "—", "address,fpu");
        }
        String[] rlo = {"LD", "LDN", "AND", "ANDN", "OR", "ORN", "ST", "SET", "RST"};
        for (int i = 0; i < rlo.length; i++) {
            t.add(0x0f80 + i, "RLO." + rlo[i], BIT, ONE, i < 6 ? "RLO" : "—", "address");
        }
        t.add(0x0f89, "RLO.PUSH", NONE, TWO, "—", "stack");
        t.add(0x0f8a, "RLO.POP", NONE, TWO, "RLO", "stack");
        t.add(0x0f8b, "SETCC", CONDITION, ONE, "RLO", "—");
        t.add(0x0f8c, "JR", REL16, BRANCH);
        t.add(0x0f8d, "JNR", REL16, BRANCH);
        String[] blocks = {"TRIGP", "TRIGN", "TON", "TOF", "TP", "CTU", "CTD", "PID",
                "ALARM", "RAMP", "AVG", "SCALE", "MBOX", "CTUD", "SR", "RS"};
        Fee[] fees = {TWO, TWO, FOUR, FOUR, FOUR, FOUR, FOUR, SIXTEEN, SIX, SIX, EIGHT, SIX, FOUR, FOUR, TWO, TWO};
        for (int i = 0; i < blocks.length; i++) {
            t.add(0x0f90 + i, "HW." + blocks[i], FB, fees[i], "RLO", "instance");
        }
        t.add(0x0ff0, "PROBE", IMM16, ZERO);
        BY_CODE = Collections.unmodifiableMap(t.codes);

        var names = new LinkedHashMap<String, List<CiscOp>>();
        for (var op : t.codes.values()) {
            names.computeIfAbsent(op.mnemonic, k -> new ArrayList<>()).add(op);
            if (!op.spelling().equals(op.mnemonic)) names.put(op.spelling(), List.of(op));
        }
        names.put("WRCR", List.of(fromCode(0x0f01)));
        names.replaceAll((k, v) -> List.copyOf(v));
        BY_NAME = Collections.unmodifiableMap(names);
    }

    public static CiscOp fromCode(int code) {
        var op = BY_CODE.get(code);
        if (op == null) throw new EncodingException("Unassigned CISC opcode " + Integer.toHexString(code));
        return op;
    }

    public static List<CiscOp> all() { return List.copyOf(BY_CODE.values()); }
    public static List<CiscOp> named(String name) { return BY_NAME.getOrDefault(name, List.of()); }
    public boolean conditionalJump() { return (code & 0xf0) == 0x70; }
    public boolean needsFpu() { return form == FLOAT; }
    public String operands() { return form.operands; }

    public String spelling() {
        if (code < 0x40 || code == 0x60 || code >= 0x86 && code <= 0x8b || code == 0x8d) {
            return mnemonic + "." + form;
        }
        if (conditionalJump() || code == 0xc6 || code == 0xc7) return mnemonic + (form == REL8 ? ".S" : ".L");
        return mnemonic;
    }
}

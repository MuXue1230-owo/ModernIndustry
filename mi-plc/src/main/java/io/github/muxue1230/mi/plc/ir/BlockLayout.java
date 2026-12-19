package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.List;

import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** Instance layout shared by CISC HW.*, RISC Mask ROM and linked RISC analogue code. */
enum BlockLayout {
    R_TRIG("TRIGP", 3, "Q", pin("CLK", 0, BOOL), out("Q", 1, BOOL)),
    F_TRIG("TRIGN", 3, "Q", pin("CLK", 0, BOOL), out("Q", 1, BOOL)),
    TON("TON", 7, "Q", timer()), TOF("TOF", 7, "Q", timer()), TP("TP", 7, "Q", timer()),
    CTU("CTU", 10, "Q", pin("CU", 0, BOOL), pin("R", 3, BOOL), pin("PV", 5, INT),
            out("Q", 1, BOOL), out("CV", 6, COUNTER)),
    CTD("CTD", 10, "Q", pin("CD", 0, BOOL), pin("LD", 4, BOOL), pin("PV", 5, INT),
            out("Q", 1, BOOL), out("CV", 6, COUNTER)),
    CTUD("CTUD", 10, "CV", pin("CU", 0, BOOL), pin("CD", 2, BOOL), pin("R", 3, BOOL),
            pin("LD", 4, BOOL), pin("PV", 5, INT), out("QU", 1, BOOL), out("QD", 9, BOOL), out("CV", 6, COUNTER)),
    SR("SR", 3, "Q", pin("S1", 0, BOOL), pin("R", 2, BOOL), out("Q", 1, BOOL), out("Q1", 1, BOOL)),
    RS("RS", 3, "Q", pin("S", 0, BOOL), pin("R1", 2, BOOL), out("Q", 1, BOOL), out("Q1", 1, BOOL)),
    PID("PID", 15, "OUT", en(), pin("PV", 2, REAL), pin("SP", 3, REAL), pin("MIN", 4, REAL),
            pin("MAX", 5, REAL, 100), pin("KP", 6, REAL, 1), pin("KI", 7, REAL), pin("KD", 8, REAL),
            pin("REVERSE", 9, BOOL), out("E", 10, REAL), out("OUT", 14, REAL)),
    ALARM("ALARM", 6, "Q", pin("IN", 0, BOOL), pin("ACK", 2, BOOL), out("Q", 1, BOOL),
            out("ACT", 3, BOOL), out("UNACK", 5, BOOL)),
    RAMP("RAMP", 6, "Q", en(), pin("IN", 2, REAL), pin("RATE", 3, REAL, 1),
            out("OUT", 4, REAL), out("Q", 1, BOOL)),
    AVG("AVG", 6, "OUT", en(), pin("IN", 2, REAL), pin("T", 3, REAL, 1), out("OUT", 4, REAL)),
    SCALE("SCALE", 7, "OUT", pin("IN", 0, REAL), pin("LO", 2, REAL), pin("HI", 3, REAL),
            pin("MIN", 4, REAL), pin("MAX", 5, REAL), out("OUT", 6, REAL)),
    CALL("MBOX", 7, "Q", en(), out("Q", 1, BOOL), out("DONE", 1, BOOL), out("CALL_STATUS", 5, INT),
            out("RESULT", 6, INT));

    record Pin(String name, int index, Type type, int defaultValue, boolean input) {
        MiIr.Slot slot(MiIr.Slot start) {
            return new MiIr.Slot(start.space(), start.offset() + index * 4, type, 4);
        }
    }

    final String opcode;
    final int bytes;
    final String primary;
    final List<Pin> pins;

    BlockLayout(String opcode, int words, String primary, Pin... pins) {
        this.opcode = opcode;
        this.bytes = words * 4;
        this.primary = primary;
        this.pins = List.of(pins);
    }

    private static Pin[] timer() {
        return new Pin[]{pin("IN", 0, BOOL), pin("PT", 2, INT), out("Q", 1, BOOL), out("ET", 3, INT)};
    }

    private static Pin en() { return pin("EN", 0, BOOL, 1); }
    private static Pin pin(String name, int index, Type type) { return pin(name, index, type, 0); }
    private static Pin pin(String name, int index, Type type, int value) {
        return new Pin(name, index, type, value, true);
    }
    private static Pin out(String name, int index, Type type) { return new Pin(name, index, type, 0, false); }
}

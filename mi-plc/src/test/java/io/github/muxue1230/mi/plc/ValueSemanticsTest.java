package io.github.muxue1230.mi.plc;

import io.github.muxue1230.mi.plc.frontend.LegacyNumbers;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.runtime.TimerBlock;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.muxue1230.mi.plc.frontend.LegacyNumbers.Issue.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;
import static io.github.muxue1230.mi.plc.runtime.TimerBlock.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class ValueSemanticsTest {
    @Test
    void separateIntegerDomainsKeepExactBitsAboveFloatPrecision() {
        for (var type : List.of(INT, ID, ORDER_HANDLE, COUNTER, INDEX)) {
            var imported = LegacyNumbers.convert(16_777_217, type);
            assertEquals(EXACT, imported.issue());
            assertEquals(16_777_217, imported.value().bits());
            assertEquals(type, imported.value().type());
            assertThrows(IllegalStateException.class, imported.value()::asReal);
            assertEquals(Integer.MAX_VALUE, Scalar.integer(type, Integer.MAX_VALUE).bits());
            assertEquals(Integer.MIN_VALUE, Scalar.integer(type, Integer.MIN_VALUE).bits());
            assertThrows(ArithmeticException.class, () -> Scalar.integer(type, 2_147_483_648L));
        }
        assertNotEquals(Scalar.integer(INT, 42), Scalar.integer(ORDER_HANDLE, 42));
        assertEquals(1, BOOL.bytes());
        assertEquals(4, ADDRESS.bytes());
        assertEquals(4, REAL.bytes());
        assertEquals(4, INT.bytes());
    }

    @Test
    void untypedImportsReportPrecisionChangesOrRejectInvalidNumbers() {
        assertEquals(0x3e99_999a, LegacyNumbers.untyped(0.1 + 0.2).value().bits());
        assertEquals(0x8000_0000, LegacyNumbers.untyped(-0.0).value().bits());
        assertEquals(EXACT, LegacyNumbers.untyped(16_777_216).issue());
        assertEquals(PRECISION_LOSS, LegacyNumbers.untyped(16_777_217).issue());
        assertEquals(16_777_216f, LegacyNumbers.untyped(16_777_217).value().asReal());
        assertEquals(PRECISION_LOSS, LegacyNumbers.untyped(Double.MIN_VALUE).issue());
        assertEquals(OUT_OF_RANGE, LegacyNumbers.untyped(Double.MAX_VALUE).issue());
        assertEquals(OUT_OF_RANGE, LegacyNumbers.convert(2_147_483_648.0, INT).issue());
        assertEquals(NARROWING, LegacyNumbers.convert(4.5, INDEX).issue());
        assertEquals(NARROWING, LegacyNumbers.convert(-1, BOOL).issue());
        assertEquals(EXACT, LegacyNumbers.convert(1, BOOL).issue());
        assertThrows(IllegalArgumentException.class, () -> new Scalar(BOOL, 2));
        assertThrows(IllegalArgumentException.class, () -> Scalar.integer(REAL, 2));
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(LegacyNumbers.untyped(bad).accepted());
            assertEquals(NON_FINITE, LegacyNumbers.convert(bad, ORDER_HANDLE).issue());
            assertThrows(IllegalArgumentException.class, () -> Scalar.real((float) bad));
        }
    }

    @Test
    void addressArithmeticNeverWrapsOnEitherBoundary() {
        var base = Scalar.integer(ADDRESS, 0);
        var last = base.offset(0xffffff);
        assertEquals(0xffffff, last.bits());
        assertEquals(0x10000, base.offset(0xffff).offset(1).bits());
        assertThrows(IllegalArgumentException.class, () -> last.offset(1));
        assertThrows(IllegalArgumentException.class, () -> base.offset(-1));
        assertEquals(OUT_OF_RANGE, LegacyNumbers.convert(0x1000000, ADDRESS).issue());
    }

    @Test
    void timersConsumeOneIntervalPerScanAndInstance() {
        TimerBlock on = TimerBlock.reset(TON);
        TimerBlock off = TimerBlock.reset(TOF).update(0, 200, true, 400);
        TimerBlock pulse = TimerBlock.reset(TP).update(0, 200, true, 400);
        for (int i = 0; i < 3; i++) {
            on = on.update(1, 200, true, 400);
            off = off.update(1, 200, false, 400);
            pulse = pulse.update(1, 200, true, 400);
            assertEquals(new TimerBlock(TON, true, false, 200, 1), on);
            assertEquals(new TimerBlock(TOF, false, true, 200, 1), off);
            assertEquals(new TimerBlock(TP, true, true, 200, 1), pulse);
        }
        assertTrue(on.update(42, 200, true, 400).output());
        assertFalse(off.update(42, 200, false, 400).output());
        assertFalse(pulse.update(42, 200, true, 400).output());
        assertEquals(0, on.update(1, 200, false, 400).update(1, 200, true, 400).elapsedMs());
        assertEquals(250, on.update(42, 50, true, 400).elapsedMs());
        var nearLimit = new TimerBlock(TON, true, false, Integer.MAX_VALUE - 1, 11);
        assertTrue(nearLimit.update(12, 1000, true, Integer.MAX_VALUE).output());
        assertThrows(IllegalArgumentException.class, () -> nearLimit.update(10, 50, true, 100));
    }
}

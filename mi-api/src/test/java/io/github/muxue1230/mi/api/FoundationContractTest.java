package io.github.muxue1230.mi.api;

import io.github.muxue1230.mi.api.plc.PlcApi;
import io.github.muxue1230.mi.api.unit.FixedMath;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FoundationContractTest {
    @Test void unitsUseGameTicksJoulesAndDecikelvins() {
        assertEquals(20, Units.TICKS_PER_SECOND);
        assertEquals(10, Units.seconds(0.5));
        assertEquals(500, Units.energyFor(1000, 10));
        assertEquals(0, Units.energyFor(19, 1));
        assertEquals(1_000, Units.cubicMeters(1));
        assertEquals(250_000, Units.bar(2.5));
        assertEquals(2732, Temperature.ofCelsius(0));
        assertEquals(2932, Temperature.AMBIENT);
        assertEquals(2552, Temperature.ofCelsius(-18));
        assertEquals(-18, Temperature.toCelsius(2552));
        assertEquals(0, Temperature.ofKelvin(0));
    }

    @Test void largeInventoriesAndPowerCalculationsCannotWrap() {
        assertEquals(0, Units.standardStacks(0));
        assertEquals(1, Units.standardStacks(1));
        assertEquals(1, Units.standardStacks(64));
        assertEquals(2, Units.standardStacks(65));
        assertEquals(1L << 57, Units.standardStacks(Long.MAX_VALUE));
        assertEquals(1, PlcApi.inventoryCost(64));
        assertEquals(2, PlcApi.inventoryCost(65));
        assertEquals(Integer.MAX_VALUE, PlcApi.inventoryCost(Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, Units.energyFor(Long.MAX_VALUE, 21));
        assertEquals(Long.MIN_VALUE, FixedMath.sub(Long.MIN_VALUE, 1));
        assertEquals(Long.MAX_VALUE, FixedMath.add(Long.MAX_VALUE, 1));
        assertEquals(Long.MAX_VALUE, FixedMath.mul(Long.MIN_VALUE, -1));
        assertEquals(Long.MAX_VALUE, FixedMath.mulDiv(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(-2, FixedMath.mulDiv(-5, 1, 2));
        assertThrows(ArithmeticException.class, () -> FixedMath.mulDiv(1, 1, 0));
    }

    @Test void persistentKeysAndDataVersionAreIndependentOfApiPatches() {
        assertEquals("mi", MiConstants.MOD_ID);
        assertEquals("mi_data_version", MiConstants.DATA_VERSION_KEY);
        assertEquals(1, MiConstants.DATA_VERSION);
    }
}

package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcCall;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static io.github.muxue1230.mi.api.plc.PlcCall.Effect.*;
import static io.github.muxue1230.mi.api.plc.PlcCall.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class PlcCallTest {
    @Test void immutableSchemasHandleTextAndNumericItemsAndRejectAmbiguousInputs() {
        var query = MiDataCommands.schema("inventory_count");
        assertEquals(READ, query.effect());
        assertTrue(query.accepts(Set.of("DEVICE", "item"), Set.of()));
        assertTrue(query.accepts(Set.of("device"), Set.of("ITEM")));
        assertFalse(query.accepts(Set.of("item"), Set.of("device")));
        assertFalse(query.accepts(Set.of("DEVICE", "item"), Set.of("ITEM")));
        assertFalse(query.accepts(Set.of("DEVICE"), Set.of()));
        assertFalse(query.accepts(Set.of("DEVICE", "item", "extra"), Set.of()));
        assertEquals(SET, MiDataCommands.schema("dispatch").effect());
        assertEquals(READ, MiDataCommands.schema("plc_status").effect());
        assertEquals(SET, MiDataCommands.schema("plc_flash").effect());
        assertTrue(MiDataCommands.schema("plc_flash").accepts(Set.of("DEVICE"), Set.of()));
        assertFalse(MiDataCommands.schema("plc_flash").accepts(Set.of("DEVICE", "IMAGE"), Set.of()));
        assertFalse(MiDataCommands.schema("plc_flash").accepts(Set.of(), Set.of("DEVICE")));
        assertEquals(TRANSACTION, MiDataCommands.schema("order_deliver").effect());
        assertEquals(8, PlcCall.LEGACY.cycles());
        assertThrows(IllegalArgumentException.class, () -> PlcCall.of(-1, SET, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> PlcCall.of(12, SET, Map.of("A", TEXT), Map.of("a", NUMBER)));
        assertThrows(UnsupportedOperationException.class, () -> query.arguments().clear());
    }
}

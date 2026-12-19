package io.github.muxue1230.mi.plc.isa;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class InstructionManualTest {
    @Test
    void checkedInManualMatchesTheDecoders() throws IOException {
        try (var in = getClass().getResourceAsStream("/isa/plc-opcodes-v1.md")) {
            assertNotNull(in);
            assertEquals(InstructionManual.markdown(),
                    new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n"),
                    "Run :mi-plc:generatePlcIsa after opcode changes");
        }
    }
}

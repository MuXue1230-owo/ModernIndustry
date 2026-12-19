package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.spi.ToolProvider;

import static org.junit.jupiter.api.Assertions.*;

class OfflineFrontendTest {
    @Test
    void tokenizesWithoutMinecraft() {
        for (String type : List.of("net.minecraft.world.level.Level", "net.minecraft.nbt.CompoundTag",
                "net.neoforged.neoforge.common.NeoForge", "io.github.muxue1230.mi.core.gui.MiText")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(type, false, getClass().getClassLoader()));
        }
        var tokens = PlcLexer.lex("  时间 := 5_00ms；");
        assertEquals(List.of("时间", ":=", "5_00ms", ";", ""), tokens.stream().map(PlcLexer.Token::text).toList());
        assertEquals(0.5, tokens.get(2).num());
        assertEquals(2, tokens.getFirst().col());
    }

    @Test
    void reportsSourceLocationAndArgumentsWithoutTranslation() {
        var ex = assertThrows(SyntaxException.class, () -> PlcLexer.lex("温控库", 7, "  温度 := 42zz"));
        assertEquals(new PlcDiagnostic("温控库", 7, 9, 13, "mi.error.unknown_unit", List.of("42zz")), ex.diagnostic());
        assertEquals("mi.error.expected_number", assertThrows(SyntaxException.class,
                () -> PlcLexer.lex("x := 1.2.3")).diagnostic().code());
    }

    @Test
    void reachableApiTypesHaveNoHostDependencies() throws Exception {
        // 递归跟踪真正引用到的 API 类型，避免只检查直接 import，或误把整个 mi-api 当作纯 Java。
        var out = new StringWriter();
        var writer = new PrintWriter(out);
        int status = ToolProvider.findFirst("jdeps").orElseThrow().run(writer, writer,
                "--recursive", "-verbose:class", "-filter:none", "--class-path",
                location(PlcDiagnostic.class), location(PlcLexer.class));
        assertEquals(0, status, out.toString());
        assertTrue(out.toString().contains(PlcDiagnostic.class.getName()), out.toString());
        for (String line : out.toString().lines().toList()) {
            if (!line.startsWith(" ") || !line.contains(" -> ")) continue;
            String target = line.split(" -> ", 2)[1].strip().split("\\s+")[0];
            // mi-api 的实验性标记只在编译期使用。
            assertTrue(target.startsWith("java.") || target.startsWith("io.github.muxue1230.mi.plc.")
                    || target.startsWith("io.github.muxue1230.mi.api.")
                    || target.equals("org.jetbrains.annotations.ApiStatus")
                    || target.equals("org.jetbrains.annotations.ApiStatus$Experimental"), line);
        }
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}

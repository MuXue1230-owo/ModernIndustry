package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.*;

class ProgramPackageTest {
    @Test
    void gameKeepsDiagnosticLocationsLibraryNamesAndTranslationArguments() {
        String source = "#@use 库甲\n#@use 库乙\n  SCAN 55\n";
        ParsedProgram.LibraryResolver resolver = name -> "库甲".equals(name)
                ? new ParsedProgram.LibrarySource("FUNCTION f : REAL\n  f := 3非法;\nEND_FUNCTION", true) : null;
        var game = PlcProgram.parse(source, resolver::resolve);
        var offline = ParsedProgram.compile(source, resolver);
        assertEquals(List.of("库乙"), game.unresolvedUses());
        assertEquals(offline.diagnostics(), game.diagnostics());
        assertEquals(2, game.errors().size());
        assertEquals("库甲", game.diagnostics().getFirst().source());
        assertEquals(2, game.errors().getFirst().line());
        assertEquals(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.unknown_unit", "3非法"),
                game.errors().getFirst().message());
        assertEquals(3, game.errors().getLast().line());
        assertEquals(8, game.diagnostics().getLast().column());
        assertEquals(ProgramText.MAX_LENGTH, io.github.muxue1230.mi.machines.control.ProgramCardItem.MAX_LENGTH);
    }

    @Test
    void parsesHeaderBindsParamsAndLicense() {
        String src = """
                #!MI-PLC 1
                #@name   高炉炉温与维护
                #@author 某玩家
                #@license CC0-1.0
                #@target plc
                #@requires mi >= 0.3
                #@bind 炉 : mi:blast_furnace = 西高炉 "目标高炉"
                #@bind 阀 : valve "燃料阀"
                #@param SP := 1500 "目标温度"
                #@param THRESH := 0.05 "换衬阈值"
                #@use mi:lib/thermostat

                SCAN 10
                阀.open := 50;
                """;
        ProgramPackage pkg = ProgramPackage.parse(src);
        assertEquals(1, pkg.formatVersion());
        assertEquals("高炉炉温与维护", pkg.name());
        assertEquals("某玩家", pkg.author());
        assertEquals("CC0-1.0", pkg.license());
        assertTrue(pkg.hasLicense());
        assertEquals("plc", pkg.target());
        assertEquals(2, pkg.binds().size());
        assertEquals("炉", pkg.binds().get(0).alias());
        assertEquals("mi:blast_furnace", pkg.binds().get(0).type());
        assertEquals("西高炉", pkg.binds().get(0).hintLabel());
        assertEquals(2, pkg.params().size());
        assertEquals(1500.0, pkg.params().get(0).defaultValue(), 1e-9);
        assertEquals(List.of("mi:lib/thermostat"), pkg.uses());

        // 头注释完全被 PlcProgram 忽略，无语法错
        PlcProgram prog = PlcProgram.parse(src);
        assertTrue(prog.errors().isEmpty(), () -> "Errors: " + prog.errors());
    }

    @Test
    void detectsMissingLicense() {
        ProgramPackage pkg = ProgramPackage.parse("#!MI-PLC 1\n#@name 无证程序\nx := 1;");
        assertFalse(pkg.hasLicense());
    }

    @Test
    void shareCodeRoundTripAndBombProtection() {
        String src = "#!MI-PLC 1\n#@name 测试\n#@license CC0-1.0\nSCAN 10\na := 123;\n";
        String code = ProgramPackage.encodeShareCode(src);
        assertTrue(code.startsWith(ProgramPackage.SHARE_PREFIX));
        assertFalse(code.contains("\n"));
        assertEquals(src, ProgramPackage.decodeShareCode(code));

        // 解压炸弹：200 KB 重复字符压缩后很小，但解压必须被 128 KB 上限拒绝
        byte[] huge = "A".repeat(200_000).getBytes(StandardCharsets.UTF_8);
        Deflater def = new Deflater(Deflater.BEST_COMPRESSION);
        def.setInput(huge);
        def.finish();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        while (!def.finished()) {
            int n = def.deflate(buf);
            if (n > 0) baos.write(buf, 0, n);
        }
        def.end();
        String bomb = ProgramPackage.SHARE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray());
        assertThrows(IllegalArgumentException.class, () -> ProgramPackage.decodeShareCode(bomb));
    }

    @Test
    void autoMatchPrefersHintAliasThenUniqueType() {
        var binds = List.of(
                new ProgramPackage.BindSpec("炉", "mi:blast_furnace", "高炉A", ""),
                new ProgramPackage.BindSpec("阀", "valve", "", ""),
                new ProgramPackage.BindSpec("泵", "pump", "", ""));
        var devs = List.of(
                new ProgramPackage.DeviceInfo("高炉A", "mi:blast_furnace"),
                new ProgramPackage.DeviceInfo("主燃阀", "valve"),
                new ProgramPackage.DeviceInfo("水泵1", "pump"),
                new ProgramPackage.DeviceInfo("水泵2", "pump"));
        Map<String, String> matched = ProgramPackage.autoMatch(binds, devs);
        assertEquals("高炉A", matched.get("炉"));
        assertEquals("主燃阀", matched.get("阀"));
        assertFalse(matched.containsKey("泵"), "存在两台同型泵时不应猜测绑定");
    }

    @Test
    void longTextNbtHandles32kChineseWithoutUtfOverflow() throws Exception {
        String big = "中文测试程序".repeat(5333); // ~31,998 chars, ~96 KB UTF-8 (> 65,535 writeUTF limit)
        assertTrue(big.getBytes(StandardCharsets.UTF_8).length > 90_000);
        CompoundTag tag = new CompoundTag();
        LongTextNbt.write(tag, "program", big);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, baos);
        CompoundTag loaded = NbtIo.readCompressed(new ByteArrayInputStream(baos.toByteArray()), NbtAccounter.unlimitedHeap());
        assertEquals(big, LongTextNbt.read(loaded, "program"));

        // 分段网络重组往返校验
        List<String> parts = ProgramTransferPayloads.split(big);
        assertTrue(parts.size() >= 8);
        var asm = new ProgramTransferPayloads.Assembler();
        String out = null;
        for (int i = 0; i < parts.size(); i++) out = asm.accept(7, i, parts.size(), parts.get(i));
        assertEquals(big, out);
    }
}

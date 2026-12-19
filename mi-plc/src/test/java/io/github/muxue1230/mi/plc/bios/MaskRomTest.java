package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class MaskRomTest {
    private static final List<Target> WIDTHS = List.of(R1, R2, R3);

    private static Bios routine(Target t, String name, Metadata symbols) {
        var object = Assembler.assemble(t, "user", ".global main\nmain: BL mi_" + name + "\nHLT");
        var script = new LinkScript(0, 0, 0, 0, 0, 128, 0, MaskRom.code(t).exports(), symbols.sections());
        var bios = Bios.post(Hardware.minimum(t), Linker.link(List.of(object), "main", script).image()).machine();
        for (int i = 4; i <= 11; i++) bios.cpu().setRegister(i, i * 0x1234567);
        return bios;
    }

    private static void returned(Processor cpu) {
        assertEquals(Processor.Status.HALTED, cpu.status(), () -> String.valueOf(cpu.fault()));
        assertEquals(0, cpu.callDepth());
        boolean risc = cpu.boot().target().isa() == Target.Isa.RISC;
        assertEquals(0xc000, cpu.register(risc ? 13 : 4));
        if (risc) {
            for (int i = 4; i <= 11; i++) assertEquals(i * 0x1234567, cpu.register(i));
        }
    }

    @Test
    void codeFitsOnlySystemWindowAndIsImmutable() {
        for (var target : WIDTHS) {
            var code = MaskRom.code(target);
            assertEquals(16, code.exports().size());
            assertEquals(0x800, code.exports().get("mi_trigp"));
            assertTrue(code.code().length <= 2048);
            var bios = routine(target, "trigp", Metadata.EMPTY);
            byte[] installed = bios.cpu().bus().snapshot(0x800, code.code().length);
            assertArrayEquals(code.code(), installed);
            code.code()[0] ^= 1;
            assertArrayEquals(installed, MaskRom.code(target).code());
            assertThrows(MemoryBus.Fault.class, () -> bios.cpu().bus().write(0x800, 4, 0));
        }
        for (String body : List.of("NOP\n".repeat(513), "RET\n.data\n.word 1", "B #20")) {
            var obj = Assembler.assemble(R2, "bad", ".global f\nf: " + body);
            assertThrows(BuildException.class, () -> Linker.linkMask(obj, "f"));
        }
        assertThrows(IllegalArgumentException.class, () -> MaskRom.code(C2));
    }

    @Test
    void multiwordRoutinesFollowI32WrapAndSignedOrUnsignedOrder() {
        var inputs = new int[]{0, 1, 127, 128, 255, 256, 32767, 32768, 65535, 65536, 0xffffff, 0x1000001,
                Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE + 1, -65535, -256, -1};
        for (var target : WIDTHS) for (String op : List.of("add32", "sub32", "cmp32", "ucmp32")) {
            var cpu = routine(target, op, Metadata.EMPTY).cpu();
            for (int a : inputs) for (int b : inputs) {
                cpu.startAt(0x1000);
                cpu.setRegister(0, a);
                cpu.setRegister(1, b);
                cpu.run(1024);
                returned(cpu);
                int expected = switch (op) {
                    case "add32" -> a + b;
                    case "sub32" -> a - b;
                    case "cmp32" -> Integer.compare(a, b);
                    default -> Integer.compareUnsigned(a, b);
                };
                assertEquals(expected, cpu.register(0), () -> target + " " + op + " " + a + " " + b);
            }
        }
    }

    private static void set(Bios bios, int slot, int value) {
        bios.cpu().bus().write(0x8000 + slot * 4, 4, value);
    }

    private static void run(Bios bios, long scan, int dt) {
        var cpu = bios.cpu();
        cpu.startAt(0x1000);
        bios.beginScan(scan, scan, dt);
        cpu.setRegister(0, 0x8000);
        cpu.run(4096);
        returned(cpu);
        int q = cpu.bus().read(0x8004, 4);
        assertEquals(q, cpu.boot().target().isa() == Target.Isa.RISC ? cpu.register(0) : cpu.rlo() ? 1 : 0);
    }

    @Test
    void nativeBlRoutinesAndHardwareMatchEverySlotAcrossEdgesResetsAndScanWrap() {
        for (var t : WIDTHS) for (String name : List.of("trigp", "trign", "sr", "rs", "alarm",
                "ctu", "ctd", "ctud", "ton", "tof", "tp")) {
            var risc = routine(t, name, Metadata.EMPTY);
            byte[] rom = BiosTest.image(C2, "HW." + name.toUpperCase(Locale.ROOT) + " [0x8000]\nHLT", 0x1000, Metadata.EMPTY);
            var cisc = Bios.post(Hardware.minimum(C2), rom).machine();
            var rng = new Random(0x455f);
            boolean timer = List.of("ton", "tof", "tp").contains(name);
            for (int i = 0; i < 96; i++) {
                long scan = 0xffff_fff0L + i / 2;
                int dt = 50 * (1 + rng.nextInt(20));
                int input = rng.nextInt(2), second = rng.nextInt(2), reset = rng.nextInt(5), load = rng.nextInt(7);
                int preset = i % 3 == 0 ? 0 : i % 3 == 1 ? 65537 : 900;
                for (var bios : List.of(risc, cisc)) {
                    set(bios, 0, input);
                    if (timer) {
                        set(bios, 2, preset);
                        if (i == 0) {
                            set(bios, 2, Integer.MAX_VALUE);
                            set(bios, 3, Integer.MAX_VALUE - 1);
                        }
                    } else if (name.startsWith("ct")) {
                        set(bios, 2, second);
                        set(bios, 3, reset == 0 ? 1 : 0);
                        set(bios, 4, load == 0 ? 1 : 0);
                        set(bios, 5, i % 3 == 0 ? -1 : 65536);
                        if (i == 0 || i == 24) set(bios, 6, i == 0 ? Integer.MAX_VALUE : Integer.MIN_VALUE);
                    } else if (!name.startsWith("trig")) set(bios, 2, second);
                    run(bios, scan, dt);
                }
                assertArrayEquals(cisc.cpu().bus().snapshot(0x8000, 40), risc.cpu().bus().snapshot(0x8000, 40),
                        name + " " + t.bits() + " trial " + i);
            }
        }
    }

    @Test
    void corruptElapsedOrFutureScanFaultsWithoutChangingTheInstance() {
        for (var t : WIDTHS) for (int slot : List.of(2, 3, 5, 6)) {
            var bios = routine(t, "ton", Metadata.EMPTY);
            set(bios, slot, -1);
            var cpu = bios.cpu();
            cpu.setRegister(0, 0x8000);
            var before = cpu.bus().snapshot(0x8000, 28);
            cpu.run(4096);
            assertEquals(CpuFault.Code.FAULT_CONVERSION, cpu.fault().code());
            assertArrayEquals(before, cpu.bus().snapshot(0x8000, 28));
        }
    }

    @Test
    void mailboxKeepsReturnAddressWhileWaitingAndChargesLegacyFeeOnce() {
        var symbols = new Metadata(List.of(), List.of(new Metadata.Mailbox("order", 12)), List.of(), List.of());
        for (var t : WIDTHS) {
            var bios = routine(t, "mbox", symbols);
            set(bios, 0, 1);
            set(bios, 2, 12);
            var cpu = bios.cpu();
            cpu.setRegister(0, 0x8000);
            assertEquals(0x1000, cpu.step(64).pc());
            assertEquals(8, cpu.step(256).cycles().extension());
            assertEquals(Processor.Status.WAITING, cpu.status());
            assertEquals(1, cpu.callDepth());
            bios.beginScan(1, 1, 50);
            assertTrue(cpu.complete(cpu.request(), true, 42));
            cpu.run(128);
            returned(cpu);
            assertEquals(1, cpu.register(0));
            assertEquals(42, cpu.bus().read(0x8018, 4));
        }
    }
}

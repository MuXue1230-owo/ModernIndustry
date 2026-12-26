package io.github.muxue1230.mi.plc.cli.migration;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.*;

import java.io.IOException;
import java.util.*;

import static io.github.muxue1230.mi.plc.cli.migration.Nbt.*;

/** Pure conversion of an isolated NBT record. No game registry, world access, commands or CPU scans. */
final class Upgrade {
    private static final String PLC = "mi:programmable_controller", HUB = "mi:factory_controller";
    private static final String BASIC = "mi:basic_controller", FAST = "mi:high_speed_processor";
    private static final String DATA = "minecraft:custom_data", SOURCE = "mi_rom_program", IMAGE = "mi_rom_image";
    private static final String ATTACHMENT = "mi_rom_source", MIGRATED = "mi_upgrade_v2";
    private static final String[] TRANSIENT = {"memory", "arrays", "call_states", "task_states", "forced",
            "stack", "pc", "frames", "handles", "budget", "plc_boundary", "plc_requests", "scan_count", "plc_fault"};
    private static final Map<String, Integer> SRAM = Map.of("mi:ram_1", 16, "mi:ram_32", 32, "mi:ram_2", 64,
            "mi:ram_128", 128, "mi:ram_3", 256,
            "mi:ram_1m", 1024, "mi:ram_8m", 8192, "mi:ram_64m", 65536);
    private static final Map<String, Integer> ROM = Map.of("mi:rom_1", 16, "mi:rom_2", 32, "mi:rom_3", 64,
            "mi:rom_4", 128, "mi:rom_5", 256);
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();

    interface Log {
        void row(String path, String type, String result, String details);
        void backup(String path, Tag original) throws IOException;
        void checkpoint(String stage) throws IOException;
    }

    private final Log log;
    private final CpuModel loose;
    private final Map<String, ParsedProgram.LibrarySource> libraries;
    private final Set<String> dropped = new HashSet<>();
    private String dimension;
    private boolean changed;
    private final Set<Tag> installed = Collections.newSetFromMap(new IdentityHashMap<>());

    Upgrade(Log log, CpuModel loose, Map<String, ParsedProgram.LibrarySource> libraries) {
        this.log = log;
        this.loose = loose;
        this.libraries = Map.copyOf(libraries);
    }

    // Entity files are separate from block-entity files. Index old processor drops before considering credits.
    void index(String dimension, Tag root) {
        for (var entity : root.list("Entities")) {
            if (!(entity instanceof Tag e) || !e.text("id").equals("minecraft:item")
                    || !FAST.equals(e.compound("Item").text("id"))) continue;
            var pos = e.list("Pos");
            if (pos.size() == 3 && pos.stream().allMatch(Number.class::isInstance)) {
                dropped.add(dimension + "/" + floor(pos.get(0)) + "/" + floor(pos.get(1)) + "/" + floor(pos.get(2)));
            }
        }
    }

    private static int floor(Object v) { return (int) Math.floor(((Number) v).doubleValue()); }

    boolean apply(String dimension, String path, Root document) throws IOException {
        this.dimension = dimension;
        changed = false;
        installed.clear();
        Tag root = document.value();
        visit(root, root, path, "");
        return changed;
    }

    private static boolean isBlock(Tag t) {
        return !t.containsKey("count") && !t.containsKey("Count") && !t.containsKey("Slot");
    }

    private void visit(Tag root, Object value, String path, String state) throws IOException {
        if (value instanceof Values list) {
            if (list.elementType() != COMPOUND && list.elementType() != 9) return;
            int i = 0;
            for (var item : list.elements()) {
                String index = item instanceof Tag t && t.containsKey("Slot") ? "slot " + t.number("Slot") : "" + i;
                visit(root, item, path + "[" + index + "]", state);
                i++;
            }
            return;
        }
        if (!(value instanceof Tag t)) return;
        String id = t.text("id");
        if (id.isEmpty() && (state.equals(PLC) || state.equals(HUB) || state.equals(BASIC))) id = state;
        if (isBlock(t) && (id.equals(PLC) || id.equals(HUB) || id.equals(BASIC))) {
            if (t.containsKey("x")) path += " @" + t.number("x") + "," + t.number("y") + "," + t.number("z");
            for (var item : t.list("Items")) if (item instanceof Tag slot) installed.add(slot);
            if (t.flag("mi_config_only") || path.contains("/blocks[")) {
                log.row(path, "blueprint", "KEEP", "配置引用，放置后重新核对机箱、硬件和绑定");
            } else if (id.equals(BASIC)) basic(t, path);
            else controller(root, t, path, state);
        } else if (ROM.containsKey(id) && !installed.contains(t)) {
            looseRom(t, path);
        } else if (id.equals("mi:program_card")) {
            var data = data(t);
            log.row(path, "card", "KEEP", "保留源码 " + data.source("mi_program").length() + " 字符");
        } else if (id.contains("blueprint") || id.contains("schematic") || t.containsKey("pending_config")) {
            log.row(path, "blueprint", "KEEP", id + " 保留布局与待应用配置");
        }
        for (var entry : t.entrySet()) {
            Object nested = entry.getValue();
            if (!(nested instanceof Tag) && !(nested instanceof Values)) continue;
            String block = "";
            if (entry.getKey().equals("nbt")) block = palette(root.list("palette"), t.number("state"));
            if (entry.getKey().equals("minecraft:block_entity_data")) block = id;
            visit(root, nested, path + "/" + entry.getKey(), block);
        }
    }

    private static String palette(List<?> palette, int index) {
        return index >= 0 && index < palette.size() && palette.get(index) instanceof Tag block ? block.text("Name") : "";
    }

    /** Both chassis use the same BE id. Resolve the block at the exact position from the section palette. */
    private static String blockAt(Tag root, Tag block) {
        if (!block.containsKey("x") || !block.containsKey("y") || !block.containsKey("z")) return "";
        int x = block.number("x"), y = block.number("y"), z = block.number("z");
        for (Object section : root.list("sections")) {
            if (!(section instanceof Tag s) || s.number("Y") != y >> 4) continue;
            Tag states = s.compound("block_states");
            var palette = states.list("palette");
            if (palette.size() == 1) return palette(palette, 0);
            if (!(states.get("data") instanceof long[] cells)) return "";
            int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(palette.size() - 1));
            int perLong = 64 / bits;
            int index = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
            if (index / perLong >= cells.length) return "";
            int selection = (int) (cells[index / perLong] >>> (index % perLong * bits) & ((1L << bits) - 1));
            return palette(palette, selection);
        }
        return "";
    }

    private static Tag data(Tag item) { return item.compound("components").compound(DATA); }

    private static Tag ensureData(Tag item) {
        Tag components = item.compound("components");
        Tag data = components.compound(DATA);
        components.put(DATA, data);
        item.put("components", components);
        return data;
    }

    private static CpuModel cpu(String id) {
        for (var model : CpuModel.values()) if (id.equals("mi:" + model.item)) return model;
        return null;
    }

    private static int capacity(Tag rom) { return ROM.getOrDefault(rom.text("id"), 0) * 1024; }

    private static String program(Tag item) {
        var tag = data(item);
        if (tag.containsKey(ATTACHMENT)) {
            return ProgramText.decompressSource(tag.bytes(ATTACHMENT, ProgramText.MAX_UNCOMPRESSED_BYTES));
        }
        return tag.source(SOURCE);
    }

    private void archive(String path, Tag original) throws IOException {
        log.backup(path, original);
        changed = true;
    }

    private void basic(Tag tag, String path) throws IOException {
        if (tag.containsKey("basic_image") || tag.containsKey("basic_source") || tag.flag(MIGRATED) || !hasSource(tag, "program")) {
            log.row(path, "basic", "KEEP", "已有二进制或空机");
            return;
        }
        archive(path, tag);
        tag.put(MIGRATED, (byte) 1);
        tag.put("signal", 0);
        tag.put("basic_fault", "MIGRATION_STOP");
        try {
            String src = tag.source("program");
            if (src.isEmpty()) return;
            String target = ProgramText.parse(src).target();
            if (!target.isBlank() && !target.equalsIgnoreCase("basic")) throw new IllegalArgumentException("TARGET_MISMATCH");
            var build = PlcToolchain.compile(CpuModel.RISC_1.hardware, SourceLanguage.BASIC, src);
            byte[] image = build.image();
            verify(Hardware.minimum(CpuModel.RISC_1.hardware), image, "", false);
            byte[] attachment = ProgramText.compressSource(src);
            tag.chunks("basic_image", image);
            tag.chunks("basic_source", attachment);
            tag.removeSource("program");
            log.row(path, "basic", "STOP", "RISC I · " + image.length + "/16384 B · 确认规则后重新编译启动");
        } catch (RuntimeException invalid) {
            log.row(path, "basic", "REVIEW", reason(invalid));
        }
    }

    private static boolean hasSource(Tag tag, String key) {
        return tag.containsKey(key) || tag.containsKey(key + "_chunks");
    }

    private static String reason(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }


    private record Rack(boolean hub, Tag main, Tag library, CpuModel model, Hardware hardware,
                        List<Tag> nonvolatile, String summary) {
        static Rack inspect(Tag root, Tag block, String state, Map<Integer, Tag> slots) {
            String at = blockAt(root, block);
            if (at.isEmpty()) at = state;
            Tag empty = new Tag();
            Tag main = slots.getOrDefault(0, empty);
            Tag second = slots.getOrDefault(1, empty);
            boolean hub = HUB.equals(at) || at.isEmpty() && (HUB.equals(block.text("id")) || block.containsKey("orders")
                    && cpu(slots.getOrDefault(2, empty).text("id")) == null && !SRAM.containsKey(second.text("id"))
                    || capacity(second) > 0 || cpu(slots.getOrDefault(4, empty).text("id")) != null
                    || SRAM.containsKey(slots.getOrDefault(2, empty).text("id")));
            Tag cpu = slots.getOrDefault(hub ? 4 : 2, empty);
            CpuModel model = cpu(cpu.text("id"));
            int bp = hub ? 5 : 3;
            boolean backplane = slots.getOrDefault(bp, empty).text("id").equals("mi:plc_backplane");
            var ram = new ArrayList<Integer>();
            var nvram = new ArrayList<Integer>();
            var items = new ArrayList<Tag>();
            for (int slot : hub ? new int[]{2, 3, 7, 8} : new int[]{1, 5, 6, 7}) {
                var size = SRAM.get(slots.getOrDefault(slot, empty).text("id"));
                if (size != null && (slot < bp || backplane)) ram.add(size * 1024);
            }
            int start = hub ? 9 : 8;
            for (int i = start; backplane && i < start + 4; i++) {
                Tag item = slots.getOrDefault(i, empty);
                String id = item.text("id");
                if (!id.matches("mi:(fram|eeprom)_[1248]")) continue;
                nvram.add((id.charAt(id.length() - 1) - '0') * 1024);
                items.add(item);
            }
            int rom = capacity(main);
            String info = (hub ? "central" : "plc") + " · " + (model == null ? "缺 CPU" :
                    cpu.text("id") + " → " + model.id + " " +
                    (hub ? model.defaults().centralBudget() : model.defaults().plcBudget()) + " cycle/scan")
                    + " · " + (rom == 0 ? "缺 ROM" : main.text("id") + " " + rom + " B")
                    + " · " + (ram.isEmpty() ? "缺 SRAM" : "SRAM " + ram + " B") + " · NVRAM " + nvram + " B";
            var hardware = new Hardware(model == null ? null : model.hardware, rom, ram, nvram);
            info += " · " + hardware.taskLimit() + " tasks";
            if (model != null) info += " · " + model.defaults().idleWatts() + "–" + model.defaults().fullWatts() + " W";
            return new Rack(hub, main, hub ? second : empty, model, hardware, items, info);
        }
    }

    private void controller(Tag root, Tag tag, String path, String state) throws IOException {
        var slots = new TreeMap<Integer, Tag>();
        boolean invalid = false;
        for (var it : tag.list("Items")) {
            if (!(it instanceof Tag item) || !item.containsKey("Slot")
                    || slots.put(item.number("Slot"), item) != null
                    || item.containsKey("count") && item.number("count") != 1) invalid = true;
        }
        Rack rack = Rack.inspect(root, tag, state, slots);
        boolean legacyChip = hasSource(data(rack.main), SOURCE) && !data(rack.main).containsKey(IMAGE)
                && !data(rack.main).containsKey(ATTACHMENT);
        if (tag.flag(MIGRATED) || tag.number("hw_v") > 2 || tag.number("hw_v") == 2
                && (!legacyChip || !tag.flag("migration_stop") || tag.containsKey("plc_requests"))) {
            log.row(path, "controller", "KEEP", rack.summary);
            return;
        }
        archive(path, tag);
        boolean credit = tag.flag("pending_drop_fast_cpu") || !tag.containsKey("hw_v") && tag.flag("fast_cpu");
        if (credit) {
            log.checkpoint("before-credit");
            boolean physical = tag.containsKey("x") && tag.containsKey("y") && tag.containsKey("z")
                    && dropped.contains(dimension + "/" + tag.number("x") + "/" + tag.number("y") + "/" + tag.number("z"));
            physical |= slots.values().stream().anyMatch(s -> FAST.equals(s.text("id")));
            if (physical || invalid) tag.remove("pending_drop_fast_cpu");
            else tag.put("pending_drop_fast_cpu", (byte) 1);
            log.row(path, "fast_cpu", invalid ? "REVIEW" : physical ? "KEEP" : "CREDIT",
                    invalid ? "硬件清单异常" : physical ? "已有实物" : "首次加载时兑付 CISC II × 1");
            log.checkpoint("after-credit");
        }
        tag.remove("fast_cpu");
        tag.put("hw_v", 2);
        tag.put(MIGRATED, (byte) 1);
        tag.put("migration_stop", (byte) 1);
        tag.put("running", (byte) 0);
        tag.put("signal", 0);
        Tag memory = tag.compound("memory");
        var skipped = new LinkedHashSet<>(memory.keySet());
        var discarded = new ArrayList<String>();
        for (String field : TRANSIENT) if (tag.remove(field) != null) discarded.add(field);
        if (!discarded.isEmpty()) log.row(path, "vm", "ARCHIVE", String.join(", ", discarded));
        if (tag.containsKey("orders")) log.row(path, "orders", "REVIEW", "保留原订单，启动前核对库存预留及未决订单");
        if (!tag.compound("bindings").isEmpty()) log.row(path, "bindings", "REVIEW", tag.compound("bindings").toString());
        try {
            if (invalid) throw new IllegalArgumentException("重复槽位或物品数量异常");
            String old = tag.source("program");
            String pending = tag.source("pending_program");
            Tag media = data(rack.main);
            String src = program(rack.main);
            boolean occupied = media.containsKey(IMAGE) || media.containsKey(ATTACHMENT) || hasSource(media, SOURCE);
            if (!old.isEmpty()) {
                if (pending.isEmpty() && (!occupied || !old.equals(src))) {
                    // LongTextNbt uses identical chunking for both keys. Preserve existing byte boundaries.
                    for (String suffix : List.of("", "_chunks")) {
                        String key = "program" + suffix;
                        if (tag.containsKey(key)) tag.put("pending_program" + suffix, tag.get(key));
                    }
                    pending = old;
                }
                if (pending.equals(old) || old.equals(src)) tag.removeSource("program");
                if (occupied && !old.equals(src) || !pending.isEmpty() && !old.equals(pending)) {
                    throw new IllegalArgumentException("program 与 ROM 或暂存内容冲突，均保留在原件备份中");
                }
            }
            if (!pending.isEmpty()) log.row(path, "pending_program", "KEEP", pending.length() + " 字符，待空片和供电");
            String lib = library(rack, tag, path);
            if (media.containsKey(IMAGE) || media.containsKey(ATTACHMENT)) {
                log.row(path, "controller", "STOP", rack.summary + " · 现有固件或编辑附件保留");
            } else if (src.isEmpty()) {
                log.row(path, "controller", "STOP", rack.summary + " · 无主程序，保留空槽和暂存");
            } else {
                var overrides = new LinkedHashMap<String, Double>();
                tag.compound("params").forEach((k, v) -> {
                    if (!(v instanceof Number n) || !Double.isFinite(n.doubleValue())) {
                        throw new IllegalArgumentException("无效参数 " + k);
                    }
                    overrides.put(k, n.doubleValue());
                });
                var build = compile(path, rack.hardware, rack.hub, src, overrides, lib);
                var updates = retained(path, rack, memory, build.machine, skipped);
                log.checkpoint("before-image");
                updates.forEach((index, bytes) -> ensureData(rack.nonvolatile.get(index)).chunks("mi_nvram", bytes));
                install(rack.main, build);
                log.checkpoint("after-image");
                log.row(path, "controller", "STOP", rack.summary + " · MIRM " + build.image.length + " B");
            }
        } catch (RuntimeException invalidBuild) {
            log.row(path, "controller", "REVIEW", rack.summary + " · " + reason(invalidBuild));
        }
        if (!skipped.isEmpty()) log.row(path, "memory", "ARCHIVE", String.join(", ", skipped));
    }

    private String library(Rack rack, Tag tag, String path) {
        if (capacity(rack.library) == 0) return "";
        Tag chip = data(rack.library);
        boolean rescue = tag.flag("recovery_rom") || "RESCUE".equals(chip.text("mi_rom_role"));
        String source = rescue ? "" : program(rack.library);
        if (!source.isEmpty() && chip.containsKey(IMAGE)) Mirm.read(chip.bytes(IMAGE, capacity(rack.library)));
        log.row(path + "/Items[slot 1]", rescue ? "rescue" : "library", "KEEP",
                capacity(rack.library) + " B · " + ProgramText.parse(source).name() + " · " + source.length() + " 字符");
        return source;
    }

    private void looseRom(Tag item, String path) throws IOException {
        int cap = capacity(item);
        String meta = item.text("id") + " · " + cap + " B";
        var data = data(item);
        if (data.containsKey(IMAGE) || data.containsKey(ATTACHMENT) || !hasSource(data, SOURCE)
                || "RESCUE".equals(data.text("mi_rom_role"))) {
            log.row(path, "ROM", "KEEP", meta + " · 保留已有固件、恢复盘或空片");
            return;
        }
        try {
            String src = program(item);
            var pkg = ProgramText.parse(src);
            if (pkg.isLibrary() || src.lines().map(ParsedProgram::stripComment).map(String::strip)
                    .anyMatch(s -> s.matches("(?i)^FUNCTION(_BLOCK)?\\s+.+"))) {
                log.row(path, "library", "KEEP", meta + " · " + pkg.name());
                return;
            }
            if (src.isEmpty() || loose == null) {
                log.row(path, "ROM", "REVIEW", meta + " · 无源码或目标型号不明，可用 --cpu 指定散装 ROM 目标");
                return;
            }
            boolean central = pkg.target().equalsIgnoreCase("central");
            Hardware target = new Hardware(loose.hardware, cap, List.of(16384, 262144, 262144, 131072), List.of(8192));
            var built = compile(path, target, central, src, Map.of(), "");
            archive(path, item);
            install(item, built);
            log.row(path, "ROM", "MIRM", meta + " · " + loose.id + " · " + built.image.length + " B · 装机后需核对 RAM 及绑定");
        } catch (RuntimeException invalid) {
            log.row(path, "ROM", "REVIEW", meta + " · " + reason(invalid));
        }
    }

    private record Staged(byte[] image, byte[] source, PlcMachine machine) {}

    private Staged compile(String path, Hardware hardware, boolean central, String source,
                           Map<String, Double> params, String library) {
        var pkg = ProgramText.parse(source);
        if (source.length() > ProgramText.MAX_LENGTH) throw new IllegalArgumentException("SOURCE_LENGTH");
        if (!pkg.target().isBlank() && !pkg.target().equalsIgnoreCase(central ? "central" : "plc")
                || pkg.sourceLanguage() == SourceLanguage.BASIC || pkg.isLibrary()) {
            throw new IllegalArgumentException("TARGET_MISMATCH " + pkg.target());
        }
        hardware.layout();
        var build = PlcToolchain.compile(hardware.cpu(), pkg.sourceLanguage(), source, IoCatalog.offline(), params, name -> {
            if (ParsedProgram.matchesLibrary(library, name)) return new ParsedProgram.LibrarySource(library, true);
            if (libraries.containsKey(name)) return libraries.get(name);
            int slash = name.lastIndexOf('/');
            return slash < 0 ? null : libraries.get(name.substring(0, slash));
        });
        if (!build.layout().commands().isEmpty()) {
            log.row(path, "CALL", "REVIEW", "命令在扫描后提交，下次扫描接收回执，核对旧同步调用");
        }
        if (!build.layout().contract().bindings().isEmpty()) {
            log.row(path, "bindings", "REVIEW", "需在游戏中核对类型、可达性及写权限 " + build.layout().contract().bindings());
        }
        if (build.ir() != null) for (var d : build.ir().warnings()) {
            log.row(path, "diagnostic", "REVIEW", d.line() + ":" + d.column() + " " + d.code() + " " + d.arguments());
        }
        byte[] image = build.image();
        String digest = library.isEmpty() ? "" : Binary.digest(library.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        PlcMachine machine = verify(hardware, image, digest, central);
        return new Staged(image, ProgramText.compressSource(source), machine);
    }

    private static PlcMachine verify(Hardware hardware, byte[] image, String digest, boolean central) {
        if (image.length > hardware.romBytes()) throw new IllegalArgumentException("ROM_INSUFFICIENT " + image.length + " B");
        var options = new Bios.Options(f -> true, f -> true, null, null, null);
        var post = Bios.post(hardware, image, null, new byte[io.github.muxue1230.mi.plc.bus.Region.IO_OUT.size()], options);
        if (!post.ready()) throw post.failure();
        var machine = new PlcMachine(post.machine(), PROFILES, central);
        if (!machine.layout().libraries().values().stream().allMatch(digest::equals)) {
            throw new IllegalArgumentException("MISSING_LIBRARY " + machine.layout().libraries().keySet());
        }
        return machine;
    }

    private static void install(Tag item, Staged built) {
        var tag = ensureData(item);
        tag.chunks(IMAGE, built.image);
        tag.chunks(ATTACHMENT, built.source);
        tag.removeSource(SOURCE);
        tag.remove("mi_rom_cost");
    }

    // Only the unchanged source declaration identifies a legacy scalar. M6 saved even integers as doubles.
    private Map<Integer, byte[]> retained(String path, Rack rack, Tag memory, PlcMachine machine, Set<String> skipped) {
        var boot = machine.bios().cpu().boot();
        if (boot.metadata().fields().isEmpty() || memory.isEmpty()) return Map.of();
        var chips = new ArrayList<RetainChip>();
        for (var item : rack.nonvolatile) {
            var kind = item.text("id").startsWith("mi:fram_") ? RetainChip.Kind.FRAM : RetainChip.Kind.EEPROM;
            var data = data(item);
            byte[] bytes = data.bytes("mi_nvram", RetainChip.MAX_RECORD);
            if (data.containsKey("mi_nvram") && bytes.length == 0) throw new IllegalArgumentException("INVALID_NVRAM");
            chips.add(RetainChip.load(kind, rack.hardware.nvram().get(chips.size()), bytes));
        }
        var retained = new RetainedMemory(boot, machine.identity(), chips);
        var imported = new ArrayList<String>();
        for (var field : boot.metadata().fields()) {
            String name = field.name();
            var slot = machine.layout().symbols().get(name);
            if (slot == null || slot.space() != MiIr.Space.RETAIN || field.version() != 1
                    || !field.type().equals(slot.type().name()) || field.length() != slot.bytes()
                    || !(memory.get(name) instanceof Number n)) continue;
            double value = n.doubleValue();
            if (!Double.isFinite(value) || !switch (slot.type()) {
                case BOOL -> value == 0 || value == 1;
                case INT, COUNTER -> (int) value == value;
                case REAL -> Float.isFinite((float) value);
                default -> false;
            }) {
                log.row(path, "RETAIN", "REVIEW", name + " 超出范围或类型不可迁移");
                continue;
            }
            if ((float) value != value && field.type().equals("REAL")) {
                log.row(path, "precision", "REVIEW", name + " " + value + " → " + (double) (float) value);
            }
            if (machine.preset(name, value)) imported.add(name);
        }
        if (imported.isEmpty()) return Map.of();
        if (retained.readOnly()) throw new IllegalArgumentException("FAULT_NVRAM_WORN");
        var updates = new LinkedHashMap<Integer, byte[]>();
        BitSet touched = retained.program(machine.bios().cpu().bus());
        for (int i = touched.nextSetBit(0); i >= 0; i = touched.nextSetBit(i + 1)) updates.put(i, chips.get(i).save());
        skipped.removeAll(imported);
        log.row(path, "RETAIN", "IMPORT", String.join(", ", imported));
        return updates;
    }
}

package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.machines.control.plc.PlcLibrary;
import io.github.muxue1230.mi.machines.control.plc.ProgramHost;
import io.github.muxue1230.mi.machines.control.plc.ProgramPackage;
import io.github.muxue1230.mi.machines.gui.FirmwareTransfer;
import io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.runtime.Binary;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PLC / 工厂中控 / 基础控制器的全屏 32,000 字编辑器（设计规格 §3.4.2 / §3.4.4）：
 * <ul>
 *   <li>复用 {@link PlcDiagramScreen} 模式，不关闭服务端 {@code DeviceMenu}；</li>
 *   <li>支持行号、编译错误行标红、复制程序包、复制 {@code MIPLC1:} 分享码、剪贴板粘贴自动匹配绑定；</li>
 *   <li>内置「绑定与参数」和「数据包程序库」切页，支持按需拉取库条目或写入手持程序卡。</li>
 * </ul>
 */
public class PlcEditorScreen extends Screen {
    private enum Tab { CODE, BINDINGS, LIBRARY }

    private final DeviceScreen parent;
    private Tab tab = Tab.CODE;
    private CodeBox editor;

    /** Keep logical line numbers aligned with vanilla wrapping and scrolling. */
    private static final class CodeBox extends MultiLineEditBox {
        private final List<Integer> numbers = new ArrayList<>();

        CodeBox(net.minecraft.client.gui.Font font, int x, int y, int width, int height, Component hint) {
            super(font, x, y, width, height, hint, hint);
            setValueListener(text -> {
                numbers.clear();
                int[] line = {0};
                if (!text.isEmpty()) {
                    font.getSplitter().splitLines(text, width - totalInnerPadding(), net.minecraft.network.chat.Style.EMPTY,
                            false, (style, start, end) -> numbers.add(
                                    start == 0 || text.charAt(start - 1) == '\n' ? ++line[0] : 0));
                }
                if (text.isEmpty() || text.endsWith("\n")) numbers.add(++line[0]);
            });
        }

        int scroll() { return (int) scrollAmount(); }
    }
    private String sourceText = "";
    private String generatedTemplate;
    private String beforeTemplate;
    private boolean sourceLoaded, requestedSource, saving, invalidParam;
    private String statusMsg = "";
    private int statusColor = 0xFFAAAAAA;

    private final Map<String, String> draftBindings = new LinkedHashMap<>();
    private final Map<String, Double> draftParams = new LinkedHashMap<>();
    private final Map<String, EditBox> paramBoxes = new LinkedHashMap<>();

    public PlcEditorScreen(DeviceScreen parent) {
        super(Component.translatable("mi.plc.editor_title"));
        this.parent = parent;
    }

    private CompoundTag meta() {
        return parent.getMenu().data().getCompound("plc_meta");
    }

    private List<ProgramPackage.DeviceInfo> networkDevices() {
        List<ProgramPackage.DeviceInfo> out = new ArrayList<>();
        ListTag list = meta().getList("devices", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            out.add(new ProgramPackage.DeviceInfo(t.getString("label"), t.getString("type")));
        }
        return out;
    }

    private Set<Integer> errorLines() {
        Set<Integer> out = new LinkedHashSet<>();
        ListTag list = meta().getList("errors", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var diagnostic = list.getCompound(i);
            if (diagnostic.getString("source").isEmpty()) out.add(diagnostic.getInt("line"));
        }
        return out;
    }

    private boolean binaryOnly() {
        return sourceText.isBlank() && meta().getBoolean("binary_only");
    }

    private ProgramPackage bindingPage() {
        if (!binaryOnly()) return ProgramPackage.parse(sourceText);
        var types = meta().getCompound("required_devices");
        var bindings = types.getAllKeys().stream().sorted().map(key ->
                new ProgramPackage.BindSpec(key, types.getString(key), "", "")).toList();
        return new ProgramPackage(2, "", "", "", meta().getString("target"), "", "program",
                bindings, List.of(), List.of());
    }

    private void syncDraftsFromMeta() {
        draftBindings.clear();
        CompoundTag b = meta().getCompound("bindings");
        for (String k : b.getAllKeys()) draftBindings.put(k, b.getString(k));
        draftParams.clear();
        CompoundTag p = meta().getCompound("params");
        for (String k : p.getAllKeys()) draftParams.put(k, p.getDouble(k));
    }

    public void receiveSource(String full) {
        if (sourceLoaded || full == null || full.length() > ProgramCardItem.MAX_LENGTH) return;
        sourceText = full;
        sourceLoaded = true;
        syncDraftsFromMeta();
        rebuildWidgets();
    }

    private int page, pageStart, pageEnd;
    private boolean libraryRequested;
    private final List<PlcLibrary.ClientMeta> library = new ArrayList<>();

    public void receiveLibrary(CompoundTag tag) {
        if (!libraryRequested) return;
        if (!tag.getBoolean("append")) library.clear();
        library.addAll(PlcLibrary.deserializeMetadata(tag));
        if (tab == Tab.LIBRARY) rebuildWidgets();
    }

    private void paginate(int x, int y, int width, int bodyH, int count) {
        int rows = Math.max(1, (bodyH - 26) / 20);
        int pages = Math.max(1, Math.ceilDiv(count, rows));
        page = Math.clamp(page, 0, pages - 1);
        pageStart = page * rows;
        pageEnd = Math.min(count, pageStart + rows);
        if (pages <= 1) return;
        int px = x + width - 104;
        int py = y + bodyH - 18;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> changePage(-1))
                .bounds(px, py, 22, 16).build()).active = page != 0;
        addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + pages), b -> {})
                .bounds(px + 24, py, 56, 16).build()).active = false;
        addRenderableWidget(Button.builder(Component.literal(">"), b -> changePage(1))
                .bounds(px + 82, py, 22, 16).build()).active = page != pages - 1;
    }

    private void changePage(int step) {
        saveCurrentEdit();
        if (invalidParam) {
            setStatus(Component.translatable("mi.plc.editor.invalid_param").getString(), 0xFFFF5555);
            return;
        }
        page += step;
        rebuildWidgets();
    }

    public void receiveLibraryBody(String body) {
        applyImportedText(body);
    }

    private void applyImportedText(String raw) {
        if (!sourceLoaded || pendingImage != null || saving) return;
        try {
            String decoded = ProgramPackage.decodeClipboard(raw);
            this.sourceText = decoded;
            this.sourceLoaded = true;
            if (editor != null) editor.setValue(decoded);
            ProgramPackage pkg = ProgramPackage.parse(decoded);
            draftBindings.clear();
            draftBindings.putAll(ProgramPackage.autoMatch(pkg.binds(), networkDevices()));
            draftParams.clear();
            for (ProgramPackage.ParamSpec p : pkg.params()) draftParams.put(p.name(), p.defaultValue());
            setStatus(Component.translatable("mi.plc.editor.pasted").getString(), 0xFF55FF55);
            if (!pkg.binds().isEmpty() || !pkg.params().isEmpty()) {
                page = 0;
                tab = Tab.BINDINGS;
                rebuildWidgets();
            } else {
                tab = Tab.CODE;
                rebuildWidgets();
            }
        } catch (IllegalArgumentException ex) {
            setStatus(ex.getMessage(), 0xFFFF5555);
        }
    }

    private void setStatus(String msg, int color) {
        this.statusMsg = msg;
        this.statusColor = color;
    }

    @Override
    protected void init() {
        if (!sourceLoaded && !requestedSource) {
            requestedSource = true;
            syncDraftsFromMeta();
            ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_REQUEST_SOURCE, "");
        }
        int w = Math.min(width - 20, 560);
        int x = (width - w) / 2;
        int top = 7;
        int bx = addToolButton(x, top, 64, Component.translatable(
                tab == Tab.BINDINGS && binaryOnly() ? "mi.plc.editor.bind_apply" : "mi.plc.editor.build"), this::saveAll);
        bx = addToolButton(bx, top, 54, Component.translatable("mi.plc.editor.copy_pkg"), () -> copy(false));
        bx = addToolButton(bx, top, 60, Component.translatable("mi.plc.editor.share_code"), () -> copy(true));
        addToolButton(bx, top, 41, Component.translatable("mi.plc.editor.paste"),
                () -> applyImportedText(minecraft.keyboardHandler.getClipboard()));
        addToolButton(x + w - 44, top, 44, Component.translatable("gui.back"), this::onClose);
        int row = top + 19;
        bx = x;
        for (Tab page : Tab.values()) {
            String key = switch (page) {
                case CODE -> "tab_code";
                case BINDINGS -> "tab_binds";
                case LIBRARY -> "tab_library";
            };
            var button = addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor." + key),
                    b -> {
                        saveCurrentEdit();
                        this.page = 0;
                        tab = page;
                        rebuildWidgets();
                    }).bounds(bx, row, 56, 16).build());
            button.active = tab != page && pendingImage == null;
            bx += 59;
        }
        if (basic()) {
            addToolButton(x + w - 70, row, 70, Component.translatable("mi.plc.editor.export"), this::exportImage);
        } else {
            int actionWidth = Math.min(70, (w - 180) / 2);
            addToolButton(x + w - 2 * actionWidth - 3, row, actionWidth, Component.translatable(
                    pendingImage == null ? "mi.plc.editor.export" : "gui.cancel"), this::exportOrCancel);
            addToolButton(x + w - actionWidth, row, actionWidth, Component.translatable(
                    pendingImage == null ? "mi.plc.editor.import" : "mi.plc.editor.burn_image"), this::importImage);
        }
        if (tab == Tab.CODE && !basic()) addLanguages(x, row + 19, w);
        int bodyY = bodyTop();
        int bodyH = height - bodyY - 30;
        paramBoxes.clear();
        editor = null;

        if (tab == Tab.CODE) {
            int gutterW = 28;
            editor = new CodeBox(font, x + gutterW, bodyY, w - gutterW, bodyH,
                    Component.translatable(meta().getBoolean("binary_only") ? "mi.plc.no_source" : "mi.plc.hint"));
            editor.setCharacterLimit(ProgramCardItem.MAX_LENGTH);
            editor.setValue(sourceText);
            editor.active = sourceLoaded && pendingImage == null;
            addRenderableWidget(editor);
        } else if (tab == Tab.BINDINGS) {
            ProgramPackage pkg = bindingPage();
            List<ProgramPackage.DeviceInfo> devs = networkDevices();
            paginate(x, bodyY, w, bodyH, pkg.binds().size() + pkg.params().size());
            int ry = bodyY + 4;
            int index = 0;
            for (ProgramPackage.BindSpec b : pkg.binds()) {
                if (index++ < pageStart) continue;
                if (index > pageEnd) break;
                String cur = draftBindings.getOrDefault(b.alias(), "");
                String labelText = cur.isEmpty() ? Component.translatable("mi.plc.editor.unbound").getString() : cur;
                addRenderableWidget(Button.builder(Component.literal(labelText), btn -> {
                    List<String> options = new ArrayList<>();
                    for (ProgramPackage.DeviceInfo d : devs) {
                        if (ProgramPackage.matchesType(d.type(), b.type())) options.add(d.label());
                    }
                    if (!options.isEmpty()) {
                        int idx = options.indexOf(draftBindings.getOrDefault(b.alias(), ""));
                        String next = options.get((idx + 1) % options.size());
                        draftBindings.put(b.alias(), next);
                        collectParamBoxes();
                        rebuildWidgets();
                    }
                }).bounds(x + Math.min(190, w / 2), ry, Math.min(140, w / 2), 16).build());
                ry += 20;
            }
            for (ProgramPackage.ParamSpec p : pkg.params()) {
                if (index++ < pageStart) continue;
                if (index > pageEnd) break;
                EditBox eb = new EditBox(font, x + Math.min(190, w / 2), ry, 100, 16, Component.literal(p.name()));
                double val = draftParams.getOrDefault(p.name(), p.defaultValue());
                eb.setValue(Double.toString(val));
                paramBoxes.put(p.name(), addRenderableWidget(eb));
                ry += 20;
            }
            addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor.apply_binds"), btn -> {
                collectParamBoxes();
                saveAll();
            }).bounds(x, Math.min(ry + 6, bodyY + bodyH - 18), 110, 16).build());
        } else if (tab == Tab.LIBRARY) {
            if (!libraryRequested) {
                libraryRequested = true;
                ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_LIBRARY, "");
            }
            paginate(x, bodyY, w, bodyH, library.size());
            int ry = bodyY + 4;
            for (PlcLibrary.ClientMeta entry : library.subList(pageStart, pageEnd)) {
                addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor.load"), b -> {
                    ProgramTransferPayloads.sendToServer(parent.getMenu().containerId,
                            ProgramTransferPayloads.C2S_REQUEST_LIBRARY_BODY, entry.id().toString());
                }).bounds(x + w - 114, ry, 52, 16).build());
                addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor.to_card"), b -> {
                    ProgramTransferPayloads.sendToServer(parent.getMenu().containerId,
                            ProgramTransferPayloads.C2S_WRITE_LIBRARY_TO_CARD, entry.id().toString());
                }).bounds(x + w - 58, ry, 56, 16).build());
                ry += 20;
            }
        }
    }

    private final FirmwareTransfer.Receiver download = new FirmwareTransfer.Receiver();
    private boolean exporting, installingImage;
    private byte[] pendingImage;

    private void exportOrCancel() {
        if (pendingImage == null) exportImage();
        else if (!saving) {
            pendingImage = null;
            setStatus("", 0xFFAAAAAA);
            rebuildWidgets();
        }
    }

    private void exportImage() {
        if (saving || exporting || pendingImage != null) return;
        exporting = true;
        ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_EXPORT, "");
    }

    public void receiveImage(FirmwareTransfer.Download packet) {
        if (!exporting) return;
        try {
            byte[] image = download.accept(packet.id(), packet.index(), packet.length(), packet.bytes());
            if (image == null) return;
            exporting = false;
            Mirm.read(image);
            Path dir = minecraft.gameDirectory.toPath().resolve("mi-plc");
            Files.createDirectories(dir);
            if (Files.isSymbolicLink(dir)) throw new java.io.IOException("mi-plc");
            String name = "plc-" + Binary.digest(image).substring(0, 16) + ".mirm";
            Path target = dir.resolve(name);
            try {
                Files.write(target, image, java.nio.file.StandardOpenOption.CREATE_NEW);
            } catch (java.nio.file.FileAlreadyExistsException exists) {
                if (!Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        || Files.size(target) != image.length || !java.util.Arrays.equals(image, readImage(target))) throw exists;
            }
            setStatus(Component.translatable("mi.plc.editor.exported", "mi-plc/" + name).getString(), 0xFF55FF55);
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            exporting = false;
            setStatus(Component.translatable("mi.plc.editor.export_failed").getString(), 0xFFFF7777);
        }
    }

    private static byte[] readImage(Path file) throws java.io.IOException {
        try (var stream = Files.newInputStream(file)) {
            byte[] image = stream.readNBytes(FirmwareTransfer.LIMIT + 1);
            if (image.length > FirmwareTransfer.LIMIT) throw new IllegalArgumentException("IMAGE_LENGTH");
            Mirm.read(image);
            return image;
        }
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (basic() || saving || exporting || !sourceLoaded) return;
        pendingImage = null;
        saveCurrentEdit();
        try {
            if (files.size() != 1 || !Files.isRegularFile(files.getFirst())
                    || !files.getFirst().getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mirm"))
                throw new IllegalArgumentException("MIRM");
            pendingImage = readImage(files.getFirst());
            tab = Tab.CODE;
            setStatus(Component.translatable("mi.plc.editor.confirm_image", pendingImage.length).getString(), 0xFFFFCC55);
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            setStatus(Component.translatable("mi.plc.rom.invalid").getString(), 0xFFFF7777);
        }
        rebuildWidgets();
    }

    private void importImage() {
        if (saving || exporting) return;
        if (pendingImage == null) {
            setStatus(Component.translatable("mi.plc.editor.drop").getString(), 0xFFDDDDDD);
            return;
        }
        saving = installingImage = true;
        FirmwareTransfer.send(null, parent.getMenu().containerId, pendingImage);
        setStatus(Component.translatable("mi.plc.editor.building").getString(), 0xFFAAAAAA);
    }

    private static String cpuLabel(String id) {
        return id.toUpperCase(java.util.Locale.ROOT).replace("_1", " I").replace("_2", " II").replace("_3", " III");
    }

    private boolean basic() { return "basic".equals(meta().getString("target")); }

    private int bodyTop() {
        return tab == Tab.CODE && !basic() ? 65 : 46;
    }

    private void addLanguages(int x, int y, int width) {
        var languages = List.of(SourceLanguage.MIXED, SourceLanguage.LADDER, SourceLanguage.FBD, SourceLanguage.SFC,
                SourceLanguage.ST, SourceLanguage.RISC_ASM, SourceLanguage.CISC_ASM);
        SourceLanguage selected;
        try {
            selected = ProgramPackage.parse(sourceText).sourceLanguage();
        } catch (IllegalArgumentException bad) {
            selected = null;
        }
        int extra = Math.max(0, (width - 272) / languages.size());
        for (var lang : languages) {
            Component label = switch (lang) {
                case MIXED -> Component.translatable("mi.plc.editor.mixed");
                case RISC_ASM -> Component.literal("RISC ASM");
                case CISC_ASM -> Component.literal("CISC ASM");
                default -> Component.literal(lang.extension().toUpperCase(java.util.Locale.ROOT));
            };
            int size = (lang.assembly() ? 58 : lang == SourceLanguage.MIXED ? 36 : 27) + extra;
            var button = addRenderableWidget(Button.builder(label, b -> selectLanguage(lang))
                    .bounds(x, y, size, 16).build());
            button.active = sourceLoaded && pendingImage == null && selected != lang;
            x += size + 2;
        }
    }

    private void selectLanguage(SourceLanguage lang) {
        if (!sourceLoaded) return;
        try {
            String current = currentSource();
            boolean generated = current.equals(generatedTemplate);
            if (generated && !lang.assembly()) current = beforeTemplate;
            String next = ProgramPackage.selectLanguage(current, lang);
            if (lang.assembly() && (generated || current.lines().allMatch(s -> s.isBlank() || s.stripLeading().startsWith("#")))) {
                if (!generated) beforeTemplate = current;
                generatedTemplate = next;
            } else generatedTemplate = null;
            sourceText = next;
            rebuildWidgets();
            String cpu = meta().getString("cpu");
            boolean mismatch = lang.assembly() && !cpu.isEmpty() && !cpu.startsWith(lang.isaId());
            setStatus(mismatch ? Component.translatable("mi.plc.editor.mismatch", cpuLabel(cpu)).getString() : "", 0xFFFFAA55);
        } catch (IllegalArgumentException invalid) {
            setStatus(invalid.getMessage(), 0xFFFF5555);
        }
    }

    private void copy(boolean shareCode) {
        if (!sourceLoaded) return;
        try {
            saveCurrentEdit();
            if (binaryOnly()) {
                setStatus(Component.translatable("mi.plc.no_source").getString(), 0xFFFFAA55);
                return;
            }
            String text = ProgramPackage.exportWithBindings(sourceText, meta().getString("target"), draftBindings, draftParams);
            minecraft.keyboardHandler.setClipboard(shareCode ? ProgramPackage.encodeShareCode(text) : text);
            setStatus(Component.translatable(shareCode ? "mi.plc.editor.copied_code" : "mi.plc.editor.copied")
                    .getString(), 0xFF55FF55);
        } catch (IllegalArgumentException invalid) {
            setStatus(invalid.getMessage(), 0xFFFF5555);
        }
    }

    @Override
    public void resize(net.minecraft.client.Minecraft client, int width, int height) {
        saveCurrentEdit();
        super.resize(client, width, height);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (pendingImage != null && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            exportOrCancel();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_S && hasControlDown()) {
            saveAll();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private int addToolButton(int x, int y, int w, Component label, Runnable action) {
        addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 16).build());
        return x + w + 3;
    }

    private void saveCurrentEdit() {
        if (editor != null) sourceText = editor.getValue();
        collectParamBoxes();
    }

    private void collectParamBoxes() {
        invalidParam = false;
        for (var e : paramBoxes.entrySet()) {
            try {
                double value = Double.parseDouble(e.getValue().getValue().strip());
                if (!Double.isFinite(value)) invalidParam = true;
                else draftParams.put(e.getKey(), value);
            } catch (NumberFormatException invalid) {
                invalidParam = true;
            }
        }
    }

    private String currentSource() {
        return editor != null ? editor.getValue() : sourceText;
    }

    private void saveAll() {
        if (!sourceLoaded || saving || exporting || pendingImage != null) return;
        try {
            saveCurrentEdit();
            if (binaryOnly() && (tab != Tab.BINDINGS || bindingPage().binds().isEmpty())) {
                setStatus(Component.translatable("mi.plc.no_source").getString(), 0xFFFFAA55);
                return;
            }
            if (invalidParam) {
                setStatus(Component.translatable("mi.plc.editor.invalid_param").getString(), 0xFFFF5555);
                return;
            }
            var draft = new ProgramHost.Draft(sourceText, draftBindings, draftParams);
            ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_INSTALL, draft.encode());
            saving = true;
            setStatus(Component.translatable("mi.plc.editor.building").getString(), 0xFFAAAAAA);
        } catch (IllegalArgumentException invalid) {
            setStatus(invalid.getMessage(), 0xFFFF5555);
        }
    }

    public void receiveResult(String error) {
        if (!saving && !exporting) return;
        saving = exporting = false;
        if (installingImage && error.isEmpty()) {
            sourceText = "";
            draftBindings.clear();
            draftParams.clear();
            pendingImage = null;
            tab = Tab.CODE;
            rebuildWidgets();
        }
        installingImage = false;
        if (error.isEmpty()) {
            generatedTemplate = null;
            setStatus(Component.translatable(tab == Tab.BINDINGS && binaryOnly()
                    ? "mi.plc.editor.bound" : "mi.plc.editor.saved").getString(), 0xFF55FF55);
        } else {
            if (error.startsWith("asm.target") || error.startsWith("POST_04_ARCH"))
                error = Component.translatable("mi.plc.editor.mismatch", cpuLabel(meta().getString("cpu"))).getString();
            if ("NO_IMAGE".equals(error)) error = Component.translatable("mi.plc.editor.empty").getString();
            setStatus(Component.translatable("mi.plc.editor.failed", error).getString(), 0xFFFF7777);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int w = Math.min(width - 20, 560);
        int x = (width - w) / 2;
        int bodyY = bodyTop();
        int bodyH = height - bodyY - 30;

        if (tab == Tab.CODE) {
            // 左侧行号栏（含编译错误行标红）
            g.fill(x, bodyY, x + 26, bodyY + bodyH, 0xCC1E1E1E);
            Set<Integer> errs = errorLines();
            int scroll = editor.scroll();
            int first = scroll / 9;
            int last = Math.min(first + bodyH / 9, editor.numbers.size());
            for (int i = first; i < last; i++) {
                int ln = editor.numbers.get(i);
                if (ln == 0) continue;
                int ly = bodyY + 4 + i * 9 - scroll;
                if (ly < bodyY || ly + 8 > bodyY + bodyH) continue;
                if (errs.contains(ln)) g.fill(x, ly - 1, x + 26, ly + 8, 0x88AA2222);
                g.drawString(font, Integer.toString(ln), x + 3, ly, errs.contains(ln) ? 0xFFFF7777 : 0xFF888888, false);
            }
        } else if (tab == Tab.BINDINGS) {
            ProgramPackage pkg = bindingPage();
            List<ProgramPackage.DeviceInfo> devs = networkDevices();
            int ry = bodyY + 8;
            int index = 0;
            for (ProgramPackage.BindSpec b : pkg.binds()) {
                if (index++ < pageStart) continue;
                if (index > pageEnd) break;
                String mapped = draftBindings.getOrDefault(b.alias(), "");
                boolean badType = false;
                for (ProgramPackage.DeviceInfo d : devs) {
                    if (d.label().equals(mapped) && !ProgramPackage.matchesType(d.type(), b.type())) badType = true;
                }
                int col = badType ? 0xFFFF5555 : 0xFFE0E0E0;
                g.drawString(font, font.plainSubstrByWidth(b.alias() + " (" + b.type() + ")", Math.min(184, w / 2 - 6)), x + 2, ry, col, false);
                if (w > 350 && !b.description().isEmpty()) {
                    g.drawString(font, font.plainSubstrByWidth(b.description(), w - 342), x + 338, ry, 0xFFAAAAAA, false);
                }
                ry += 20;
            }
            for (ProgramPackage.ParamSpec p : pkg.params()) {
                if (index++ < pageStart) continue;
                if (index > pageEnd) break;
                g.drawString(font, p.name() + " :=", x + 2, ry, 0xFF99DDFF, false);
                if (w > 304 && !p.description().isEmpty()) {
                    g.drawString(font, font.plainSubstrByWidth(p.description(), w - 304), x + 300, ry, 0xFFAAAAAA, false);
                }
                ry += 20;
            }
        } else if (tab == Tab.LIBRARY) {
            int ry = bodyY + 8;
            int shown = 0;
            for (PlcLibrary.ClientMeta entry : library.subList(pageStart, pageEnd)) {
                String title = entry.name() + " [" + entry.license() + "]" + (entry.author().isEmpty() ? "" : " - " + entry.author());
                g.drawString(font, font.plainSubstrByWidth(title, w - 120), x + 2, ry, 0xFFE0E0E0, false);
                ry += 20;
                shown++;
            }
            if (shown == 0) {
                g.drawString(font, Component.translatable("mi.plc.editor.library_empty"), x + 4, bodyY + 8, 0xFFAAAAAA, false);
            }
        }

        CompoundTag data = meta();
        String cpu = data.getString("cpu");
        int line = height - 25;
        String cost = data.getInt("scan_used") + "/" + data.getInt("scan_cap") + " cyc";
        String stats = basic() ? "BASIC   ROM " + data.getInt("rom_used") + "/16384 B   "
                + data.getInt("cost") + "/" + data.getInt("limit") + " cyc"
                : cpuLabel(cpu) + "   ROM " + data.getInt("rom_used") + "/"
                + data.getInt("rom_cap") + " B   " + cost;
        g.drawString(font, font.plainSubstrByWidth(stats, tab == Tab.CODE ? w - 78 : w), x, line, 0xFFCCCCCC, false);
        String status = statusMsg;
        int color = statusColor;
        if (status.isEmpty()) {
            String fault = data.getString("fault");
            if (fault.isEmpty()) fault = data.getString("bind_fault");
            status = fault;
            color = 0xFFFFAA55;
        }
        if (status.isEmpty() && !basic()) {
            status = "RAM " + data.getInt("ram_used") + "/" + data.getInt("ram_cap") + " B   "
                    + Component.translatable("mi.plc.stack_peak").getString() + " " + data.getInt("stack_peak")
                    + " B   " + Math.round(data.getDouble("power")) + " W";
            color = 0xFFBBBBBB;
        }
        int left = w;
        g.drawString(font, font.plainSubstrByWidth(status, left), x, line + 11, color, false);
        if (font.width(status) > left && mouseY >= line + 9) {
            g.renderComponentTooltip(font, List.of(Component.literal(status)), mouseX, mouseY);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

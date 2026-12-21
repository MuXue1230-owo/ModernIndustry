package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.bios.BoardBios;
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
import java.util.List;
import java.util.Map;

/**
 * PLC / 工厂中控 / 基础控制器的全屏 32,000 字编辑器（设计规格 §3.4.2 / §3.4.4）：
 * <ul>
 *   <li>复用 {@link PlcDiagramScreen} 模式，不关闭服务端 {@code DeviceMenu}；</li>
 *   <li>支持行号、编译错误行标红、复制程序包、复制 {@code MIPLC1:} 分享码、剪贴板粘贴自动匹配绑定；</li>
 *   <li>内置「绑定与参数」和「数据包程序库」切页，支持按需拉取库条目或写入手持程序卡。</li>
 * </ul>
 */
public class PlcEditorScreen extends Screen {
    private enum Tab { CODE, BINDINGS, LIBRARY, HEADERS }

    private final DeviceScreen parent;
    private final boolean bios;
    private Tab tab = Tab.CODE;
    private static final int GUTTER = 34;
    private CodeBox editor, headerView;
    private CompoundTag pendingHeader;

    /** Keep logical line numbers aligned with vanilla wrapping and scrolling. */
    private static final class CodeBox extends MultiLineEditBox {
        private record Row(int start, int end, int line) {}
        private final List<Row> rows = new ArrayList<>();
        private final List<Integer> lineStarts = new ArrayList<>();
        private final net.minecraft.client.gui.Font face;

        CodeBox(net.minecraft.client.gui.Font font, int x, int y, int width, int height, Component hint) {
            super(font, x, y, width, height, hint, hint);
            face = font;
            setValueListener(text -> {
                rows.clear();
                lineStarts.clear();
                if (!text.isEmpty()) {
                    font.getSplitter().splitLines(text, width - totalInnerPadding(), net.minecraft.network.chat.Style.EMPTY,
                            false, (style, start, end) -> {
                                if (start == 0 || text.charAt(start - 1) == '\n') lineStarts.add(start);
                                rows.add(new Row(start, end, lineStarts.size()));
                            });
                }
                if (text.isEmpty() || text.endsWith("\n")) {
                    lineStarts.add(text.length());
                    rows.add(new Row(text.length(), text.length(), lineStarts.size()));
                }
            });
        }

        void open(String source) {
            setValue(source);
            // Vanilla sets the caret and scroll position to EOF. Page Up seeks to the first character.
            if (!source.isEmpty()) keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP, 0, 0);
        }

        private int offset(int line, int column) {
            int limit = line < lineStarts.size() ? lineStarts.get(line) - 1 : getValue().length();
            return Math.min(limit, lineStarts.get(line - 1) + Math.clamp(column - 1, 0, ProgramCardItem.MAX_LENGTH));
        }

        private int xAt(Row row, int position) {
            return getX() + innerPadding() + face.width(getValue().substring(row.start(), Math.min(position, row.end())));
        }

        void reveal(CompoundTag diagnostic) {
            int line = diagnostic.getInt("line");
            if (line < 1 || line > lineStarts.size()) return;
            int position = offset(line, diagnostic.getInt("column"));
            int row = 0;
            while (row + 1 < rows.size() && rows.get(row + 1).start() <= position) row++;
            setScrollAmount(row * 9 - getHeight() / 2.0 + innerPadding());
            // Move the vanilla caret using the same wrapped row as the marker.
            if (active) mouseClicked(xAt(rows.get(row), position),
                    getY() + innerPadding() + row * 9 + 4 - scrollAmount(), 0);
        }

        void drawMargin(GuiGraphics g, CompoundTag diagnostic) {
            int x = getX() - GUTTER;
            int top = getY(), bottom = top + getHeight();
            g.fill(x, top, getX() - 2, bottom, 0xCC1E1E1E);
            int error = diagnostic == null ? 0 : diagnostic.getInt("line");
            int scroll = (int) scrollAmount();
            int first = scroll / 9, last = Math.min(rows.size(), first + getHeight() / 9 + 2);
            for (int i = first; i < last; i++) {
                var row = rows.get(i);
                int y = top + innerPadding() + i * 9 - scroll;
                if (y < top || y + 8 > bottom) continue;
                boolean marked = row.line() == error;
                if (marked) {
                    g.fill(x, y - 1, getX() - 2, y + 8, 0xCC842929);
                    int start = offset(error, diagnostic.getInt("column"));
                    int end = offset(error, diagnostic.getInt("end_column"));
                    if (start <= row.end() && (end > row.start() || start == row.start())) {
                        int left = xAt(row, Math.max(start, row.start()));
                        int right = Math.max(left + 3, xAt(row, Math.max(end, row.start())));
                        g.fill(left, y + 8, Math.min(getX() + getWidth() - 1, right), y + 9, 0xFFFF7777);
                    }
                }
                if (i > 0 && rows.get(i - 1).line() == row.line()) continue;
                String number = Integer.toString(row.line());
                g.drawString(face, number, getX() - 4 - face.width(number), y, marked ? 0xFFFFA0A0 : 0xFFAAAAAA, false);
            }
        }
    }
    private String sourceText = "";
    private String generatedTemplate;
    private String beforeTemplate;
    private boolean sourceLoaded, requestedSource, saving, invalidParam;
    private String statusMsg = "";
    private long statusUntil;
    private boolean transientSuccess;
    private int statusColor = 0xFFAAAAAA;

    private final Map<String, String> draftBindings = new LinkedHashMap<>();
    private final Map<String, Double> draftParams = new LinkedHashMap<>();
    private final Map<String, EditBox> paramBoxes = new LinkedHashMap<>();

    public PlcEditorScreen(DeviceScreen parent) { this(parent, false); }

    PlcEditorScreen(DeviceScreen parent, boolean bios) {
        super(Component.translatable(bios ? "mi.plc.bios.title" : "mi.plc.editor_title"));
        this.parent = parent;
        this.bios = bios;
    }

    boolean bios() { return bios; }

    private void diagnosticExample() {
        if (!sourceLoaded || saving || pendingImage != null) return;
        var cpu = java.util.Arrays.stream(CpuModel.values()).filter(m -> m.id.equals(meta().getString("cpu"))).findFirst();
        if (cpu.isEmpty()) {
            setStatus("POST_01_NO_CPU", 0xFFFFAA55);
            return;
        }
        saveCurrentEdit();
        var example = BoardBios.diagnosticSource(cpu.get().hardware);
        Runnable load = () -> {
            sourceText = headers.load(example);
            generatedTemplate = null;
            tab = Tab.CODE;
            headers.close();
            rebuildWidgets();
            setStatus(Component.translatable("mi.plc.bios.draft").getString(), 0xFFFFD67B);
        };
        if (sourceText.isBlank() || sourceText.equals(generatedTemplate)) load.run();
        else minecraft.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirm -> {
            minecraft.setScreen(this);
            if (confirm) load.run();
        }, Component.translatable("mi.plc.bios.example"), Component.translatable("mi.plc.bios.replace")));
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

    private ListTag diagnostics() {
        return meta().getList(bios ? "bios_errors" : "errors", Tag.TAG_COMPOUND);
    }

    private CompoundTag diagnostic() {
        if (!sourceLoaded || pendingImage != null) return null;
        ListTag list = diagnostics();
        for (int i = 0; i < list.size(); i++) {
            var entry = list.getCompound(i);
            if (entry.getInt("line") > 0 && (!entry.contains("project")
                    || headers.matches(currentSource(), entry.getString("project")))) return entry;
        }
        return null;
    }

    private static boolean sameHeader(CompoundTag error, PlcHeaderDraft.Entry entry) {
        return error != null && entry != null && entry.name().equals(error.getString("source"))
                && entry.digest().equals(error.getString("digest"));
    }

    private boolean binaryOnly() {
        return sourceText.isBlank() && (bios ? meta().getInt("bios_used") > 0 : meta().getBoolean("binary_only"));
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
        if (bios) return;
        draftBindings.clear();
        CompoundTag b = meta().getCompound("bindings");
        for (String k : b.getAllKeys()) draftBindings.put(k, b.getString(k));
        draftParams.clear();
        CompoundTag p = meta().getCompound("params");
        for (String k : p.getAllKeys()) draftParams.put(k, p.getDouble(k));
    }

    public void receiveSource(String full) {
        if (sourceLoaded || full == null || full.length() > ProgramCardItem.MAX_LENGTH) return;
        try {
            sourceText = headers.load(full);
        } catch (IllegalArgumentException invalid) {
            sourceText = full;
            setStatus(invalid.getMessage(), 0xFFFF7777);
        }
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
            this.sourceText = headers.load(decoded);
            this.sourceLoaded = true;
            if (editor != null) editor.open(sourceText);
            ProgramPackage pkg = ProgramPackage.parse(decoded);
            draftBindings.clear();
            draftBindings.putAll(ProgramPackage.autoMatch(pkg.binds(), networkDevices()));
            draftParams.clear();
            for (ProgramPackage.ParamSpec p : pkg.params()) draftParams.put(p.name(), p.defaultValue());
            showSuccess(Component.translatable("mi.plc.editor.pasted"));
            if (!bios && (!pkg.binds().isEmpty() || !pkg.params().isEmpty())) {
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
        this.statusUntil = net.minecraft.Util.getMillis() + 2200;
        this.transientSuccess = false;
    }

    private void showSuccess(Component message) {
        setStatus(message.getString(), 0xFF55FF55);
        transientSuccess = true;
    }

    @Override
    protected void init() {
        if (!sourceLoaded && !requestedSource) {
            requestedSource = true;
            syncDraftsFromMeta();
            ProgramTransferPayloads.sendToServer(parent.getMenu().containerId,
                    bios ? ProgramTransferPayloads.C2S_REQUEST_BIOS : ProgramTransferPayloads.C2S_REQUEST_SOURCE, "");
        }
        int w = Math.min(width - 20, 560);
        int x = (width - w) / 2;
        int top = 7;
        int bx = addToolButton(x, top, 64, Component.translatable(
                bios ? "mi.plc.bios.build" : tab == Tab.BINDINGS && binaryOnly()
                        ? "mi.plc.editor.bind_apply" : "mi.plc.editor.build"), this::saveAll);
        bx = addToolButton(bx, top, 54, Component.translatable("mi.plc.editor.copy_pkg"), () -> copy(false));
        bx = addToolButton(bx, top, 60, Component.translatable("mi.plc.editor.share_code"), () -> copy(true));
        addToolButton(bx, top, 41, Component.translatable("mi.plc.editor.paste"),
                () -> applyImportedText(minecraft.keyboardHandler.getClipboard()));
        addToolButton(x + w - 44, top, 44, Component.translatable("gui.back"), this::onClose);
        int row = top + 19;
        bx = x;
        int tabs = basic() ? 3 : 4;
        int tabWidth = Math.min(56, (w - (basic() ? 76 : 106)) / tabs - 3);
        for (Tab page : Tab.values()) {
            if (basic() && page == Tab.HEADERS || bios && (page == Tab.BINDINGS || page == Tab.LIBRARY)) continue;
            String key = switch (page) {
                case CODE -> "tab_code";
                case BINDINGS -> "tab_binds";
                case LIBRARY -> "tab_library";
                case HEADERS -> "tab_headers";
            };
            int size = page == Tab.CODE && !basic() && w < 350 ? tabWidth - 13 : tabWidth;
            var button = addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor." + key),
                    b -> {
                        saveCurrentEdit();
                        this.page = 0;
                        pendingHeader = null;
                        headers.close();
                        tab = page;
                        if (page == Tab.HEADERS) requestHeaders();
                        rebuildWidgets();
                    }).bounds(bx, row, size, 16).build());
            button.active = tab != page && pendingImage == null;
            bx += size + 3;
        }
        if (bios) {
            bx = addToolButton(bx, row, Math.min(88, x + w - bx - 138),
                    Component.translatable("mi.plc.bios.example"), this::diagnosticExample);
        }
        if (basic()) {
            addToolButton(x + w - 70, row, 70, Component.translatable("mi.plc.editor.export"), this::exportImage);
        } else {
            int actionWidth = Math.min(70, (x + w - bx - 3) / 2);
            addToolButton(x + w - 2 * actionWidth - 3, row, actionWidth, Component.translatable(
                    pendingImage == null ? "mi.plc.editor.export" : "gui.cancel"), this::exportOrCancel);
            addToolButton(x + w - actionWidth, row, actionWidth, Component.translatable(
                    pendingImage == null ? "mi.plc.editor.import" : "mi.plc.editor.burn_image"), this::importImage);
        }
        if (tab == Tab.CODE && !basic()) addLanguages(x, row + 19, w);
        int bodyY = bodyTop();
        int bodyH = height - bodyY - footerHeight();
        paramBoxes.clear();
        editor = headerView = null;

        if (tab == Tab.CODE) {
            editor = new CodeBox(font, x + GUTTER, bodyY, w - GUTTER, bodyH,
                    Component.translatable(binaryOnly() ? "mi.plc.no_source" : bios ? "mi.plc.bios.hint" : "mi.plc.hint"));
            editor.setCharacterLimit(ProgramCardItem.MAX_LENGTH);
            editor.open(sourceText);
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
        } else if (tab == Tab.HEADERS) {
            headerWidgets(x, bodyY, w, bodyH);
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

    private final PlcHeaderDraft headers = new PlcHeaderDraft();

    private void requestHeaders() {
        headers.close();
        ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_HEADERS, "");
    }

    private void showHeader(PlcHeaderDraft.Entry entry) {
        headers.view(entry);
        if (headers.preview == null) ProgramTransferPayloads.sendToServer(parent.getMenu().containerId,
                ProgramTransferPayloads.C2S_HEADER_BODY, entry.name());
        rebuildWidgets();
    }

    private void locateHeader(CompoundTag error) {
        if (error.equals(diagnostic())) {
            for (var entry : headers.entries()) {
                if (sameHeader(error, entry)) {
                    showHeader(entry);
                    return;
                }
            }
        }
        setStatus(Component.translatable("mi.plc.editor.source_changed").getString(), 0xFFFFAA55);
        rebuildWidgets();
    }

    public void receiveHeaders(String index) {
        headers.server(index);
        var requested = pendingHeader;
        pendingHeader = null;
        if (tab != Tab.HEADERS) return;
        if (requested != null) locateHeader(requested);
        else rebuildWidgets();
    }

    public void receiveHeader(String body) {
        if (tab != Tab.HEADERS || headers.viewing == null) return;
        if (!headers.receive(body)) {
            setStatus(Component.translatable("mi.plc.editor.header_changed").getString(), 0xFFFFAA55);
            requestHeaders();
        }
        rebuildWidgets();
    }

    private void headerWidgets(int x, int y, int w, int h) {
        if (headers.viewing != null) {
            addToolButton(x, y, 47, Component.translatable("gui.back"), () -> {
                headers.close();
                rebuildWidgets();
            });
            if (headers.preview == null) return;
            addToolButton(x + w - 50, y, 50, Component.translatable("mi.plc.editor.header_copy"), () -> {
                minecraft.keyboardHandler.setClipboard(headers.preview);
                showSuccess(Component.translatable("mi.plc.editor.header_copied"));
            });
            var view = new CodeBox(font, x + GUTTER, y + 21, w - GUTTER, h - 21, Component.empty());
            headerView = view;
            view.setCharacterLimit(io.github.muxue1230.mi.plc.c.CHeaders.MAX_FILE);
            view.open(headers.preview);
            view.active = false;
            var error = diagnostic();
            if (sameHeader(error, headers.viewing)) view.reveal(error);
            addRenderableWidget(view);
            return;
        }
        addToolButton(x + w - 53, y, 53, Component.translatable("mi.plc.editor.refresh"), this::requestHeaders);
        paginate(x, y + 20, w, h - 20, headers.entries().size());
        int row = y + 23;
        for (var entry : headers.entries().subList(pageStart, pageEnd)) {
            var include = addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor.header_use"), b -> {
                try {
                    sourceText = headers.include(sourceText, entry);
                    generatedTemplate = null;
                    tab = Tab.CODE;
                    rebuildWidgets();
                } catch (IllegalArgumentException tooLarge) {
                    setStatus(tooLarge.getMessage(), 0xFFFF7777);
                }
            }).bounds(x + w - 116, row, 48, 16).build());
            include.active = sourceLoaded && !saving;
            addToolButton(x + w - 66, row, 43, Component.translatable("mi.plc.editor.header_view"), () -> showHeader(entry));
            if (entry.kind() == PlcHeaderDraft.Kind.LOCAL) {
                addToolButton(x + w - 21, row, 21, Component.literal("×"), () -> {
                    headers.remove(entry);
                    rebuildWidgets();
                });
            }
            row += 20;
        }
    }

    private void drawHeaders(GuiGraphics g, int x, int y, int w) {
        if (headers.viewing != null) {
            String title = headers.viewing.name() + "  " + headers.viewing.digest().substring(0, 12);
            g.drawString(font, font.plainSubstrByWidth(title, w - 110), x + 53, y + 4, 0xFFE0E0E0, false);
            return;
        }
        String hint = Component.translatable("mi.plc.editor.header_hint").getString();
        g.drawString(font, font.plainSubstrByWidth(hint, w - 60), x + 3, y + 4, 0xFFCCCCCC, false);
        int row = y + 27;
        for (var entry : headers.entries().subList(pageStart, pageEnd)) {
            String kind = switch (entry.kind()) {
                case SHARED -> "header_shared";
                case LOCAL -> "header_local";
                case STANDARD -> "header_builtin";
            };
            int color = switch (entry.kind()) {
                case SHARED -> 0xFF77DDFF;
                case LOCAL -> 0xFFFFD67B;
                case STANDARD -> 0xFFA3E097;
            };
            String label = Component.translatable("mi.plc.editor." + kind).getString();
            g.drawString(font, label, x + 3, row, color, false);
            g.drawString(font, font.plainSubstrByWidth(entry.name(), w - 175), x + 51, row, 0xFFEEEEEE, false);
            row += 20;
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
        ProgramTransferPayloads.sendToServer(parent.getMenu().containerId,
                bios ? ProgramTransferPayloads.C2S_EXPORT_BIOS : ProgramTransferPayloads.C2S_EXPORT, "");
    }

    public void receiveImage(FirmwareTransfer.Download packet) {
        if (!exporting || FirmwareTransfer.isBios(packet.id()) != bios) return;
        try {
            byte[] image = download.accept(packet.id(), packet.index(), packet.length(), packet.bytes());
            if (image == null) return;
            exporting = false;
            Mirm.read(image);
            Path dir = minecraft.gameDirectory.toPath().resolve("mi-plc");
            Files.createDirectories(dir);
            if (Files.isSymbolicLink(dir)) throw new java.io.IOException("mi-plc");
            String name = (bios ? "bios-" : "plc-") + Binary.digest(image).substring(0, 16) + ".mirm";
            Path target = dir.resolve(name);
            try {
                Files.write(target, image, java.nio.file.StandardOpenOption.CREATE_NEW);
            } catch (java.nio.file.FileAlreadyExistsException exists) {
                if (!Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        || Files.size(target) != image.length || !java.util.Arrays.equals(image, readImage(target))) throw exists;
            }
            showSuccess(Component.translatable("mi.plc.editor.exported", "mi-plc/" + name));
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
        if (!files.isEmpty() && files.stream().allMatch(p -> p.getFileName() != null && p.getFileName().toString().endsWith(".h"))) {
            try {
                headers.attach(sourceText, files);
                tab = Tab.HEADERS;
                page = 0;
                requestHeaders();
                setStatus(Component.translatable("mi.plc.editor.header_attached", files.size()).getString(), 0xFFFFD67B);
            } catch (java.io.IOException | IllegalArgumentException invalid) {
                setStatus(Component.translatable("mi.plc.editor.header_error").getString(), 0xFFFF7777);
            }
            rebuildWidgets();
            return;
        }
        try {
            if (files.size() != 1 || !Files.isRegularFile(files.getFirst())
                    || !files.getFirst().getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mirm"))
                throw new IllegalArgumentException("MIRM");
            pendingImage = readImage(files.getFirst());
            tab = Tab.CODE;
            setStatus(Component.translatable(bios ? "mi.plc.bios.confirm" : "mi.plc.editor.confirm_image", pendingImage.length).getString(), 0xFFFFCC55);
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
        FirmwareTransfer.send(null, parent.getMenu().containerId, pendingImage, bios);
        setStatus(Component.translatable("mi.plc.editor.building").getString(), 0xFFAAAAAA);
    }

    private static String cpuLabel(String id) {
        return id.toUpperCase(java.util.Locale.ROOT).replace("_1", " I").replace("_2", " II").replace("_3", " III");
    }

    private boolean basic() { return "basic".equals(meta().getString("target")); }

    private int bodyTop() {
        return tab == Tab.CODE && !basic() ? 65 : 46;
    }

    private int footerHeight() { return basic() ? 30 : 41; }

    private void addLanguages(int x, int y, int width) {
        var languages = bios ? List.of(SourceLanguage.C, SourceLanguage.RISC_ASM, SourceLanguage.CISC_ASM)
                : List.of(SourceLanguage.MIXED, SourceLanguage.LADDER, SourceLanguage.FBD, SourceLanguage.SFC,
                SourceLanguage.ST, SourceLanguage.C, SourceLanguage.RISC_ASM, SourceLanguage.CISC_ASM);
        SourceLanguage selected;
        try {
            selected = ProgramPackage.parse(sourceText).sourceLanguage();
        } catch (IllegalArgumentException bad) {
            selected = null;
        }
        int extra = Math.max(0, width - (bios ? 139 : 285));
        int count = languages.size();
        for (var lang : languages) {
            Component label = switch (lang) {
                case MIXED -> Component.translatable("mi.plc.editor.mixed");
                case RISC_ASM -> Component.literal("RISC ASM");
                case CISC_ASM -> Component.literal("CISC ASM");
                default -> Component.literal(lang.extension().toUpperCase(java.util.Locale.ROOT));
            };
            int size = (lang.assembly() ? 55 : lang == SourceLanguage.MIXED ? 36 : 25) + extra / count;
            extra -= extra / count--;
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
            if (generated) current = beforeTemplate;
            if (bios && current.isBlank()) current = "#@target bios";
            String next = ProgramPackage.selectLanguage(current, lang);
            if ((lang.assembly() || lang == SourceLanguage.C) && (generated || current.lines().allMatch(s -> s.isBlank() || s.stripLeading().startsWith("#")))) {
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
            String text = ProgramPackage.exportWithBindings(sourceText, bios ? "bios" : meta().getString("target"), draftBindings, draftParams);
            text = headers.pack(text);
            minecraft.keyboardHandler.setClipboard(shareCode ? ProgramPackage.encodeShareCode(text) : text);
            showSuccess(Component.translatable(shareCode ? "mi.plc.editor.copied_code" : "mi.plc.editor.copied"));
        } catch (IllegalArgumentException invalid) {
            setStatus(invalid.getMessage(), 0xFFFF5555);
        }
    }

    @Override
    public void resize(net.minecraft.client.Minecraft client, int width, int height) {
        saveCurrentEdit();
        super.resize(client, width, height);
    }

    private void locateDiagnostic() {
        if (saving || exporting || pendingImage != null || !sourceLoaded) return;
        var error = diagnostic();
        if (error == null) {
            if (!diagnostics().isEmpty())
                setStatus(Component.translatable("mi.plc.editor.source_changed").getString(), 0xFFFFAA55);
            return;
        }
        saveCurrentEdit();
        if (invalidParam) {
            setStatus(Component.translatable("mi.plc.editor.invalid_param").getString(), 0xFFFF5555);
            return;
        }
        setStatus("", 0xFFFFAA55);
        pendingHeader = null;
        String file = error.getString("source");
        if (file.isEmpty()) {
            if (tab != Tab.CODE) {
                headers.close();
                tab = Tab.CODE;
                rebuildWidgets();
            }
            setFocused(editor);
            editor.reveal(error);
        } else if (!error.getString("digest").isEmpty()) {
            tab = Tab.HEADERS;
            if (file.contains(":")) {
                pendingHeader = error;
                requestHeaders();
                rebuildWidgets();
            } else locateHeader(error);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_F8) {
            locateDiagnostic();
            return true;
        }
        if (tab == Tab.HEADERS && headers.viewing != null && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            headers.close();
            rebuildWidgets();
            return true;
        }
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
            String packed = headers.pack(sourceText);
            if (bios) {
                if (!ProgramPackage.parse(packed).target().equals("bios")) {
                    setStatus(Component.translatable("mi.plc.bios.target").getString(), 0xFFFFAA55);
                    return;
                }
                ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_INSTALL_BIOS, packed);
            } else {
                var draft = new ProgramHost.Draft(packed, draftBindings, draftParams);
                ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_INSTALL, draft.encode());
            }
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
            sourceText = headers.load("");
            draftBindings.clear();
            draftParams.clear();
            pendingImage = null;
            tab = Tab.CODE;
            rebuildWidgets();
        }
        installingImage = false;
        if (error.isEmpty()) {
            generatedTemplate = null;
            showSuccess(Component.translatable(bios ? "mi.plc.bios.saved" : tab == Tab.BINDINGS && binaryOnly()
                    ? "mi.plc.editor.bound" : "mi.plc.editor.saved"));
        } else {
            if (error.startsWith("asm.target") || error.startsWith("POST_04_ARCH"))
                error = Component.translatable("mi.plc.editor.mismatch", cpuLabel(meta().getString("cpu"))).getString();
            if ("BIOS_SLOT_EMPTY".equals(error)) error = Component.translatable("mi.plc.bios.insert").getString();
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
        int bodyH = height - bodyY - footerHeight();

        var position = diagnostic();
        if (tab == Tab.CODE) {
            editor.drawMargin(g, position != null && position.getString("source").isEmpty() ? position : null);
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
        } else if (tab == Tab.HEADERS) {
            drawHeaders(g, x, bodyY, w);
            if (headerView != null) headerView.drawMargin(g, sameHeader(position, headers.viewing) ? position : null);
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
        int line = height - footerHeight() + 5;
        int widthForStats = w - (tab == Tab.CODE || headerView != null ? 78 : 0);
        String cpu = cpuLabel(data.getString("cpu"));
        String stats;
        String ram = "RAM " + data.getInt("ram_used") + "/" + data.getInt("ram_cap") + " B";
        boolean compact = false;
        if (basic()) {
            stats = "BASIC   ROM " + data.getInt("rom_used") + "/16384 B   "
                    + data.getInt("cost") + "/" + data.getInt("limit") + " cyc";
        } else {
            String bank = bios ? "bios_" : "rom_";
            String textKey = bios ? "bios_text" : "program_text";
            String text = data.contains(textKey) ? data.getInt(textKey) + " B" : "–";
            String label = bios ? "ROM[B]" : "ROM";
            stats = cpu + "   " + label + " " + data.getInt(bank + "used") + "/" + data.getInt(bank + "cap")
                    + " B   " + Component.translatable("mi.plc.user_text").getString() + " " + text;
            if (font.width(stats) > widthForStats) stats = stats.replace("   ", " ");
            String peak = Component.translatable("mi.plc.stack_peak").getString() + " "
                    + data.getInt(bios ? "bios_stack_peak" : "stack_peak") + " B";
            String run = bios ? data.contains("bios_cycles") ? "BIOS   " + data.getLong("bios_cycles") + " cyc   " + peak : ""
                    : data.getInt("scan_used") + "/" + data.getInt("scan_cap") + " cyc   " + peak
                    + "   " + Math.round(data.getDouble("power")) + " W";
            if (bios && (data.getBoolean("bios_waiting") || data.getInt("bios_frames") != 0)) {
                String key = data.getBoolean("bios_waiting") ? "mi.plc.bios.clock" : "mi.plc.bios.frames";
                run = Component.translatable(key, data.getInt("bios_frames")).getString() + "   " + run;
            }
            if (!bios) {
                compact = font.width(run + "   " + ram) > w;
                if (!compact) run += "   " + ram;
            }
            g.drawString(font, font.plainSubstrByWidth(run, w), x, line + 11, 0xFFBBBBBB, false);
            if (compact) run += "   " + ram;
            if (font.width(run) > w && mouseY >= line + 11 && mouseY < line + 21)
                g.renderComponentTooltip(font, List.of(Component.literal(run)), mouseX, mouseY);
        }
        g.drawString(font, font.plainSubstrByWidth(stats, widthForStats), x, line, 0xFFCCCCCC, false);
        if (font.width(stats) > widthForStats && mouseY >= line && mouseY < line + 10)
            g.renderComponentTooltip(font, List.of(Component.literal(stats)), mouseX, mouseY);
        if (!basic()) line += 11;
        boolean expired = net.minecraft.Util.getMillis() >= statusUntil;
        String status = transientSuccess && expired ? "" : statusMsg;
        int color = statusColor;
        if (position != null && !saving && !exporting && (status.isEmpty() || expired)) {
            String file = position.getString("source");
            String hint = file.isEmpty() || !position.getString("digest").isEmpty()
                    ? Component.translatable("mi.plc.editor.locate").getString() + "   " : "";
            status = hint + (file.isEmpty() ? "" : file + ":") + position.getInt("line") + ":"
                    + Math.max(1, position.getInt("column")) + "   " + position.getString("msg");
            color = 0xFFFF9999;
        }
        if (status.isEmpty()) {
            String fault = data.getString("fault");
            if (bios && !fault.startsWith("BIOS_")) fault = "";
            if (!bios && fault.isEmpty()) fault = data.getString("bind_fault");
            status = fault;
            color = 0xFFFFAA55;
        }
        if (status.isEmpty() && bios) {
            status = Component.translatable(data.getInt("bios_cap") == 0 ? "mi.plc.bios.insert" : "mi.plc.bios.hint").getString();
            color = 0xFFFFD67B;
        }
        if (status.isEmpty() && compact) {
            status = ram;
            color = 0xFFBBBBBB;
        }
        int left = w;
        g.drawString(font, font.plainSubstrByWidth(status, left), x, line + 11, color, false);
        if (font.width(status) > left && mouseY >= line + 11) {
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

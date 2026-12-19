package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.machines.control.plc.PlcLibrary;
import io.github.muxue1230.mi.machines.control.plc.ProgramHost;
import io.github.muxue1230.mi.machines.control.plc.ProgramPackage;
import io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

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
    private MultiLineEditBox editor;
    private String sourceText = "";
    private boolean sourceLoaded;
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

    private void syncDraftsFromMeta() {
        draftBindings.clear();
        CompoundTag b = meta().getCompound("bindings");
        for (String k : b.getAllKeys()) draftBindings.put(k, b.getString(k));
        draftParams.clear();
        CompoundTag p = meta().getCompound("params");
        for (String k : p.getAllKeys()) draftParams.put(k, p.getDouble(k));
    }

    public void receiveSource(String full) {
        this.sourceText = full == null ? "" : full;
        this.sourceLoaded = true;
        if (editor != null) editor.setValue(this.sourceText);
        syncDraftsFromMeta();
    }

    public void receiveLibraryBody(String body) {
        applyImportedText(body);
    }

    private void applyImportedText(String raw) {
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
        if (!sourceLoaded) {
            syncDraftsFromMeta();
            ProgramTransferPayloads.sendToServer(parent.getMenu().containerId, ProgramTransferPayloads.C2S_REQUEST_SOURCE, "");
        }
        int pad = 10;
        int w = Math.min(width - 20, 560);
        int x = (width - w) / 2;
        int yTop = 10;
        int bx = x;

        // 顶部工具栏
        bx = addToolButton(bx, yTop, 42, Component.translatable("mi.gui.save"), this::saveAll);
        bx = addToolButton(bx, yTop, 56, Component.translatable("mi.plc.editor.copy_pkg"), () -> {
            String text = currentSource();
            String exp = ProgramPackage.exportWithBindings(text, meta().getString("target"), draftBindings, draftParams);
            minecraft.keyboardHandler.setClipboard(exp);
            setStatus(Component.translatable("mi.plc.editor.copied").getString(), 0xFF55FF55);
        });
        bx = addToolButton(bx, yTop, 56, Component.translatable("mi.plc.editor.share_code"), () -> {
            String text = currentSource();
            String exp = ProgramPackage.exportWithBindings(text, meta().getString("target"), draftBindings, draftParams);
            minecraft.keyboardHandler.setClipboard(ProgramPackage.encodeShareCode(exp));
            setStatus(Component.translatable("mi.plc.editor.copied_code").getString(), 0xFF55FF55);
        });
        bx = addToolButton(bx, yTop, 40, Component.translatable("mi.plc.editor.paste"), () -> {
            String clip = minecraft.keyboardHandler.getClipboard();
            applyImportedText(clip);
        });
        bx = addToolButton(bx, yTop, 48, Component.translatable("mi.plc.editor.tab_code"), () -> {
            saveCurrentEdit();
            tab = Tab.CODE;
            rebuildWidgets();
        });
        bx = addToolButton(bx, yTop, 60, Component.translatable("mi.plc.editor.tab_binds"), () -> {
            saveCurrentEdit();
            tab = Tab.BINDINGS;
            rebuildWidgets();
        });
        bx = addToolButton(bx, yTop, 56, Component.translatable("mi.plc.editor.tab_library"), () -> {
            saveCurrentEdit();
            tab = Tab.LIBRARY;
            rebuildWidgets();
        });
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(x + w - 44, yTop, 44, 16).build());

        int bodyY = 32;
        int bodyH = height - 56;
        paramBoxes.clear();
        editor = null;

        if (tab == Tab.CODE) {
            int gutterW = 28;
            editor = new MultiLineEditBox(font, x + gutterW, bodyY, w - gutterW, bodyH,
                    Component.translatable("mi.plc.hint"), Component.translatable("mi.plc.hint"));
            editor.setCharacterLimit(ProgramCardItem.MAX_LENGTH);
            editor.setValue(sourceText);
            addRenderableWidget(editor);
        } else if (tab == Tab.BINDINGS) {
            ProgramPackage pkg = ProgramPackage.parse(sourceText);
            List<ProgramPackage.DeviceInfo> devs = networkDevices();
            int ry = bodyY + 4;
            for (ProgramPackage.BindSpec b : pkg.binds()) {
                if (ry > bodyY + bodyH - 24) break;
                String cur = draftBindings.getOrDefault(b.alias(), "");
                String labelText = cur.isEmpty() ? "<unbound>" : cur;
                addRenderableWidget(Button.builder(Component.literal(labelText), btn -> {
                    List<String> options = new ArrayList<>();
                    for (ProgramPackage.DeviceInfo d : devs) {
                        if (ProgramPackage.matchesType(d.type(), b.type())) options.add(d.label());
                    }
                    if (options.isEmpty()) {
                        for (ProgramPackage.DeviceInfo d : devs) options.add(d.label());
                    }
                    if (!options.isEmpty()) {
                        int idx = options.indexOf(draftBindings.getOrDefault(b.alias(), ""));
                        String next = options.get((idx + 1) % options.size());
                        draftBindings.put(b.alias(), next);
                        rebuildWidgets();
                    }
                }).bounds(x + 190, ry, 140, 16).build());
                ry += 20;
            }
            for (ProgramPackage.ParamSpec p : pkg.params()) {
                if (ry > bodyY + bodyH - 24) break;
                EditBox eb = new EditBox(font, x + 190, ry, 100, 16, Component.literal(p.name()));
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
            String myTarget = meta().getString("target");
            int ry = bodyY + 4;
            for (PlcLibrary.ClientMeta entry : PlcLibrary.clientEntries()) {
                if (!entry.target().isEmpty() && !myTarget.isEmpty() && !entry.target().equalsIgnoreCase(myTarget)) continue;
                if (ry > bodyY + bodyH - 20) break;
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

    private int addToolButton(int x, int y, int w, Component label, Runnable action) {
        addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 16).build());
        return x + w + 3;
    }

    private void saveCurrentEdit() {
        if (editor != null) sourceText = editor.getValue();
        collectParamBoxes();
    }

    private void collectParamBoxes() {
        for (var e : paramBoxes.entrySet()) {
            try {
                draftParams.put(e.getKey(), Double.parseDouble(e.getValue().getValue().strip()));
            } catch (NumberFormatException ignored) {}
        }
    }

    private String currentSource() {
        return editor != null ? editor.getValue() : sourceText;
    }

    private void saveAll() {
        saveCurrentEdit();
        int cid = parent.getMenu().containerId;
        ProgramTransferPayloads.sendToServer(cid, ProgramTransferPayloads.C2S_SAVE_SOURCE, sourceText);
        ProgramTransferPayloads.sendToServer(cid, ProgramTransferPayloads.C2S_SAVE_BINDINGS,
                ProgramHost.encodeBindingsText(draftBindings, draftParams));
        setStatus(Component.translatable("mi.plc.editor.saved").getString(), 0xFF55FF55);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int w = Math.min(width - 20, 560);
        int x = (width - w) / 2;
        int bodyY = 32;
        int bodyH = height - 56;

        if (tab == Tab.CODE) {
            // 左侧行号栏（含编译错误行标红）
            g.fill(x, bodyY, x + 26, bodyY + bodyH, 0xCC1E1E1E);
            Set<Integer> errs = errorLines();
            int visibleLines = bodyH / 9;
            for (int i = 0; i < visibleLines; i++) {
                int ln = i + 1;
                int ly = bodyY + 4 + i * 9;
                if (errs.contains(ln)) g.fill(x, ly - 1, x + 26, ly + 8, 0x88AA2222);
                g.drawString(font, Integer.toString(ln), x + 3, ly, errs.contains(ln) ? 0xFFFF7777 : 0xFF888888, false);
            }
        } else if (tab == Tab.BINDINGS) {
            ProgramPackage pkg = ProgramPackage.parse(sourceText);
            List<ProgramPackage.DeviceInfo> devs = networkDevices();
            int ry = bodyY + 8;
            for (ProgramPackage.BindSpec b : pkg.binds()) {
                if (ry > bodyY + bodyH - 20) break;
                String mapped = draftBindings.getOrDefault(b.alias(), "");
                boolean badType = false;
                for (ProgramPackage.DeviceInfo d : devs) {
                    if (d.label().equals(mapped) && !ProgramPackage.matchesType(d.type(), b.type())) badType = true;
                }
                int col = badType ? 0xFFFF5555 : 0xFFE0E0E0;
                g.drawString(font, b.alias() + " (" + b.type() + ")", x + 2, ry, col, false);
                if (!b.description().isEmpty()) {
                    g.drawString(font, b.description(), x + 338, ry, 0xFFAAAAAA, false);
                }
                ry += 20;
            }
            for (ProgramPackage.ParamSpec p : pkg.params()) {
                if (ry > bodyY + bodyH - 20) break;
                g.drawString(font, p.name() + " :=", x + 2, ry, 0xFF99DDFF, false);
                if (!p.description().isEmpty()) {
                    g.drawString(font, p.description(), x + 300, ry, 0xFFAAAAAA, false);
                }
                ry += 20;
            }
        } else if (tab == Tab.LIBRARY) {
            String myTarget = meta().getString("target");
            int ry = bodyY + 8;
            int shown = 0;
            for (PlcLibrary.ClientMeta entry : PlcLibrary.clientEntries()) {
                if (!entry.target().isEmpty() && !myTarget.isEmpty() && !entry.target().equalsIgnoreCase(myTarget)) continue;
                if (ry > bodyY + bodyH - 20) break;
                String title = entry.name() + " [" + entry.license() + "]" + (entry.author().isEmpty() ? "" : " - " + entry.author());
                g.drawString(font, title, x + 2, ry, 0xFFE0E0E0, false);
                ry += 20;
                shown++;
            }
            if (shown == 0) {
                g.drawString(font, Component.translatable("mi.plc.editor.library_empty"), x + 4, bodyY + 8, 0xFFAAAAAA, false);
            }
        }

        // 底部状态栏（含 M5e 通用 / RISC / CISC 三栏 ROM 占用与周期对比）
        int footY = height - 16;
        int len = currentSource().length();
        String bindFault = meta().getString("bind_fault");
        String isaBar = meta().contains("rom_risc")
                ? " | GEN " + meta().getInt("rom_generic") + " · RISC " + meta().getInt("rom_risc")
                  + " · CISC " + meta().getInt("rom_cisc") + " | " + meta().getInt("scan_used") + "/" + meta().getInt("scan_cap")
                : " | cost " + meta().getInt("cost") + "/" + meta().getInt("limit");
        String foot = len + "/" + ProgramCardItem.MAX_LENGTH + isaBar
                + (bindFault.isEmpty() ? "" : " | BIND MISMATCH: " + bindFault);
        g.drawString(font, foot, x, footY, bindFault.isEmpty() ? 0xFFCCCCCC : 0xFFFF5555, false);
        if (!statusMsg.isEmpty()) {
            int sw = font.width(statusMsg);
            g.drawString(font, statusMsg, x + w - sw, footY, statusColor, false);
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

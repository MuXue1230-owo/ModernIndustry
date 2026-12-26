package io.github.muxue1230.mi.neoforge.compat.patchouli;

import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import vazkii.patchouli.api.IVariable;
import vazkii.patchouli.api.PatchouliAPI;
import vazkii.patchouli.client.book.gui.BookTextRenderer;
import vazkii.patchouli.client.book.gui.GuiBook;
import vazkii.patchouli.client.book.gui.GuiBookEntry;
import vazkii.patchouli.client.book.page.abstr.PageWithText;
import vazkii.patchouli.client.book.text.TextLayouter;
import vazkii.patchouli.common.book.BookRegistry;

import java.util.List;

/** Only reached from the development client's manual scene, after the optional mod check. */
public final class DevManualCheck {
    private DevManualCheck() {}

    public static void show(Minecraft mc, String shot, int phase, boolean first) {
        String[] e = shot.split(":");
        if (phase == 0) {
            String[] page = e[0].split("/", 2);
            var book = MiConstants.id(page[0]);
            if (page[1].equals("-")) PatchouliAPI.get().openBookGUI(book);
            else PatchouliAPI.get().openBookEntry(book, MiConstants.id(page[1]), Integer.parseInt(e[1]));
        }
        if (first && phase == 5 && "1".equals(System.getenv("MI_GUICHECK_MEASURE"))) measure(mc);
        // Optional :full / :next suffixes exercise only the right-hand header and paging buttons.
        if (e.length == 3 && (phase == 8 || phase == 14 && e[2].equals("next"))) {
            var gui = (GuiBookEntry) mc.screen;
            int left = gui.bookLeft + GuiBook.RIGHT_PAGE_X;
            int top = gui.bookTop + GuiBook.TOP_PADDING;
            boolean handled = gui.mouseClickedScaled(left + (phase == 8 ? 60 : 88), top + (phase == 8 ? 6 : 144), 0);
            if (!handled) throw new IllegalStateException("Guide button did not respond: " + shot + " " + phase);
            System.out.println("[MI-GUIDE] " + shot + " click " + phase + " handled=" + handled);
        }
    }

    // Check all pages with the current language and font, including entries outside the screenshots.
    private static void measure(Minecraft mc) {
        try {
            var field = PageWithText.class.getDeclaredField("text");
            var layouter = BookTextRenderer.class.getDeclaredField("layouter");
            field.setAccessible(true);
            layouter.setAccessible(true);
            for (String id : List.of("primer", "manual", "plc_design", "plc_advanced", "plc_c", "plc_cisc", "plc_risc")) {
                var book = BookRegistry.INSTANCE.books.get(MiConstants.id(id));
                var contents = book.getContents();
                if (contents.getException() != null) throw new IllegalStateException(id, contents.getException());
                int count = 0, scaled = 0;
                for (var entry : contents.entries.values()) {
                    var gui = new GuiBookEntry(book, entry);
                    int nameWidth = mc.font.width(entry.getName().withStyle(book.getFontStyle()));
                    if (nameWidth > 116) System.out.println("[MI-TITLE] " + id + "/" + entry.getId() + " " + nameWidth);
                    int page = 0;
                    for (var p : entry.getPages()) {
                        page++;
                        if (!(p instanceof PageWithText text) || field.get(text) == null) continue;
                        var component = ((IVariable) field.get(text)).as(Component.class);
                        var renderer = new BookTextRenderer(gui, component, 0, text.getTextHeight());
                        var layout = (TextLayouter) layouter.get(renderer);
                        count++;
                        if (layout.getScale() < 0.999f) {
                            scaled++;
                            System.out.println("[MI-SCALE] " + id + "/" + entry.getId() + "/" + page + " " + layout.getScale());
                        }
                    }
                }
                System.out.println("[MI-GUIDE] " + id + " measured=" + count + " scaled=" + scaled);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}

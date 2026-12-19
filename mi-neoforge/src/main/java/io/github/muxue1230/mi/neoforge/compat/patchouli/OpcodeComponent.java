package io.github.muxue1230.mi.neoforge.compat.patchouli;

import com.google.gson.Gson;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import vazkii.patchouli.api.IComponentRenderContext;
import vazkii.patchouli.api.ICustomComponent;
import vazkii.patchouli.api.IVariable;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/** ISA reference pages are structured data. No assembly syntax is parsed as Patchouli markup. */
public final class OpcodeComponent implements ICustomComponent {
    private static final Gson JSON = new Gson();
    private static final int WIDTH = 114, HEADER = 13;
    private static final int TEAL = 0xFF245956, LIGHT = 0xFFFFF5D7;
    private record Instruction(String opcode, String mnemonic, String form, String args,
                               String flags, String cycles, List<String> checks) {}
    private transient List<Instruction> instructions;
    private transient String isa;
    private transient int x, y;

    @Override
    public void onVariablesAvailable(UnaryOperator<IVariable> lookup, HolderLookup.Provider registries) {
        isa = lookup.apply(IVariable.wrap("#isa", registries)).asString();
        instructions = lookup.apply(IVariable.wrap("#instructions", registries)).asList(registries)
                .stream().map(v -> JSON.fromJson(v.unwrap(), Instruction.class)).toList();
        if (instructions.isEmpty() || instructions.size() > 5) {
            throw new IllegalArgumentException("An instruction page needs one to five rows");
        }
    }

    @Override
    public void build(int x, int y, int pageNum) {
        this.x = x;
        this.y = y;
    }

    @Override
    public void render(GuiGraphics g, IComponentRenderContext context, float partialTicks, int mx, int my) {
        var pose = g.pose();
        var font = Minecraft.getInstance().font;
        pose.pushPose();
        pose.translate(x, y, 0);
        g.fill(0, 0, WIDTH, HEADER, TEAL);
        g.fill(3, 3, 5, 10, 0xFFF2C476);
        String range = instructions.getFirst().opcode + "–" + instructions.getLast().opcode;
        label(g, font, isa + "  " + range, 8, 4, 76, LIGHT, false);
        label(g, font, tr("cycles").getString(), WIDTH - 3, 4, 26, LIGHT, true);
        int height = Math.min(36, 135 / instructions.size());
        for (int i = 0; i < instructions.size(); i++) {
            var op = instructions.get(i);
            int top = HEADER + height * i;
            boolean hover = context.isAreaHovered(mx, my, x, y + top, WIDTH, height);
            g.fill(0, top, WIDTH, top + height, hover ? 0xFFF2DDAA : (i % 2 == 0 ? 0xFFF5EBD6 : 0xFFEFE4CC));
            g.fill(0, top + height - 1, WIDTH, top + height, 0xFFCEBFA1);
            int line = top + (height - 22) / 2;
            label(g, font, op.opcode, 3, line, 18, CodeListing.VALUE, false);
            label(g, font, op.mnemonic, 23, line, 45, CodeListing.KEYWORD, false);
            label(g, font, op.cycles, WIDTH - 3, line, 40, TEAL, true);
            label(g, font, op.args.isEmpty() ? "—" : op.args, 3, line + 8, 108, CodeListing.INK, false);
            String checks = op.checks.stream().map(s -> tr("check." + s).getString())
                    .collect(Collectors.joining(" / "));
            label(g, font, op.flags, 3, line + 16, 37, CodeListing.NOTE, false);
            label(g, font, checks, WIDTH - 3, line + 16, 68, TEAL, true);
            if (hover) {
                context.setHoverTooltipComponents(List.of(
                        Component.literal(isa + "  0x" + op.opcode + "  " + op.mnemonic).withStyle(ChatFormatting.GOLD),
                        tr("form", op.form), tr("args", op.args.isEmpty() ? "—" : op.args),
                        tr("cost", op.cycles), tr("flags", op.flags), tr("checks", checks.isEmpty() ? "—" : checks),
                        tr("extras").withStyle(ChatFormatting.GRAY)));
            }
        }
        pose.popPose();
    }

    private static net.minecraft.network.chat.MutableComponent tr(String key, Object... args) {
        return Component.translatable("mi.guide.op." + key, args);
    }

    private static void label(GuiGraphics g, Font font, String text, int x, int y, int maxWidth, int color, boolean right) {
        if (text.isEmpty()) return;
        int width = font.width(text);
        float scale = Math.min(2f / 3f, maxWidth / (float) Math.max(1, width));
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1);
        g.drawString(font, text, right ? -width : 0, 0, color, false);
        pose.popPose();
    }
}

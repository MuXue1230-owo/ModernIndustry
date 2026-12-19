package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.core.gui.GuiDevice;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;

/**
 * 界面布局：打开时由服务端按内容算好、随打开数据发给客户端（物品槽坐标两端必须一致）。
 * 面板高度跟着内容走，不再固定 186 像素留出大片空白。
 *
 * @param inMain 信息栏内容画在主面板里（没有物品槽的设备、没有物品端口的设施），不另开侧栏
 * @param invY   玩家背包第一排槽位的 y；背包标题在它上面 11 像素，快捷栏在 +58
 * @param rows   主面板内容最多画几行数据点（设施）
 */
public record GuiLayout(boolean inMain, int invY, int rows) {
    /** 旧的固定布局。 */
    public static final GuiLayout CLASSIC = new GuiLayout(false, 104, 14);
    /** 设施主面板里一行最多几个流体计。 */
    public static final int MAIN_GAUGES = 9;
    /** 主面板里流体计不超过这么多时放在左列，能量和数据点排在右边。 */
    public static final int SIDE_BY_SIDE_GAUGES = 4;
    /** 侧栏里一行最多几个流体计。 */
    public static final int SIDE_GAUGES = 6;
    /** 设施主面板内容从这里开始（标题、状态行之下）。 */
    public static final int FACILITY_TOP = 30;

    public int imageHeight() {
        return invY + 82;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(inMain);
        buf.writeVarInt(invY);
        buf.writeVarInt(rows);
    }

    public static GuiLayout read(FriendlyByteBuf buf) {
        return new GuiLayout(buf.readBoolean(), buf.readVarInt(), buf.readVarInt());
    }

    // ---------------- 单方块设备 ----------------

    /** 设备信息栏内容的高度（与 DeviceScreen 的排版一致）。sideBySide：流体计在左列，其余内容排在右边。 */
    public static int deviceContentHeight(ListTag widgets, boolean sideBySide) {
        int h = 0, tallest = 0;
        boolean gauges = false;
        for (Tag t : widgets) {
            CompoundTag w = (CompoundTag) t;
            switch (w.getString("w")) {
                case "tab" -> {
                    tallest = Math.max(tallest, h);
                    h = 18;
                }
                case "fluid" -> gauges = true;
                case "value", "line" -> h += 10;
                case "bar", "button" -> h += 18;
                case "editor" -> {
                    if (!w.getBoolean("multi")) h += 18;
                }
                default -> {}
            }
        }
        h = Math.max(tallest, h);
        if (!gauges) return h;
        return sideBySide ? Math.max(48, h) : h + 52;
    }

    public static GuiLayout device(List<GuiDevice.SlotSpec> specs, CompoundTag data) {
        ListTag widgets = data.getList("widgets", Tag.TAG_COMPOUND);
        boolean multi = false;
        for (Tag t : widgets) {
            CompoundTag w = (CompoundTag) t;
            if (w.getString("w").equals("editor") && w.getBoolean("multi")) multi = true;
        }
        if (multi) return new GuiLayout(false, specs.isEmpty() ? 104 : specs.stream().anyMatch(s -> s.y() >= 46) ? 144 : 122, 0);
        if (specs.isEmpty()) {
            // 没有物品槽：信息直接排在主面板标题下面
            int content = Math.max(data.getInt("min_height"), deviceContentHeight(widgets, true));
            // 18 px header, 12 px inventory label. Fit a 128 px device at the 240 px minimum height.
            return new GuiLayout(true, Math.max(40, 18 + content + (content > 125 ? 12 : 15)), 0);
        }
        int bottom = 0;
        for (GuiDevice.SlotSpec s : specs) bottom = Math.max(bottom, s.y() + 18);
        return new GuiLayout(false, Math.max(70, bottom + 16), 0);
    }

    // ---------------- 多方块设施 ----------------

    /** 设施主面板是否把流体计放左列。 */
    public static boolean sideBySide(CompoundTag data) {
        int n = data.getList("fluids", Tag.TAG_COMPOUND).size();
        return n > 0 && n <= SIDE_BY_SIDE_GAUGES;
    }

    /** 设施信息内容（流体、能量、数据点）的高度。 */
    public static int facilityContentHeight(CompoundTag data, int perRow, int maxDp) {
        return facilityContentHeight(data, perRow, maxDp, false);
    }

    /** sideBySide：流体计在左列，能量与数据点在右列，高度取两列较高者。 */
    public static int facilityContentHeight(CompoundTag data, int perRow, int maxDp, boolean sideBySide) {
        int fluids = data.getList("fluids", Tag.TAG_COMPOUND).size();
        int energy = data.getList("energy", Tag.TAG_COMPOUND).size();
        int dp = Math.min(maxDp, data.getList("dp", Tag.TAG_COMPOUND).size());
        if (sideBySide && fluids > 0) {
            int right = (energy > 0 ? 12 + energy * 10 : 0) + (dp > 0 ? 12 + dp * 10 : 0);
            return Math.max(12 + 46, right);
        }
        int h = 0;
        if (fluids > 0) h += 12 + (fluids + perRow - 1) / perRow * 46;
        if (energy > 0) h += 12 + energy * 10;
        if (dp > 0) h += 12 + dp * 10;
        return h;
    }

    /**
     * 成型且没有物品端口的设施（锅炉、储罐、汽轮机……）把信息排进主面板；其余保持 3×3 槽位 + 侧栏。
     * 数据点留 1 行余量，配方切换时行数变化也放得下。
     */
    public static GuiLayout facility(CompoundTag data, int inPorts, int outPorts) {
        boolean formed = "formed".equals(data.getString("state"));
        if (!formed || inPorts > 0 || outPorts > 0) return CLASSIC;
        int dp = data.getList("dp", Tag.TAG_COMPOUND).size();
        int rows = Math.min(14, dp + 1);
        CompoundTag sized = data.copy();
        ListTag pad = new ListTag();
        for (int i = 0; i < rows; i++) pad.add(new CompoundTag());
        sized.put("dp", pad);
        int content = facilityContentHeight(sized, MAIN_GAUGES, rows, sideBySide(data));
        return new GuiLayout(true, Math.max(52, FACILITY_TOP + content + 13), rows);
    }
}

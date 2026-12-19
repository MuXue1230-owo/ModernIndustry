package io.github.muxue1230.mi.core.gui;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/** 设备界面的内容：按写入顺序显示在信息栏里。 */
public final class GuiWriter {
    private final HolderLookup.Provider registries;
    private final ListTag widgets = new ListTag();
    private final CompoundTag extras = new CompoundTag();
    private double progress = -1;

    public GuiWriter(HolderLookup.Provider registries) {
        this.registries = registries;
    }

    private String json(Component c) {
        return Component.Serializer.toJson(c, registries);
    }

    private CompoundTag add(String kind) {
        CompoundTag t = new CompoundTag();
        t.putString("w", kind);
        widgets.add(t);
        return t;
    }

    /** 一行「名称：值」。 */
    public GuiWriter value(Component name, Component value) {
        CompoundTag t = add("value");
        t.putString("name", json(name));
        t.putString("value", json(value));
        return this;
    }

    public GuiWriter value(Component name, String value) {
        return value(name, Component.literal(value));
    }

    /** 一行说明文字。 */
    public GuiWriter line(Component text) {
        add("line").putString("text", json(text));
        return this;
    }

    /** 带名称的横条（0–1），悬停显示 tooltip。color 为 ARGB。 */
    public GuiWriter bar(Component name, double frac, int color, Component tooltip) {
        CompoundTag t = add("bar");
        t.putString("name", json(name));
        t.putDouble("frac", frac);
        t.putInt("color", color);
        t.putString("tip", json(tooltip));
        return this;
    }

    /** 液位槽。 */
    public GuiWriter fluid(Component name, Fluid fluid, long amount, long capacity, int temperature, long pressure) {
        CompoundTag t = add("fluid");
        t.putString("name", json(name));
        if (fluid != Fluids.EMPTY && amount > 0) t.putString("fluid", BuiltInRegistries.FLUID.getKey(fluid).toString());
        t.putLong("amount", amount);
        t.putLong("cap", capacity);
        t.putInt("temp", temperature);
        t.putLong("pressure", pressure);
        return this;
    }

    /** 为模式切换后才出现的控件预留高度，菜单打开后背包槽位不能移动。 */
    public GuiWriter reserveHeight(int pixels) {
        extras.putInt("min_height", pixels);
        return this;
    }

    /** 无物品槽的主面板分页。每个客户端独立选择，不写回方块。 */
    public GuiWriter tab(Component label) {
        add("tab").putString("label", json(label));
        return this;
    }

    /** 按钮：点击后服务端调 {@link GuiDevice#guiButton}。 */
    public GuiWriter button(int id, Component label) {
        CompoundTag t = add("button");
        t.putInt("id", id);
        t.putString("label", json(label));
        return this;
    }

    /**
     * 文本框：multiline 为真时是占满主面板上半部分的多行编辑框（程序），否则是信息栏里的单行输入框（标签）。
     * 玩家保存后服务端调 {@link GuiDevice#guiText}。
     */
    public GuiWriter editor(int id, String text, boolean multiline, Component hint) {
        CompoundTag t = add("editor");
        t.putInt("id", id);
        t.putString("text", text);
        t.putBoolean("multi", multiline);
        t.putString("hint", json(hint));
        return this;
    }

    /** 程序图（PLC 的梯形图 / 功能块图 / 顺序功能图），画在主面板左侧的单独面板里。 */
    public GuiWriter diagram(CompoundTag data) {
        add("diagram").put("data", data);
        return this;
    }

    /**
     * 趋势曲线（遥测看板）：名字、历史值（从旧到新，NaN 为断点）、当前值、是否报警、报警上下限（无穷表示没有）。
     */
    public GuiWriter trend(Component name, double[] history, double current, boolean alarm, double high, double low) {
        CompoundTag t = add("trend");
        t.putString("name", json(name));
        long[] bits = new long[history.length];
        for (int i = 0; i < history.length; i++) bits[i] = Double.doubleToLongBits(history[i]);
        t.putLongArray("h", bits);
        t.putDouble("cur", current);
        t.putBoolean("alarm", alarm);
        if (!Double.isInfinite(high)) t.putDouble("hi", high);
        if (!Double.isInfinite(low)) t.putDouble("lo", low);
        return this;
    }

    /** 主面板上的进度箭头（0–1；负数不画）。 */
    public GuiWriter progress(double p) {
        progress = p;
        return this;
    }

    /** 附带给专用全屏界面的轻量元数据（不影响默认侧栏排版）。 */
    public GuiWriter meta(String key, CompoundTag data) {
        extras.put(key, data);
        return this;
    }

    public CompoundTag build() {
        CompoundTag tag = new CompoundTag();
        tag.put("widgets", widgets);
        tag.putDouble("progress", progress);
        for (String k : extras.getAllKeys()) tag.put(k, extras.get(k));
        return tag;
    }
}

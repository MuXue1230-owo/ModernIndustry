package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.Region;

import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static io.github.muxue1230.mi.api.plc.PlcExpansionCard.Access.*;

/** 单个扩展窗口。CPU 写入仅更新本地锁存器，真正操作世界必须另行发出让出请求。 */
public final class ExpansionWindow {
    public record State(PlcExpansionCard card, List<Integer> values, List<Integer> dirty) {
        public State {
            values = List.copyOf(values);
            dirty = List.copyOf(dirty);
            var regs = card.registers();
            if (regs.size() != values.size()) throw new IllegalArgumentException("Wrong register count");
            for (int i = 0; i < values.size(); i++) {
                if (!regs.get(i).fits(values.get(i))) throw new IllegalArgumentException("Register overflow");
            }
            int last = -1;
            for (int i : dirty) {
                if (i <= last || i >= regs.size() || regs.get(i).access() == READ || regs.get(i).access() == W1C) {
                    throw new IllegalArgumentException("Invalid output index");
                }
                last = i;
            }
        }
    }

    private final PlcExpansionCard card;
    private final InterruptController irq;
    private final int vector;
    private final Map<Integer, Integer> indices = new HashMap<>();
    private final int[] values;
    private final BitSet dirty = new BitSet();

    public ExpansionWindow(MemoryBus bus, InterruptController irq, int slot, PlcExpansionCard card) {
        if (slot != 0 && slot != 1) throw new IllegalArgumentException("Invalid slot");
        this.irq = Objects.requireNonNull(irq);
        this.card = Objects.requireNonNull(card);
        vector = 10 + slot;
        int base = slot == 0 ? Region.EXT_0.base : Region.EXT_1.base;
        values = new int[card.registers().size()];
        boolean spi = Spi.matches(card);
        if (spi) bus.bridge().wireSpi(slot);
        for (int i = 0; i < values.length; i++) {
            int index = i;
            var reg = card.registers().get(i);
            values[i] = reg.resetValue();
            indices.put(reg.offset(), i);
            java.util.function.IntSupplier read = reg.access() == WRITE ? null : () -> values[index];
            java.util.function.IntConsumer write = reg.access() == READ ? null : value -> {
                if (reg.access() == W1C) values[index] &= ~value;
                else {
                    values[index] = value;
                    dirty.set(index);
                }
            };
            bus.register(base + reg.offset(), reg.width(), reg.waitCycles(), read, write);
            // Alias the same latch. No two-byte split, duplicate IRQ or second TX.
            if (spi) bus.register(base + Spi.WIDE + reg.offset() * 2, 4, reg.waitCycles(),
                    read, write == null ? null : value -> write.accept(value & 0xffff));
        }
    }

    /** 一次采样的所有值先校验再写入。W1C 接收新增状态位，其他可读寄存器接收绝对值。 */
    public void sample(Map<Integer, Integer> input, boolean edge) {
        var snapshot = Map.copyOf(input);
        snapshot.forEach((offset, value) -> {
            Integer i = indices.get(offset);
            if (i == null || card.registers().get(i).access() == WRITE || !card.registers().get(i).fits(value)) {
                throw new IllegalArgumentException("Invalid input at " + offset);
            }
        });
        snapshot.forEach((offset, value) -> {
            int i = indices.get(offset);
            if (card.registers().get(i).access() == W1C) values[i] |= value;
            else values[i] = value;
        });
        if (edge) irq.latch(vector);
    }

    public PlcExpansionCard card() { return card; }

    public boolean pending(int offset) {
        Integer index = indices.get(offset);
        return index != null && dirty.get(index);
    }

    /** 按声明顺序返回本轮写过的输出，同一寄存器保留最后一次写入。 */
    public Map<Integer, Integer> drainOutputs() {
        var result = new LinkedHashMap<Integer, Integer>();
        dirty.stream().forEach(i -> result.put(card.registers().get(i).offset(), values[i]));
        dirty.clear();
        return java.util.Collections.unmodifiableMap(result);
    }

    void copyFrom(ExpansionWindow src) {
        System.arraycopy(src.values, 0, values, 0, values.length);
        dirty.clear();
        dirty.or(src.dirty);
    }

    public State save() {
        return new State(card, java.util.Arrays.stream(values).boxed().toList(), dirty.stream().boxed().toList());
    }

    void check(State state) {
        if (state == null || !card.equals(state.card)) throw new IllegalArgumentException("Expansion card changed");
    }

    public void restore(State state) {
        check(state);
        for (int i = 0; i < values.length; i++) values[i] = state.values.get(i);
        dirty.clear();
        state.dirty.forEach(dirty::set);
    }
}

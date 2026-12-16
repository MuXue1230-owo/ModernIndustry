package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.MaintenanceTarget;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 易损件更换状态机（供全部实现 {@link MaintenanceTarget} 的设施逻辑共用）：
 * 统一管理换件倒计时、停机原因 {@link ReasonCode#MAINTENANCE}、旧件入维护口旧件槽、
 * 备件数缓存（{@code <part>.spares}）与状态码（{@code .maint}）。
 */
public final class MaintenanceSession {
    public record Completed(String part, double lifeFactor, ItemStack newStack, ItemStack scrap, boolean hotSwap) {}

    private String activePart = "";
    private int remainingTicks;
    private double pendingLife = 1.0;
    private ItemStack pendingNew = ItemStack.EMPTY;
    private ItemStack pendingScrap = ItemStack.EMPTY;
    private boolean hotSwap;
    private int lastStatus = MaintenanceTarget.STATUS_IDLE;
    private final Map<String, Integer> spares = new LinkedHashMap<>();

    public static @Nullable MaintenancePortBlockEntity findPort(StructureContext ctx) {
        if (ctx.level() == null) return null;
        for (PortInfo p : ctx.ports()) {
            if (!p.type().equals(PortType.MAINTENANCE)) continue;
            if (ctx.level().getBlockEntity(p.pos()) instanceof MaintenancePortBlockEntity mp) return mp;
        }
        return null;
    }

    public boolean isSwapping() {
        return !activePart.isEmpty();
    }

    public boolean isSwapping(String part) {
        return activePart.equals(part);
    }

    public String activePart() {
        return activePart;
    }

    public int remainingTicks() {
        return remainingTicks;
    }

    public int status() {
        return isSwapping() ? MaintenanceTarget.STATUS_SWAPPING : lastStatus;
    }

    public void markStatus(int status) {
        this.lastStatus = status;
    }

    public void updateSpares(StructureContext ctx, MaintenanceTarget target) {
        MaintenancePortBlockEntity port = findPort(ctx);
        spares.clear();
        for (String part : target.maintenanceParts()) {
            int n = port == null ? 0 : port.countSpares(s -> target.acceptsSpare(part, s));
            spares.put(part, n);
        }
    }

    public void updateSpares(StructureContext ctx, String part, Predicate<ItemStack> accepts) {
        MaintenancePortBlockEntity port = findPort(ctx);
        spares.put(part, port == null ? 0 : port.countSpares(accepts));
    }

    public int cachedSpares(String part) {
        return spares.getOrDefault(part, 0);
    }

    /** 开始一次换件（热换不停机，停机换置 OFF(MAINTENANCE)）。 */
    public void start(StructureContext ctx, String part, int swapSeconds, boolean hotSwap,
                      double lifeFactor, ItemStack newStack, ItemStack scrap) {
        this.activePart = part;
        this.remainingTicks = Math.max(0, swapSeconds * 20);
        this.pendingLife = lifeFactor;
        this.pendingNew = newStack.isEmpty() ? ItemStack.EMPTY : newStack.copy();
        this.pendingScrap = scrap.isEmpty() ? ItemStack.EMPTY : scrap.copy();
        this.hotSwap = hotSwap;
        this.lastStatus = MaintenanceTarget.STATUS_SWAPPING;
        if (!hotSwap) {
            ctx.turnOff(ReasonCode.MAINTENANCE);
        }
        ctx.markDirty();
    }

    /** 推进换件倒计时。@return true 表示仍在换件中（调用方应跳过正常生产） */
    public boolean tick(StructureContext ctx, int dt, Consumer<Completed> onComplete) {
        if (activePart.isEmpty()) return false;
        remainingTicks -= Math.max(1, dt);
        if (remainingTicks > 0) {
            if (!hotSwap) ctx.turnOff(ReasonCode.MAINTENANCE);
            ctx.markDirty();
            return !hotSwap;
        }
        Completed done = new Completed(activePart, pendingLife, pendingNew, pendingScrap, hotSwap);
        activePart = "";
        remainingTicks = 0;
        pendingLife = 1.0;
        pendingNew = ItemStack.EMPTY;
        pendingScrap = ItemStack.EMPTY;
        this.hotSwap = false;
        this.lastStatus = MaintenanceTarget.STATUS_IDLE;

        if (!done.scrap().isEmpty()) {
            MaintenancePortBlockEntity port = findPort(ctx);
            if (port != null) {
                port.putScrap(done.scrap());
            } else if (ctx.level() != null) {
                var pos = ctx.controllerPos();
                Containers.dropItemStack(ctx.level(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, done.scrap());
            }
        }
        onComplete.accept(done);
        ctx.clearFault();
        if (!done.hotSwap()) ctx.turnOn();
        ctx.markDirty();
        return false;
    }

    public void writeDataPoints(DataPointSink sink, List<String> parts) {
        for (String part : parts) {
            sink.put(part + ".spares", spares.getOrDefault(part, 0));
            sink.put(part + ".swapping", activePart.equals(part) ? 1 : 0);
        }
        sink.put("maint", status());
    }

    public void save(CompoundTag parent, HolderLookup.Provider registries) {
        if (activePart.isEmpty() && lastStatus == MaintenanceTarget.STATUS_IDLE) return;
        CompoundTag t = new CompoundTag();
        t.putString("part", activePart);
        t.putInt("ticks", remainingTicks);
        t.putDouble("life", pendingLife);
        t.putBoolean("hot", hotSwap);
        t.putInt("status", lastStatus);
        if (!pendingNew.isEmpty()) t.put("new_stack", pendingNew.save(registries));
        if (!pendingScrap.isEmpty()) t.put("scrap", pendingScrap.save(registries));
        parent.put("maintenance", t);
    }

    public void load(CompoundTag parent, HolderLookup.Provider registries) {
        activePart = "";
        remainingTicks = 0;
        pendingLife = 1.0;
        pendingNew = ItemStack.EMPTY;
        pendingScrap = ItemStack.EMPTY;
        hotSwap = false;
        lastStatus = MaintenanceTarget.STATUS_IDLE;
        if (!parent.contains("maintenance")) return;
        CompoundTag t = parent.getCompound("maintenance");
        activePart = t.getString("part");
        remainingTicks = t.getInt("ticks");
        pendingLife = t.contains("life") ? t.getDouble("life") : 1.0;
        hotSwap = t.getBoolean("hot");
        lastStatus = t.getInt("status");
        pendingNew = t.contains("new_stack") ? ItemStack.parse(registries, t.getCompound("new_stack")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
        pendingScrap = t.contains("scrap") ? ItemStack.parse(registries, t.getCompound("scrap")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
    }
}

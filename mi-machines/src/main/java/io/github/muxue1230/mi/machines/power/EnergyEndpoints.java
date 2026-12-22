package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** 查找某位置、某介质的能源设备端。 */
public final class EnergyEndpoints {
    private EnergyEndpoints() {}

    /** 一个方块同时有几种介质的端（电动机：电进、轴出）。 */
    public interface Multi {
        @Nullable EnergyEndpoint endpoint(EnergyMedium medium);
    }

    /** 不同的面是不同的端（齿轮箱：输入面取能、输出面送能）。 */
    public interface Sided {
        @Nullable EnergyEndpoint endpoint(EnergyMedium medium, Direction side);
    }

    public static @Nullable EnergyEndpoint find(ServerLevel level, BlockPos pos, EnergyMedium medium) {
        return find(level, pos, medium, null);
    }

    /** @param side 从设备哪一面接入；null 表示不区分（分面设备此时找不到端）。 */
    public static @Nullable EnergyEndpoint find(ServerLevel level, BlockPos pos, EnergyMedium medium, @Nullable Direction side) {
        var be = level.getBlockEntity(pos);
        if (be instanceof Sided s) return side == null ? null : s.endpoint(medium, side);
        if (be instanceof Multi m) return m.endpoint(medium);
        if (be instanceof EnergyEndpoint e && e.medium().equals(medium)) return e;
        return null;
    }

    /**
     * 不经线路、直接贴着的设备之间送能量（电动机贴着机械轴口、创造模式能源贴着能源口）。
     * @return 送出的 J
     */
    public static long feedAdjacent(ServerLevel level, BlockPos pos, EnergyEndpoint source) {
        long sent = 0;
        for (Direction d : Direction.values()) {
            long have = source.available();
            if (have <= 0) break;
            EnergyEndpoint e = find(level, pos.relative(d), source.medium(), d.getOpposite());
            if (e == null || e.isProducer() || e == source) continue;
            if (source.tier() != null && e.tier() != null && source.tier() != e.tier()) continue;
            // 直接贴着的设备之间也要电流类型对得上（主规格 4.6）；对不上就不送，只提示
            if (!e.currentType().compatibleWith(source.currentType()) && e.wrongCurrent() != EnergyEndpoint.WrongCurrent.NONE) {
                e.setCurrentMismatch(true);
                continue;
            }
            double rpm = source.rpm();
            if (source.medium().equals(EnergyMedium.MECHANICAL)
                    && level.getBlockEntity(pos) instanceof ServiceEntity be && be.service().rating() != null) {
                rpm = LineNetworks.loadedRpm(rpm, source.ratedPower(), e.loadTorque(), source.maxTorque());
                if (rpm <= 0) continue;
            }
            long n = e.accept(Math.min(have, e.demand()), rpm);
            if (n > 0) sent += source.extract(n);
        }
        return sent;
    }
}

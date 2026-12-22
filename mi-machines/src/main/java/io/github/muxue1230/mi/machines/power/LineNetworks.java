package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.energy.ElectricGridSolver;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 一个世界里的线路网络（电网、传动轴网络）。主规格 4.3：
 * <ul>
 *   <li>网络只在线路放置 / 破坏时失效，下次用到时从产出端按需重建，运行时不扫描；</li>
 *   <li>每 10 tick 求解一次：从产出端取能量，按 {@link ElectricGridSolver} 分给取用端，电网扣 I²R 线损；</li>
 *   <li>机械网络视为刚体，共享产出端的最高转速；</li>
 *   <li>取用端电压等级低于网络时（没有保护装置）过压损毁，高于网络时欠压、收不到电。</li>
 * </ul>
 * 网络缓存只放在内存里：重启后由产出端第一次送电时重建。
 */
public final class LineNetworks {
    public static final int SOLVE_INTERVAL = 10;
    /** 交流线路长度系数的基准长度 L₀（格），主规格 4.6 建议 1000。 */
    public static final int AC_LENGTH_SCALE = 1000;
    private static final int MAX_LINE_BLOCKS = 65_536;
    private static final Map<ServerLevel, LineNetworks> BY_LEVEL = new WeakHashMap<>();

    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Net> byPos = new Long2ObjectOpenHashMap<>();
    /** 外观在转的机械网络；没人再求解（动力没了、网络作废）时由 {@link #sweepSpinning} 停下来。 */
    private final java.util.Set<Net> spinningNets = new java.util.HashSet<>();

    private LineNetworks(ServerLevel level) {
        this.level = level;
    }

    public static synchronized LineNetworks get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, LineNetworks::new);
    }

    /** 每秒一次：超过 2 秒没求解的转动网络，把轴的外观停下来。 */
    public void sweepSpinning() {
        if (spinningNets.isEmpty()) return;
        long now = level.getGameTime();
        var it = spinningNets.iterator();
        while (it.hasNext()) {
            Net n = it.next();
            if (!n.dead && now - n.lastSolve <= 40 && Boolean.TRUE.equals(n.spinning)) continue;
            it.remove();
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (long p : n.lines) {
                m.set(p);
                if (!level.isLoaded(m)) continue;
                Net cur = byPos.get(p);
                if (cur != null && !cur.dead && cur != n && Boolean.TRUE.equals(cur.spinning)) continue;
                if (level.getBlockEntity(m) instanceof ShaftBlock.ShaftBlockEntity be) be.showRpm(0);
                BlockState s = level.getBlockState(m);
                if (s.getBlock() instanceof LineBlock && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) {
                    level.setBlock(m, s.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, false),
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
                }
            }
            if (!n.dead) {
                n.spinning = false;
                n.shownRpm = 0;
            }
        }
    }

    /** 线路 pos 变化：它和邻居所在的网络作废。 */
    public void invalidate(BlockPos pos) {
        drop(byPos.get(pos.asLong()));
        for (Direction d : Direction.values()) drop(byPos.get(pos.relative(d).asLong()));
    }

    /** 线路 pos 旁边换了非线路方块：它所在网络下次求解时重查边界上的设备位置。 */
    public void boundaryChanged(BlockPos pos) {
        Net net = byPos.get(pos.asLong());
        if (net != null) net.endpointsDirty = true;
    }

    /** pos 处已有的网络（不重建）；没有或已作废为 null。 */
    public @Nullable Net cachedNetAt(BlockPos pos) {
        Net net = byPos.get(pos.asLong());
        return net == null || net.dead ? null : net;
    }

    private void drop(@Nullable Net net) {
        if (net == null) return;
        for (long p : net.lines) byPos.remove(p);
        net.dead = true;
    }

    /**
     * 产出端 pos 有能量可送：找到它连着的网络，到求解周期就求解一次。
     * 产出端在多方块里、电动机或创造模式能源里，由它们的 tick 调用。
     */
    public void pump(BlockPos endpoint, EnergyMedium medium) {
        for (Direction d : Direction.values()) {
            BlockPos p = endpoint.relative(d);
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof LineBlock line) || !line.medium().equals(medium) || !line.connects(s, d.getOpposite())) continue;
            Net net = byPos.get(p.asLong());
            if (net != null && net.reconnected()) net = null;
            if (net == null || net.dead) net = build(p, line);
            if (net != null) net.maybeSolve();
        }
    }

    /**
     * 设备 pos 贴着的电网的电流类型（主规格 4.6：由所接电源决定；没有电源为 null）。self 不算在内，
     * 这样产出端自己不会把自己所在的电网定成自己的类型。GUI / Jade 用来提示「电流类型不匹配」。
     */
    public io.github.muxue1230.mi.api.energy.@Nullable CurrentType adjacentType(BlockPos pos, @Nullable EnergyEndpoint self) {
        for (Direction d : Direction.values()) {
            BlockPos p = pos.relative(d);
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof LineBlock line) || line.tier() == null || !line.connects(s, d.getOpposite())) continue;
            Net net = netAt(p);
            if (net == null) continue;
            var t = net.sourceType(self);
            if (t != null) return t;
        }
        return null;
    }

    /** 测试与调试：pos 处线路所在的网络（必要时重建）。 */
    public @Nullable Net netAt(BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof LineBlock line)) return null;
        Net net = byPos.get(pos.asLong());
        return net == null || net.dead ? build(pos, line) : net;
    }

    private boolean isolated(BlockPos pos) {
        return ServiceProfile.enabled() && level.getBlockEntity(pos) instanceof ServiceEntity e
                && e.service().unavailable(level.getGameTime());
    }

    private @Nullable Net build(BlockPos start, LineBlock type) {
        if (isolated(start)) return null;
        Net net = new Net(type);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        queue.enqueue(start.asLong());
        net.lines.add(start.asLong());
        BlockPos.MutableBlockPos cur = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty()) {
            long at = queue.dequeueLong();
            cur.set(at);
            BlockState s = level.getBlockState(cur);
            for (Direction d : Direction.values()) {
                if (!((LineBlock) s.getBlock()).connects(s, d)) continue;
                BlockPos n = cur.relative(d);
                if (!level.isLoaded(n)) continue;
                BlockState ns = level.getBlockState(n);
                if (ns.getBlock() instanceof LineBlock other) {
                    if (!type.sameLine(other) || !other.connects(ns, d.getOpposite()) || net.lines.contains(n.asLong())) continue;
                    if (isolated(n)) {
                        net.isolated.add(n.asLong());
                        continue;
                    }
                    if (net.lines.add(n.asLong())) {
                        if (net.lines.size() > MAX_LINE_BLOCKS) return null;
                        queue.enqueue(n.asLong());
                    }
                } else {
                    net.boundary.add(n.asLong());
                }
            }
        }
        for (long p : net.lines) {
            byPos.put(p, net);
            if (level.getBlockState(BlockPos.of(p)).getBlock() instanceof BreakerBlock) net.breakers.add(p);
        }
        return net;
    }

    /** 一个连通的线路网络。 */
    public final class Net {
        final LineBlock type;
        final LongOpenHashSet lines = new LongOpenHashSet();
        private final LongOpenHashSet isolated = new LongOpenHashSet();
        private ServiceNetwork service;

        /** Only the affected branch opens. Restore it after hysteretic cooling or a refit. */
        private boolean reconnected() {
            if (isolated.isEmpty() || level.getGameTime() - lastSolve < SOLVE_INTERVAL) return false;
            for (long p : isolated) {
                var pos = BlockPos.of(p);
                if (level.isLoaded(pos) && !isolated(pos)) {
                    invalidate(pos);
                    return true;
                }
            }
            return false;
        }
        /** 与线路相邻的非线路位置：设备可能在这里。每次求解时现查方块实体，所以设备放置无需失效网络。 */
        final LongOpenHashSet boundary = new LongOpenHashSet();
        boolean dead;
        /** 边界里有方块实体（可能是设备端）或所在区块未加载的位置；边界换方块时重算。 */
        private final it.unimi.dsi.fastutil.longs.LongArrayList endpointCache = new it.unimi.dsi.fastutil.longs.LongArrayList();
        boolean endpointsDirty = true;
        /** 上次求解的游戏刻；-1 表示还没求解过。 */
        long lastSolve = -1;
        /** 上次求解的结果（调试与数据点）：送出功率 W、线损 W。 */
        long lastPower;
        long lastLoss;
        private double measuredLoss;
        public double lossWatts() { return level.getGameTime() - lastSolve <= 20 ? measuredLoss : 0; }
        /** 平滑后的传输功率 W（断路器判定用）。 */
        double avgPower;
        /** 网络里（闭合的）断路器位置。 */
        final it.unimi.dsi.fastutil.longs.LongArrayList breakers = new it.unimi.dsi.fastutil.longs.LongArrayList();
        /** 机械网络上次求解的实际转速。 */
        double lastRpm;
        /** 传动轴外观是否在转（方块状态 powered）；null = 还没同步过。 */
        @Nullable Boolean spinning;
        double shownRpm;
        /** 电网上次求解时的电流类型（主规格 4.6）；null = 未定（没有带电的电源）。 */
        io.github.muxue1230.mi.api.energy.@Nullable CurrentType currentType;
        /** 交流电网的相位参考（构网电源里额定功率最大的那个）；其余构网电源锁到它上面。 */
        @Nullable PhaseSource reference;
        /** 低频减载切掉的负荷比例（0、0.25、0.5）。 */
        double shedFraction;

        public double shedFraction() {
            return shedFraction;
        }

        public io.github.muxue1230.mi.api.energy.@Nullable CurrentType currentType() {
            return currentType;
        }

        public @Nullable PhaseSource reference() {
            return reference;
        }

        /**
         * 边界上可能有设备的位置。大电网边界有几万格，绝大多数是空气或普通方块；
         * 只在边界换方块（{@link #boundaryChanged}）或有区块未加载时重算。
         */
        private it.unimi.dsi.fastutil.longs.LongArrayList endpointPositions() {
            if (endpointsDirty) {
                endpointCache.clear();
                boolean unloaded = false;
                BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
                for (long p : boundary) {
                    m.set(p);
                    if (!level.isLoaded(m)) {
                        unloaded = true;
                        endpointCache.add(p);
                    } else if (level.getBlockEntity(m) != null) {
                        endpointCache.add(p);
                    }
                }
                endpointsDirty = unloaded;
            }
            return endpointCache;
        }

        /** 遍历边界上的设备端（已加载的）。 */
        public void forEachEndpoint(java.util.function.Consumer<EnergyEndpoint> action) {
            for (long p : endpointPositions()) {
                BlockPos pos = BlockPos.of(p);
                if (level.isLoaded(pos)) endpointsAt(pos).forEach(action);
            }
        }

        /** 现查所接电源（不管带不带电）定出的类型；有交流电源算交流。except 不计入。 */
        io.github.muxue1230.mi.api.energy.@Nullable CurrentType sourceType(@Nullable EnergyEndpoint except) {
            io.github.muxue1230.mi.api.energy.CurrentType found = null;
            for (long p : endpointPositions()) {
                BlockPos pos = BlockPos.of(p);
                if (!level.isLoaded(pos)) continue;
                for (EnergyEndpoint e : endpointsAt(pos)) {
                    if (e == except || !e.isProducer()) continue;
                    var t = e.currentType();
                    if (t == io.github.muxue1230.mi.api.energy.CurrentType.AC) return t;
                    if (t == io.github.muxue1230.mi.api.energy.CurrentType.DC) found = t;
                }
            }
            return found;
        }

        public double lastRpm() {
            return lastRpm;
        }

        Net(LineBlock type) {
            this.type = type;
        }

        public int size() {
            return lines.size();
        }

        public long lastPower() {
            return lastPower;
        }

        void maybeSolve() {
            long now = level.getGameTime();
            if (lastSolve >= 0 && now - lastSolve < SOLVE_INTERVAL) return;
            long period = lastSolve < 0 ? SOLVE_INTERVAL : Math.min(now - lastSolve, 20 * SOLVE_INTERVAL);
            lastSolve = now;
            measuredLoss = 0;
            lastLoss = 0;
            lastPower = 0;
            if (ServiceProfile.enabled()) {
                if (service == null) service = new ServiceNetwork(level, type, lines);
                if (!service.sample(period)) {
                    if (type.isShaft()) showSpinning(0);
                    drop(this);
                    return;
                }
            }
            solve(period);
        }

        /** 边界位置上的设备端；分面设备（齿轮箱）按贴着本网络线路的那几面取端。 */
        private List<EnergyEndpoint> endpointsAt(BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof EnergyEndpoints.Sided) {
                List<EnergyEndpoint> list = new ArrayList<>(1);
                for (Direction d : Direction.values()) {
                    if (!lines.contains(pos.relative(d).asLong())) continue;
                    EnergyEndpoint e = EnergyEndpoints.find(level, pos, type.medium(), d);
                    if (e != null && !list.contains(e)) list.add(e);
                }
                return list;
            }
            EnergyEndpoint e = EnergyEndpoints.find(level, pos, type.medium());
            return e == null ? List.of() : List.of(e);
        }

        /** 转速显著变化时写给每节轴的方块实体（客户端按它转动模型），并维护方块状态 powered。 */
        private void showSpinning(double rpmNow) {
            boolean spin = rpmNow > 0;
            if (spin) spinningNets.add(this);
            boolean rpmChanged = Math.abs(rpmNow - shownRpm) > shownRpm * 0.05 || (rpmNow > 0) != (shownRpm > 0);
            if (spinning != null && spinning == spin && !rpmChanged) return;
            spinning = spin;
            shownRpm = rpmNow;
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (long p : lines) {
                m.set(p);
                if (!level.isLoaded(m)) continue;
                if (level.getBlockEntity(m) instanceof ShaftBlock.ShaftBlockEntity be) be.showRpm(rpmNow);
                BlockState s = level.getBlockState(m);
                if (s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)
                        && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) != spin) {
                    level.setBlock(m, s.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, spin),
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }

        private void solve(long periodTicks) {
            reference = null;
            List<EnergyEndpoint> producers = new ArrayList<>();
            List<EnergyEndpoint> consumers = new ArrayList<>();
            java.util.IdentityHashMap<EnergyEndpoint, BlockPos> where = new java.util.IdentityHashMap<>();
            List<EnergyEndpoint> storages = new ArrayList<>();
            VoltageTier tier = type.tier();
            for (long p : endpointPositions()) {
                BlockPos pos = BlockPos.of(p);
                if (!level.isLoaded(pos)) continue;
                for (EnergyEndpoint e : endpointsAt(pos)) {
                    if (tier != null && e.tier() != null && e.tier() != tier) {
                        // 低压设备接到高压线上：过压损毁；高压设备接到低压线上：欠压，收不到电
                        if (!e.isProducer() && e.tier().ordinal() < tier.ordinal()) e.overvoltage();
                        continue;
                    }
                    where.put(e, pos);
                    if (e.isStorage()) {
                        storages.add(e);
                        continue;
                    }
                    (e.isProducer() ? producers : consumers).add(e);
                    if (e.isProducer() && e.motoringDemand() > 0) {
                        // 被倒拖的发电机：从电网吸电，像一个取用端
                        Motoring m = new Motoring(e);
                        consumers.add(m);
                        where.put(m, pos);
                    }
                }
            }
            // 储能：其余电源够用就充（排在最后，只吃余量），不够就放
            java.util.Set<EnergyEndpoint> charging = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            if (!storages.isEmpty()) {
                long base = 0, want = 0;
                for (EnergyEndpoint e : producers) base += Math.max(0, e.available());
                for (EnergyEndpoint c : consumers) want += Math.max(0, c.demand());
                for (EnergyEndpoint st : storages) {
                    if (base > want) {
                        consumers.add(st);
                        charging.add(st);
                    } else if (st.available() > 0) {
                        producers.add(st);
                    }
                }
            }
            if (tier != null && !producers.isEmpty() && !applyCurrentTypes(producers, consumers, where)) {
                lastPower = 0;
                return;
            }
            if (producers.isEmpty() || consumers.isEmpty()) {
                if (type.isShaft()) showSpinning(producers.stream().mapToDouble(EnergyEndpoint::rpm).max().orElse(0));
                lastPower = 0;
                return;
            }
            long supply = 0;
            double rpm = 0;
            for (EnergyEndpoint e : producers) {
                supply = io.github.muxue1230.mi.api.unit.FixedMath.add(supply, Math.max(0, e.available()));
                rpm = Math.max(rpm, e.rpm());
            }
            if (type.isShaft()) {
                // 机械网络：刚体共享转速；负载扭矩超过产出端的最大扭矩则堵转，功率不够则降速
                double load = 0, maxTorque = 0, power = 0;
                for (EnergyEndpoint c : consumers) load += c.loadTorque();
                for (EnergyEndpoint e : producers) {
                    maxTorque += e.maxTorque();
                    power += e.ratedPower();
                }
                if (service != null) {
                    maxTorque = Math.min(maxTorque, service.shaftTorque());
                    load /= service.shaftEfficiency();
                }
                rpm = loadedRpm(rpm, power, load, maxTorque);
                lastRpm = rpm;
                showSpinning(rpm);
                for (EnergyEndpoint e : producers) {
                    e.onLoad(supply > 0 ? load * e.available() / (double) supply : load / producers.size());
                }
                if (rpm <= 0) {
                    lastPower = 0;
                    return;
                }
            }
            if (service != null) {
                var result = service.transfer(producers, consumers, charging, where, rpm, currentType);
                lastPower = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(result.delivered(), 20, periodTicks);
                measuredLoss = result.lostWatts();
                lastLoss = Math.round(measuredLoss);
            } else {
                legacyTransfer(periodTicks, producers, consumers, charging, tier, supply, rpm);
                measuredLoss = lastLoss;
            }
            // 断路器：按约 1 秒的平均功率判定（躲开端口缓冲刚接上时的冲击），超过整定值就跳闸
            avgPower += (lastPower - avgPower) * 0.2;
            for (int i = 0; i < breakers.size(); i++) {
                BlockPos bp = BlockPos.of(breakers.getLong(i));
                BlockState bs = level.getBlockState(bp);
                if (bs.getBlock() instanceof BreakerBlock b && !bs.getValue(BreakerBlock.OPEN) && avgPower > b.tripPower(bs)
                        && b.protects(currentType)) {
                    b.trip(level, bp);
                    return;
                }
            }
        }

        private void legacyTransfer(long periodTicks, List<EnergyEndpoint> producers, List<EnergyEndpoint> consumers,
                                    java.util.Set<EnergyEndpoint> charging, @Nullable VoltageTier tier, long supply, double rpm) {
            // I²R 线损：按本周期平均功率计算，从可送出的能量里扣
            long loss = 0;
            // 热管：每格散失一定比例的热（最多一半）
            if (tier == null && !type.isShaft() && supply > 0) loss = Math.round(supply * Math.min(0.5, lines.size() * type.ohmPerBlock()));
            if (tier != null && supply > 0) {
                long watts = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(supply, 20, periodTicks);
                loss = ElectricGridSolver.lineLoss(watts, tier.ratedVoltage(), lines.size() * type.ohmPerBlock());
                // 交流线路另乘长度系数 k = 1 + L / L₀（电抗与充电电流，主规格 4.6 直流输电）；直流 k = 1
                if (currentType == io.github.muxue1230.mi.api.energy.CurrentType.AC) loss = Math.round(loss * (1 + lines.size() / (double) AC_LENGTH_SCALE));
                loss = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(loss, periodTicks, 20);
                loss = Math.min(loss, supply);
            }
            List<ElectricGridSolver.Consumer> req = new ArrayList<>(consumers.size());
            for (int i = 0; i < consumers.size(); i++) {
                EnergyEndpoint c = consumers.get(i);
                req.add(new ElectricGridSolver.Consumer(i, charging.contains(c) ? -1 : 0, c.demand()));
            }
            long deliverable = supply - loss;
            if (tier != null) deliverable = Math.min(deliverable, io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(tier.lineCapacity(), periodTicks, 20)); // 回路容量
            ElectricGridSolver.Result r = ElectricGridSolver.solve(deliverable, req);
            long delivered = 0;
            for (ElectricGridSolver.Allocation a : r.allocations()) {
                // A full shaft port still rotates. Without the RPM update an idle, full buffer
                // goes stale, and the first recipe can never start to draw from it.
                if (a.granted() > 0 || (type.isShaft() && supply > 0)) {
                    delivered += consumers.get(a.id()).accept(a.granted(), rpm);
                }
            }
            long toTake = delivered + (delivered > 0 ? io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(loss, delivered, Math.max(1, supply - loss)) : 0);
            for (EnergyEndpoint e : producers) {
                if (toTake <= 0) break;
                toTake -= e.extract(Math.min(toTake, e.available()));
            }
            lastPower = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(delivered, 20, periodTicks);
            lastLoss = io.github.muxue1230.mi.api.unit.FixedMath.mulDiv(loss, 20, periodTicks);
        }

        /**
         * 交直流规则（主规格 4.6）。返回 false 表示本周期不再送电（短路、跳闸、烧毁）。
         * <ul>
         *   <li>带电的交流电源和直流电源接在同一张电网上：短路，最近的直流断路器跳闸，没有就把两边交汇处那一格线路烧掉；</li>
         *   <li>交流电网里没有构网电源（同步发电机、构网型逆变器、变压器出线）时，跟网电源不输出；</li>
         *   <li>接错类型的取用端：过流的有保护跳闸、无保护烧毁；电化学设备不供电（只发热）；整流器交流侧照常。</li>
         * </ul>
         */
        private boolean applyCurrentTypes(List<EnergyEndpoint> producers, List<EnergyEndpoint> consumers,
                                          java.util.Map<EnergyEndpoint, BlockPos> where) {
            var AC = io.github.muxue1230.mi.api.energy.CurrentType.AC;
            var DC = io.github.muxue1230.mi.api.energy.CurrentType.DC;
            List<BlockPos> acLive = new ArrayList<>(), dcLive = new ArrayList<>();
            boolean forming = false;
            for (EnergyEndpoint e : producers) {
                if (e.available() <= 0) continue;
                if (e.currentType() == AC) {
                    acLive.add(where.get(e));
                    if (e.gridForming()) forming = true;
                } else if (e.currentType() == DC) {
                    dcLive.add(where.get(e));
                }
            }
            if (!acLive.isEmpty() && !dcLive.isEmpty()) {
                currentType = null;
                shortCircuit(acLive, dcLive);
                return false;
            }
            currentType = !acLive.isEmpty() ? AC : !dcLive.isEmpty() ? DC : sourceType(null);
            boolean live = !acLive.isEmpty() || !dcLive.isEmpty();
            if (currentType == AC && !forming) producers.removeIf(e -> e.currentType() == AC && !e.gridForming());
            // 同期：额定功率最大的构网电源作参考，其余锁到它的频率和相位上
            if (currentType == AC && forming) {
                List<PhaseSource> sources = new ArrayList<>();
                for (EnergyEndpoint e : producers) {
                    PhaseSource ps = (e.available() > 0 || e.motoringDemand() > 0) && e.currentType() == AC && e.gridForming() ? e.phaseSource() : null;
                    if (ps != null && !sources.contains(ps)) sources.add(ps);
                }
                for (PhaseSource ps : sources) {
                    if (reference == null) {
                        reference = ps;
                        continue;
                    }
                    boolean genuine = ps.root() == ps, refGenuine = reference.root() == reference;
                    if ((genuine && !refGenuine) || (genuine == refGenuine && ps.ratedPower() > reference.ratedPower())) reference = ps;
                }
                long now = level.getGameTime();
                PhaseSource root = reference == null ? null : reference.root();
                if (root != null) for (PhaseSource ps : sources) if (ps.root() != root) ps.lockTo(root, now);
            }
            // 低频减载：系统频率（参考电源转速决定）低于额定 97% 切掉 1/4 的负荷，低于 95% 切掉一半。
            // 按位置固定挑选，同一批负荷先被切，频率回升后自动恢复
            shedFraction = 0;
            PhaseSource freqRoot = currentType == AC && reference != null ? reference.root() : null;
            if (freqRoot != null) {
                double rated = GridSync.ratedFrequency(level);
                double f = freqRoot.frequency(level.getGameTime());
                // 频率读数为 0 或离谱（变压器出线等还没跟上参考的电源）时不动作
                shedFraction = f < rated * 0.5 ? 0 : f < rated * 0.95 ? 0.5 : f < rated * 0.97 ? 0.25 : 0;
                if (shedFraction > 0 && !consumers.isEmpty()) {
                    consumers.sort(java.util.Comparator.comparingLong(c -> where.get(c) == null ? 0 : Long.rotateLeft(where.get(c).asLong() * 0x9E3779B97F4A7C15L, 17)));
                    int shed = (int) Math.floor(consumers.size() * shedFraction);
                    for (int i = 0; i < shed && !consumers.isEmpty(); i++) consumers.remove(consumers.size() - 1);
                }
            }
            // 跟网电源按可发功率注入（恒功率），构网电源承担余下的负荷：跟网的排在前面先取
            if (currentType == AC && forming) producers.sort(java.util.Comparator.comparingInt(e -> e.currentType() == AC && !e.gridForming() ? 0 : 1));
            for (var it = consumers.iterator(); it.hasNext(); ) {
                EnergyEndpoint c = it.next();
                if (c.currentType().compatibleWith(currentType)) continue;
                c.setCurrentMismatch(true);
                switch (c.wrongCurrent()) {
                    case NONE -> {}
                    case NO_OUTPUT -> it.remove();
                    case OVERCURRENT -> {
                        it.remove();
                        if (!live) continue;
                        BlockPos at = where.get(c);
                        BlockPos breaker = nearestBreaker(at, currentType);
                        if (breaker != null) {
                            ((BreakerBlock) level.getBlockState(breaker).getBlock()).trip(level, breaker);
                        } else {
                            c.burnOut();
                            invalidateAround(at);
                        }
                        return false;
                    }
                }
            }
            return true;
        }

        private void invalidateAround(BlockPos pos) {
            LineNetworks.this.invalidate(pos);
        }

        /** 从设备 pos 沿本网络线路找最近的、对这种电流有效的闭合断路器。 */
        private @Nullable BlockPos nearestBreaker(BlockPos device, io.github.muxue1230.mi.api.energy.@Nullable CurrentType grid) {
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            LongOpenHashSet seen = new LongOpenHashSet();
            for (Direction d : Direction.values()) {
                long n = device.relative(d).asLong();
                if (lines.contains(n) && seen.add(n)) queue.enqueue(n);
            }
            while (!queue.isEmpty()) {
                long at = queue.dequeueLong();
                BlockPos p = BlockPos.of(at);
                BlockState bs = level.getBlockState(p);
                if (bs.getBlock() instanceof BreakerBlock b && !bs.getValue(BreakerBlock.OPEN) && b.protects(grid)) return p;
                for (Direction d : Direction.values()) {
                    long n = p.relative(d).asLong();
                    if (lines.contains(n) && seen.add(n)) queue.enqueue(n);
                }
            }
            return null;
        }

        /** 交流、直流两边同时从各自的电源出发沿线路扩散，在交汇处跳直流断路器或烧掉那一格线路。 */
        private void shortCircuit(List<BlockPos> acSources, List<BlockPos> dcSources) {
            it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap side = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            int label = 1;
            for (List<BlockPos> group : List.of(acSources, dcSources)) {
                for (BlockPos src : group) {
                    for (Direction d : Direction.values()) {
                        long n = src.relative(d).asLong();
                        if (!lines.contains(n)) continue;
                        int old = side.getOrDefault(n, 0);
                        if (old != 0 && old != label) {
                            burnOrTrip(BlockPos.of(n));
                            return;
                        }
                        if (old == 0) {
                            side.put(n, label);
                            queue.enqueue(n);
                        }
                    }
                }
                label++;
            }
            while (!queue.isEmpty()) {
                long at = queue.dequeueLong();
                int mine = side.get(at);
                BlockPos p = BlockPos.of(at);
                for (Direction d : Direction.values()) {
                    long n = p.relative(d).asLong();
                    if (!lines.contains(n)) continue;
                    int other = side.getOrDefault(n, 0);
                    if (other == 0) {
                        side.put(n, mine);
                        queue.enqueue(n);
                    } else if (other != mine) {
                        burnOrTrip(BlockPos.of(n));
                        return;
                    }
                }
            }
        }

        private void burnOrTrip(BlockPos meet) {
            BlockPos breaker = nearestBreaker(meet, io.github.muxue1230.mi.api.energy.CurrentType.DC);
            if (breaker == null) {
                BlockState bs = level.getBlockState(meet);
                if (bs.getBlock() instanceof BreakerBlock b && b.protects(io.github.muxue1230.mi.api.energy.CurrentType.DC)) breaker = meet;
            }
            if (breaker != null) {
                ((BreakerBlock) level.getBlockState(breaker).getBlock()).trip(level, breaker);
                return;
            }
            io.github.muxue1230.mi.machines.effect.MachineEffects.burst(level, meet, true);
            level.destroyBlock(meet, false);
            net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.parse("mi:copper_scrap"))
                    .ifPresent(item -> net.minecraft.world.level.block.Block.popResource(level, meet, new net.minecraft.world.item.ItemStack(item)));
            level.playSound(null, meet, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 1.6f);
            LineNetworks.this.invalidate(meet);
        }
    }

    /**
     * 带载转速：负载扭矩超过产出端最大扭矩 → 0（堵转）；否则受功率限制 ω = min(ω₀, P / T)。
     *
     * @param rpm       空载转速
     * @param power     产出端能提供的功率 W
     * @param load      负载扭矩 N·m
     * @param maxTorque 产出端最大扭矩之和 N·m
     */
    public static double loadedRpm(double rpm, double power, double load, double maxTorque) {
        if (load <= 0) return rpm;
        if (load > maxTorque) return 0;
        double omega = Math.min(EnergyEndpoint.radPerSecond(rpm), power / load);
        return omega * 30 / Math.PI;
    }

    static boolean explosions() {
        return MiServerConfig.overvoltageExplosion;
    }

    /** 被倒拖的发电机在网络里的取用端一面。 */
    private record Motoring(EnergyEndpoint gen) implements EnergyEndpoint {
        @Override public EnergyMedium medium() { return gen.medium(); }
        @Override public @Nullable VoltageTier tier() { return gen.tier(); }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }
        @Override public long demand() { return gen.motoringDemand(); }
        @Override public long accept(long joules, double rpm) { return gen.acceptMotoring(joules); }
    }
}

package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.unit.FixedMath;
import io.github.muxue1230.mi.energy.ElectricGridSolver;
import io.github.muxue1230.mi.energy.LineBudget;
import io.github.muxue1230.mi.energy.LineFlow;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Material-aware routing and energy settlement, owned by one cached LineNetworks.Net. */
final class ServiceNetwork {
    private static final Direction[] SIDES = Direction.values();
    private final ServerLevel level;
    private final LineBlock type;
    private final boolean electrical;
    private final Long2IntOpenHashMap indices;
    private final BlockPos[] positions;
    private final ServiceEntity[] parts;
    private final double[] weight, limit;
    private final LineFlow flow;
    private final LineBudget budget = new LineBudget();
    private double shaftTorque, shaftEfficiency;
    private double seconds;
    private long now;

    ServiceNetwork(ServerLevel level, LineBlock type, LongOpenHashSet lines) {
        this.level = level;
        this.type = type;
        electrical = type.tier() != null;
        int n = lines.size();
        indices = new Long2IntOpenHashMap(n);
        indices.defaultReturnValue(-1);
        positions = new BlockPos[n];
        parts = new ServiceEntity[n];
        weight = new double[n];
        limit = new double[n];
        int[] parent = new int[n];
        var from = new IntArrayList();
        var to = new IntArrayList();
        // The loaded component has already passed mutual side checks in LineNetworks.build.
        // All members have six-way connections, or are shafts on the same axis.
        long root = Long.MAX_VALUE;
        for (long p : lines) root = Math.min(root, p);
        positions[0] = BlockPos.of(root);
        indices.put(root, 0);
        parent[0] = -1;
        for (int i = 0; i < n; i++) {
            for (Direction d : SIDES) {
                long adjacent = BlockPos.offset(positions[i].asLong(), d);
                if (!lines.contains(adjacent)) continue;
                int j = indices.get(adjacent);
                if (j == -1) {
                    j = indices.size();
                    indices.put(adjacent, j);
                    parent[j] = i;
                    positions[j] = BlockPos.of(adjacent);
                } else if (i < j && parent[j] != i) {
                    from.add(i);
                    to.add(j);
                }
            }
        }
        flow = new LineFlow(parent, from.toIntArray(), to.toIntArray());
    }

    /** Refresh only on a solve. Never keep a removed tile as the target of a heat deposit. */
    boolean sample(long ticks) {
        now = level.getGameTime();
        seconds = ticks / 20.0;
        shaftTorque = Double.POSITIVE_INFINITY;
        shaftEfficiency = 1;
        for (int i = 0; i < positions.length; i++) {
            BlockPos pos = positions[i];
            if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof LineBlock line)) return false;
            parts[i] = level.getBlockEntity(pos) instanceof ServiceEntity e ? e : null;
            var unit = parts[i] == null ? null : parts[i].service();
            if (unit != null && unit.unavailable(now)) return false;
            if (unit != null) unit.work(now, seconds, 0, 0, 0);
            limit[i] = Double.POSITIVE_INFINITY;
            if (electrical) {
                weight[i] = unit == null ? line.ohmPerBlock() : unit.resistance(line.ohmPerBlock(), now);
                if (unit != null) limit[i] = type.tier().lineCapacity() * unit.derating(now);
            } else {
                double efficiency = type.isShaft() ? 1 : 1 - line.ohmPerBlock();
                if (unit != null && unit.rating() != null) {
                    efficiency = unit.efficiency(efficiency, now);
                    if (type.isShaft()) {
                        shaftTorque = Math.min(shaftTorque, unit.torque(shaftTorque, now));
                        shaftEfficiency = Math.max(.05, shaftEfficiency * efficiency);
                    } else {
                        limit[i] = unit.design().watts() * unit.throughput(now);
                    }
                }
                // Log attenuation sums along series paths.
                weight[i] = -Math.log(efficiency);
            }
        }
        return true;
    }

    double shaftTorque() { return shaftTorque; }
    double shaftEfficiency() { return shaftEfficiency; }

    private int contact(EnergyEndpoint endpoint, BlockPos pos) {
        boolean sided = level.getBlockEntity(pos) instanceof EnergyEndpoints.Sided;
        for (Direction d : SIDES) {
            int at = indices.get(BlockPos.offset(pos.asLong(), d));
            if (at >= 0 && (!sided || EnergyEndpoints.find(level, pos, type.medium(), d) == endpoint)) return at;
        }
        return -1;
    }

    record Result(long delivered, double lostWatts) {}
    private record Estimate(double loss, double sum, long capacity) {}

    private Estimate estimate(int[] sources, long[] offers, long supply, int[] sinks, long[] amounts,
                              long delivered, boolean ac) {
        flow.reset();
        if (delivered == 0 || supply == 0) return new Estimate(0, 0, 0);
        for (int i = 0; i < sources.length; i++) flow.terminal(sources[i], offers[i] / (double) supply);
        for (int i = 0; i < sinks.length; i++) flow.terminal(sinks[i], -amounts[i] / (double) delivered);
        flow.solve(weight);
        double sum = 0, length = 0, capacity = Double.POSITIVE_INFINITY;
        for (int i = 0; i < positions.length; i++) {
            double share = flow.share(i);
            if (share < 1e-12) continue;
            length += share;
            sum += weight[i] * (electrical ? flow.squared(i) : share);
            capacity = Math.min(capacity, limit[i] / share);
        }
        double loss;
        if (electrical) {
            double current = delivered / (seconds * type.tier().ratedVoltage());
            loss = current * current * seconds * sum * (ac ? 1 + length / LineNetworks.AC_LENGTH_SCALE : 1);
        } else {
            // Preserve the original 50% maximum jacket leakage, bound shaft friction to 95%.
            loss = delivered * Math.expm1(Math.min(Math.log(type.isShaft() ? 20 : 2), sum));
        }
        return new Estimate(loss, sum, (long) (capacity * seconds));
    }

    /** Dispatch in proportion to available generation, the same mix used to compute branch currents. */
    private static long debit(List<EnergyEndpoint> generators, long[] offers, long supply, long request) {
        long taken = 0;
        for (int i = 0; i < offers.length && taken < request && supply > 0; i++) {
            long cap = Math.min(supply, offers[i]);
            long share = FixedMath.mulDiv(request - taken, cap, supply);
            if (share > 0) taken += generators.get(i).extract(share);
            supply -= cap;
        }
        // A limited port may have declined some of its advertised share.
        for (int i = 0; i < offers.length && taken < request; i++) {
            var port = generators.get(i);
            long n = Math.min(request - taken, port.available());
            if (n > 0) taken += port.extract(n);
        }
        return taken;
    }

    Result transfer(List<EnergyEndpoint> generators, List<EnergyEndpoint> consumers,
                    Set<EnergyEndpoint> charging, Map<EnergyEndpoint, BlockPos> where, double rpm, CurrentType current) {
        int[] sources = new int[generators.size()], sinks = new int[consumers.size()];
        long[] offers = new long[sources.length], amounts = new long[sinks.length];
        long supply = 0;
        for (int i = 0; i < sources.length; i++) {
            var e = generators.get(i);
            sources[i] = contact(e, where.get(e));
            if (sources[i] < 0) return new Result(0, 0);
            offers[i] = Math.max(0, e.available());
            supply = FixedMath.add(supply, offers[i]);
        }
        if (supply <= 0) return new Result(0, 0);
        var requests = new ArrayList<ElectricGridSolver.Consumer>(sinks.length);
        for (int i = 0; i < sinks.length; i++) {
            var e = consumers.get(i);
            sinks[i] = contact(e, where.get(e));
            if (sinks[i] < 0) return new Result(0, 0);
            requests.add(new ElectricGridSolver.Consumer(i, charging.contains(e) ? -1 : 0, e.demand()));
        }

        boolean ac = current == CurrentType.AC;
        long ceiling = supply;
        if (electrical) ceiling = Math.min(ceiling, (long) (type.tier().lineCapacity() * seconds));
        if (type.isShaft()) ceiling = Math.min(ceiling, (long) (shaftTorque * EnergyEndpoint.radPerSecond(rpm) * seconds));
        // At a storage-priority boundary the allocation mix changes. Reprice before committing
        // any port. The ceiling only decreases, so the loop remains bounded even with ties.
        for (int iteration = 0; iteration < 5; iteration++) {
            var plan = ElectricGridSolver.solve(ceiling, requests);
            for (var a : plan.allocations()) amounts[a.id()] = a.granted();
            var estimate = estimate(sources, offers, supply, sinks, amounts, plan.delivered(), ac);
            long next = Math.min(estimate.capacity, budget.affordable(supply, plan.delivered(), estimate.loss, electrical));
            if (next >= plan.delivered()) break;
            ceiling = next;
            if (iteration == 4) {
                for (var a : ElectricGridSolver.solve(ceiling, requests).allocations()) amounts[a.id()] = a.granted();
            }
        }

        long delivered = 0;
        for (int i = 0; i < sinks.length; i++) {
            // A full shaft buffer still needs a rotation heartbeat to start its next recipe.
            if (amounts[i] > 0 || type.isShaft()) {
                amounts[i] = Math.clamp(consumers.get(i).accept(amounts[i], rpm), 0, amounts[i]);
                delivered += amounts[i];
            }
        }
        if (delivered == 0) return new Result(0, 0);
        var actual = estimate(sources, offers, supply, sinks, amounts, delivered, ac);
        long paid = debit(generators, offers, supply, budget.quote(supply, delivered, actual.loss));
        var payment = budget.settle(Math.max(delivered, paid), delivered, actual.loss);
        for (int i = 0; i < positions.length; i++) {
            var part = parts[i];
            if (part == null || flow.share(i) < 1e-12) continue;
            double fraction = electrical ? flow.squared(i) : flow.share(i);
            double heat = actual.sum > 0 ? payment.heat() * weight[i] * fraction / actual.sum : 0;
            double amps = electrical ? Math.sqrt(fraction) * delivered / (seconds * type.tier().ratedVoltage()) : 0;
            var unit = part.service();
            unit.work(now, seconds, delivered * flow.share(i) + heat, heat, amps);
            // Mark the chunk dirty without broadcasting comparator updates down an entire line.
            if (heat > 0 || unit.fitted()) level.blockEntityChanged(positions[i]);
        }
        return new Result(delivered, payment.heat() / seconds);
    }
}

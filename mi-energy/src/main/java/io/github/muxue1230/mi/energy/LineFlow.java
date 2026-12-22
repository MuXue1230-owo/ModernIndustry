package io.github.muxue1230.mi.energy;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Reusable lumped network. A section has a central junction and half its resistance on each arm.
 * The caller numbers a spanning tree in parent-before-child order and supplies the remaining links.
 * Transfers are normalised to one unit of delivered work. No world state or time step lives here.
 */
public final class LineFlow {
    private final int[] parent, from, to;
    private final int[][] loops;
    private final double[] flow, resistance, absolute, squared;

    public LineFlow(int[] parent, int[] from, int[] to) {
        int n = parent.length;
        if (n == 0 || parent[0] != -1 || from.length != to.length) throw new IllegalArgumentException("topology");
        this.parent = parent.clone();
        this.from = from.clone();
        this.to = to.clone();
        flow = new double[n + from.length];
        resistance = new double[flow.length];
        absolute = new double[n];
        squared = new double[n];
        int[] depth = new int[n];
        for (int i = 1; i < n; i++) {
            if (parent[i] < 0 || parent[i] >= i) throw new IllegalArgumentException("parent");
            depth[i] = depth[parent[i]] + 1;
        }

        // A dense player-built mesh must not turn a tick into quadratic work. A skipped cycle
        // stays on the spanning tree. Its nodes still obey current balance exactly.
        int budget = Math.max(2048, 8 * flow.length);
        var cycles = new ArrayList<int[]>();
        int[] scratch = new int[Math.min(n + 1, budget)];
        for (int i = 0; i < from.length && budget > 0; i++) {
            int a = from[i], b = to[i], size = 0;
            scratch[size++] = n + i; // from -> to, then back up the tree
            while (a != b && size < budget) {
                if (depth[b] >= depth[a]) {
                    scratch[size++] = b;
                    b = parent[b];
                } else {
                    scratch[size++] = -a;
                    a = parent[a];
                }
            }
            budget -= size;
            if (a == b) cycles.add(Arrays.copyOf(scratch, size));
        }
        loops = cycles.toArray(int[][]::new);
    }

    public void reset() {
        Arrays.fill(flow, 0);
        Arrays.fill(absolute, 0);
        Arrays.fill(squared, 0);
    }

    /** One terminal per port. Positive = injection, negative = withdrawal. */
    public void terminal(int node, double share) {
        flow[node] += share;
        arm(node, share);
    }

    private void arm(int node, double share) {
        absolute[node] += Math.abs(share) * .5;
        squared[node] += share * share * .5;
    }

    public void solve(double[] weight) {
        int n = parent.length;
        if (weight.length != n) throw new IllegalArgumentException("weights");
        for (int i = n - 1; i > 0; i--) {
            flow[parent[i]] += flow[i];
            resistance[i] = .5 * (weight[i] + weight[parent[i]]);
        }
        for (int i = 0; i < from.length; i++) resistance[n + i] = .5 * (weight[from[i]] + weight[to[i]]);
        // Each cycle correction eliminates its voltage imbalance, preserving Kirchhoff's
        // junction law. Exact for a single ring. Interacting cycles converge iteratively.
        for (int pass = 0; pass < 12 && loops.length > 0; pass++) {
            double largest = 0;
            for (int[] loop : loops) {
                double drop = 0, total = 0;
                for (int edge : loop) {
                    int i = Math.abs(edge);
                    drop += (edge > 0 ? flow[i] : -flow[i]) * resistance[i];
                    total += resistance[i];
                }
                if (total <= 0) continue;
                double delta = drop / total;
                largest = Math.max(largest, Math.abs(delta));
                for (int edge : loop) flow[Math.abs(edge)] -= edge > 0 ? delta : -delta;
            }
            if (largest < 1e-10) break;
        }
        for (int i = 1; i < n; i++) {
            arm(i, flow[i]);
            arm(parent[i], flow[i]);
        }
        for (int i = 0; i < from.length; i++) {
            arm(from[i], flow[n + i]);
            arm(to[i], flow[n + i]);
        }
    }

    /** Absolute (heat, shaft) or mean squared (electrical) flow at a junction. */
    public double share(int index) { return absolute[index]; }
    public double squared(int index) { return squared[index]; }
}

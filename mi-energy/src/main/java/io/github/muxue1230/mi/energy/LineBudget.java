package io.github.muxue1230.mi.energy;

/**
 * The grid dispatches integral joules. Prepay sub-joule losses, then use that credit on the
 * following transfer. Invalidating a network can only discard credit, never create heat.
 */
public final class LineBudget {
    private double credit;

    /** At this allocation mix, find work x such that x + k*x² (electric) or x + k*x fits. */
    public long affordable(long supply, long requested, double loss, boolean electric) {
        if (requested <= 0 || supply <= 0) return 0;
        if (loss <= 0) return Math.min(requested, supply);
        double room = supply + credit;
        if (requested + loss <= room) return requested;
        double rate = loss / requested;
        double allowed = electric ? 2 * room / (1 + Math.sqrt(1 + 4 * rate * room / requested))
                : room / (1 + rate);
        return Math.max(0, Math.min(Math.min(requested, supply), (long) Math.floor(Math.nextUp(allowed))));
    }

    public long quote(long supply, long delivered, double loss) {
        if (delivered == 0) return 0;
        return delivered + Math.min(supply - delivered, Math.max(0L, (long) Math.ceil(loss - credit)));
    }

    public record Payment(long debited, double heat) {}

    /** Reprice only accepted loads. Never heat more than has actually been paid for. */
    public Payment settle(long supply, long delivered, double loss) {
        if (delivered < 0 || delivered > supply || !Double.isFinite(loss) || loss < 0) {
            throw new IllegalArgumentException("invalid line transfer");
        }
        if (delivered == 0 || loss == 0) return new Payment(delivered, 0);
        long paid = quote(supply, delivered, loss) - delivered;
        double heat = Math.min(loss, paid + credit);
        credit = Math.clamp(paid + credit - heat, 0, Math.nextDown(1.0));
        return new Payment(delivered + paid, heat);
    }
}

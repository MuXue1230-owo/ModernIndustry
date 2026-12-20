package io.github.muxue1230.mi.plc.runtime;

import java.util.function.BooleanSupplier;

/** One polling type for boot, direct scans and workers. Only the owner of a ticket can signal it. */
public final class ScanCancellation implements BooleanSupplier {
    public static final BooleanSupplier NONE = new ScanCancellation();

    private volatile boolean requested;

    ScanCancellation() {}

    void request() {
        if (this == NONE) throw new IllegalStateException("No cancellable scan");
        requested = true;
    }

    @Override public boolean getAsBoolean() { return requested; }
}

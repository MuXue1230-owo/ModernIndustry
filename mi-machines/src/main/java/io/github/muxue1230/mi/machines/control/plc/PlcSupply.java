package io.github.muxue1230.mi.machines.control.plc;

/** One 50 ms supply interval. mainDraw includes battery charging and is never greater than stored energy. */
record PlcSupply(boolean powered, int mainDraw, int backupAfter) {
    static final double THROTTLE_C = 85, SHUTDOWN_C = 105;

    static int cycles(int budget, double celsius) {
        if (!Double.isFinite(celsius) || celsius > SHUTDOWN_C) return 0;
        return celsius > THROTTLE_C ? Math.max(1, budget / 2) : budget;
    }

    static PlcSupply draw(int demand, long available, int backup, boolean installed) {
        if (demand < 1 || available < 0 || backup < 0 || backup > PlcUpsItem.CAPACITY || !installed && backup > 0)
            throw new IllegalArgumentException("Invalid PLC supply");
        int fromMain = (int) Math.min(available, demand);
        int deficit = demand - fromMain;
        if ((long) fromMain * 5 < (long) demand * 4) {
            if (backup < deficit) return new PlcSupply(false, 0, backup);
            return new PlcSupply(true, fromMain, backup - deficit);
        }
        // Keep at least half of the 20 kJ input buffer for the PLC itself. Never charge on a brownout.
        int charge = installed && deficit == 0
                ? (int) Math.min(Math.min(200, PlcUpsItem.CAPACITY - backup), Math.max(0, available - demand - 10_000)) : 0;
        return new PlcSupply(true, fromMain + charge, backup + charge);
    }

    /** Lumped heat capacity 1.6 kJ/K, passive chassis loss 125 W/K. */
    static double nextTemperature(double current, double ambient, double watts) {
        return current + (watts - (current - ambient) * 125) / (20 * 1600);
    }
}

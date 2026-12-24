package ua.akrgames.akrbores.lag;

final class LagProtectionState {
    private final double lowTps;
    private final double highMspt;
    private final double recoveryTps;
    private final double recoveryMspt;
    private final int activationSamples;
    private final int recoverySamples;
    private boolean throttled;
    private int consecutiveSamples;

    LagProtectionState(double lowTps, double highMspt, double recoveryTps, double recoveryMspt,
                       int activationSamples, int recoverySamples, boolean throttled) {
        this.lowTps = lowTps;
        this.highMspt = highMspt;
        this.recoveryTps = recoveryTps;
        this.recoveryMspt = recoveryMspt;
        this.activationSamples = activationSamples;
        this.recoverySamples = recoverySamples;
        this.throttled = throttled;
    }

    boolean sample(double tps, double mspt) {
        return sample(tps, mspt, true);
    }

    boolean sample(double tps, double mspt, boolean enoughActiveBores) {
        if (!enoughActiveBores) {
            boolean changed = throttled;
            throttled = false;
            consecutiveSamples = 0;
            return changed;
        }
        boolean condition = throttled
                ? Double.isFinite(tps) && tps >= recoveryTps
                    && (!Double.isFinite(mspt) || mspt <= recoveryMspt)
                : (Double.isFinite(tps) && tps < lowTps)
                    || (Double.isFinite(mspt) && mspt > highMspt);
        consecutiveSamples = condition ? consecutiveSamples + 1 : 0;
        if (consecutiveSamples >= (throttled ? recoverySamples : activationSamples)) {
            throttled = !throttled;
            consecutiveSamples = 0;
            return true;
        }
        return false;
    }

    boolean isThrottled() {
        return throttled;
    }
}

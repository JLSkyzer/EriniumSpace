package fr.eriniumgroup.space.core.internal;

/** Laisse passer une fois par intervalle : pour ce qu'une panne ou un client peut répéter sans fin, comme un journal. */
public final class Throttle {
    private final long interval;
    private boolean passed;
    private long last;

    public Throttle(long intervalMillis) {
        this.interval = intervalMillis;
    }

    /** @param nowMillis une heure qui ne recule pas */
    public synchronized boolean pass(long nowMillis) {
        if (passed && nowMillis - last < interval) {
            return false;
        }
        passed = true;
        last = nowMillis;
        return true;
    }
}

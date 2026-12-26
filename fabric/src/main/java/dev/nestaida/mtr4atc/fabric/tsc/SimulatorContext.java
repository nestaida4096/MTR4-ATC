package dev.nestaida.mtr4atc.fabric.tsc;

import org.mtr.core.simulation.Simulator;

/** Identifies the TSC simulator currently executing a synchronous simulation callback. */
public final class SimulatorContext {
    private static final ThreadLocal<Simulator> CURRENT = new ThreadLocal<>();

    private SimulatorContext() {}

    public static Simulator current() { return CURRENT.get(); }

    public static Simulator enter(Simulator simulator) {
        Simulator previous = CURRENT.get();
        CURRENT.set(simulator);
        return previous;
    }

    public static void exit(Simulator previous) {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}

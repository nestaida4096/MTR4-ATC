package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.VehicleCommandMailbox;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Server-authoritative adapter from runtime consist identity to a one-shot integer mailbox.
 * Live MTR objects are retained only as short-lived dispatch handles; all validation and mailbox
 * publication happen inside the owning TSC Simulator.run task.
 */
public final class VehicleCommandDispatcher {
    private static final long TARGET_TTL_NANOS = 10_000_000_000L;
    private static final VehicleCommandMailbox MAILBOX = new VehicleCommandMailbox(8192);
    private static final ConcurrentHashMap<Key, Target> TARGETS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private VehicleCommandDispatcher() {}

    /** Called from the server-side Vehicle.simulate callback while SimulatorContext is active. */
    public static void register(Vehicle vehicle, Simulator simulator) {
        if (vehicle == null || simulator == null) return;
        Key key = new Key(simulator.dimension, vehicle.getId());
        Target target = TARGETS.compute(key, (ignored, current) -> {
            if (current != null && current.vehicle == vehicle && current.simulator == simulator) {
                current.lastSeenNanos = System.nanoTime();
                return current;
            }
            return new Target(vehicle, simulator, System.nanoTime());
        });
    }

    /**
     * Schedules an opaque signed 32-bit command for the exact live target.
     * Returns false only when no recent target is registered; actual publication is asynchronous.
     */
    public static boolean submit(String dimension, long consistId, int value) {
        if (dimension == null || dimension.isBlank()) return false;
        Key key = new Key(dimension, consistId);
        Target target = TARGETS.get(key);
        if (target == null || System.nanoTime() - target.lastSeenNanos > TARGET_TTL_NANOS) return false;

        long sequence = SEQUENCE.incrementAndGet();
        target.simulator.run(() -> {
            if (TARGETS.get(key) != target) return;
            if (!target.vehicle.isValid()) return;
            if (target.vehicle.getId() != consistId) return;
            if (!target.simulator.dimension.equals(dimension)) return;
            MAILBOX.publish(dimension, consistId, sequence, value);
        });
        return true;
    }

    /** One-shot read for a future server-side vehicle-script bridge. */
    public static Integer consume(String dimension, long consistId) {
        return MAILBOX.consume(dimension, consistId);
    }

    /** Called from the logical server tick; expires stale dispatch handles without touching MTR objects. */
    public static void expireTargets(long nowNanos) {
        TARGETS.entrySet().removeIf(entry -> nowNanos - entry.getValue().lastSeenNanos > TARGET_TTL_NANOS);
    }

    public static int trackedTargets() {
        return TARGETS.size();
    }

    public static int pendingCommands() {
        return MAILBOX.pendingCount();
    }

    public static void clear() {
        TARGETS.clear();
        MAILBOX.clear();
    }

    private record Key(String dimension, long consistId) {}

    private static final class Target {
        private final Vehicle vehicle;
        private final Simulator simulator;
        private volatile long lastSeenNanos;

        private Target(Vehicle vehicle, Simulator simulator, long lastSeenNanos) {
            this.vehicle = vehicle;
            this.simulator = simulator;
            this.lastSeenNanos = lastSeenNanos;
        }
    }
}

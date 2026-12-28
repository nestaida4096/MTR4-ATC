package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.VehicleSignalStateStore;
import dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Read-only client query endpoint for the latest server-accepted train signal integer. */
public final class VehicleSignalStateNetworking {
    public static final Identifier REQUEST = Mtr4AtcFabric.id("signal_state_request");
    public static final Identifier RESPONSE = Mtr4AtcFabric.id("signal_state_response");
    private static final int MAX_TRACKED_PLAYERS = 4096;
    private static final int MAX_REQUESTS_PER_WINDOW = 12;
    private static final long WINDOW_NANOS = 1_000_000_000L;
    private static final Map<UUID, RateWindow> RATE_WINDOWS = new HashMap<>();
    private static final Map<String, Long> UNKNOWN_LOG_TIMES = new ConcurrentHashMap<>();

    private VehicleSignalStateNetworking() {}

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(REQUEST, (server, player, handler, buf, responseSender) -> {
            long requestId = buf.readLong();
            long trainId = buf.readLong();
            if (requestId <= 0) return;
            server.execute(() -> respond(player, requestId, trainId));
        });
    }

    private static void respond(ServerPlayerEntity player, long requestId, long trainId) {
        if (!allow(player.getUuid(), System.nanoTime())) {
            send(player, requestId, trainId, 3, 0, -1);
            return;
        }
        var dimensionId = player.getServerWorld().getRegistryKey().getValue();
        // MTR 4.0.5 keys Simulator.dimension as namespace/path, while Minecraft
        // Identifier.toString() uses namespace:path. Keep query keys identical to
        // the format used by VehicleSnapshotBridge and VehicleCommandDispatcher.
        String dimension = dimensionId.getNamespace() + "/" + dimensionId.getPath();
        VehicleSignalStateStore.Lookup lookup = VehicleCommandDispatcher.latestSignalState(dimension, trainId);
        if (lookup.status() == VehicleSignalStateStore.Status.UNKNOWN && shouldLogUnknown(player, dimension, trainId)) {
            Mtr4AtcFabric.LOGGER.warn(
                    "Signal-state query returned UNKNOWN_TRAIN: player={} dimension={} consistId={} {}",
                    player.getGameProfile().getName(), dimension, trainId,
                    VehicleCommandDispatcher.signalStateDiagnostics(dimension, trainId));
        }
        int status = switch (lookup.status()) {
            case AVAILABLE -> 0;
            case UNAVAILABLE -> 1;
            case STALE -> 2;
            case UNKNOWN -> 4;
        };
        long ageMillis = lookup.ageNanos() < 0 ? -1 : lookup.ageNanos() / 1_000_000L;
        send(player, requestId, trainId, status, lookup.value(), ageMillis);
    }

    private static synchronized boolean allow(UUID playerId, long now) {
        RATE_WINDOWS.entrySet().removeIf(entry -> now - entry.getValue().windowStartNanos > 60_000_000_000L);
        if (!RATE_WINDOWS.containsKey(playerId) && RATE_WINDOWS.size() >= MAX_TRACKED_PLAYERS) return false;
        RateWindow window = RATE_WINDOWS.computeIfAbsent(playerId, ignored -> new RateWindow(now, 0));
        if (now - window.windowStartNanos >= WINDOW_NANOS) {
            window.windowStartNanos = now;
            window.count = 0;
        }
        if (++window.count > MAX_REQUESTS_PER_WINDOW) return false;
        return true;
    }

    private static void send(ServerPlayerEntity player, long requestId, long trainId,
                             int status, int value, long ageMillis) {
        PacketByteBuf response = PacketByteBufs.create();
        response.writeLong(requestId);
        response.writeLong(trainId);
        response.writeVarInt(status);
        response.writeInt(value);
        response.writeLong(ageMillis);
        ServerPlayNetworking.send(player, RESPONSE, response);
    }

    private static boolean shouldLogUnknown(ServerPlayerEntity player, String dimension, long trainId) {
        long now = System.nanoTime();
        String key = player.getUuid() + "|" + dimension + "|" + trainId;
        Long previous = UNKNOWN_LOG_TIMES.put(key, now);
        if (UNKNOWN_LOG_TIMES.size() > 4096) {
            UNKNOWN_LOG_TIMES.entrySet().removeIf(entry -> now - entry.getValue() > 60_000_000_000L);
        }
        return previous == null || now - previous > 5_000_000_000L;
    }

    public static synchronized void clear() { RATE_WINDOWS.clear(); UNKNOWN_LOG_TIMES.clear(); }

    private static final class RateWindow {
        private long windowStartNanos;
        private int count;
        private RateWindow(long windowStartNanos, int count) {
            this.windowStartNanos = windowStartNanos;
            this.count = count;
        }
    }
}

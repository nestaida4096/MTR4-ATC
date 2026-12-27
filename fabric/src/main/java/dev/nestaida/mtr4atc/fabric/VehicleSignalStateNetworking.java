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

/** Read-only client query endpoint for the latest server-accepted train signal integer. */
public final class VehicleSignalStateNetworking {
    public static final Identifier REQUEST = Mtr4AtcFabric.id("signal_state_request");
    public static final Identifier RESPONSE = Mtr4AtcFabric.id("signal_state_response");
    private static final int MAX_TRACKED_PLAYERS = 4096;
    private static final int MAX_REQUESTS_PER_WINDOW = 12;
    private static final long WINDOW_NANOS = 1_000_000_000L;
    private static final Map<UUID, RateWindow> RATE_WINDOWS = new HashMap<>();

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
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        VehicleSignalStateStore.Lookup lookup = VehicleCommandDispatcher.latestSignalState(dimension, trainId);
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
        RATE_WINDOWS.entrySet().removeIf(entry -> now - entry.getValue().windowStartNanos > 60_000_000_000L);\n        if (!RATE_WINDOWS.containsKey(playerId) && RATE_WINDOWS.size() >= MAX_TRACKED_PLAYERS) return false;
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

    public static synchronized void clear() { RATE_WINDOWS.clear(); }

    private static final class RateWindow {
        private long windowStartNanos;
        private int count;
        private RateWindow(long windowStartNanos, int count) {
            this.windowStartNanos = windowStartNanos;
            this.count = count;
        }
    }
}

package dev.nestaida.mtr4atc.fabric.client.api;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Public read-only client API for querying the latest server signal integer for an MTR runtime train ID.
 * Results are asynchronous and callbacks run on the client thread.
 */
public final class VehicleSignalStateApi {
    private static final Identifier REQUEST = Mtr4AtcFabric.id("signal_state_request");
    private static final Identifier RESPONSE = Mtr4AtcFabric.id("signal_state_response");
    private static final int MAX_PENDING = 256;
    private static final AtomicLong NEXT_REQUEST_ID = new AtomicLong(1);
    private static final ConcurrentHashMap<Long, Pending> PENDING = new ConcurrentHashMap<>();

    private VehicleSignalStateApi() {}

    /**
     * Requests the most recent server-accepted signal state for a runtime consist ID.
     * @return positive request ID, or -1 if disconnected or the pending queue is full.
     */
    public static synchronized long requestLatestSignalState(long trainId, Consumer<Result> callback) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.getNetworkHandler() == null || callback == null || PENDING.size() >= MAX_PENDING) return -1;
        long requestId = NEXT_REQUEST_ID.getAndIncrement();
        if (requestId <= 0) return -1;
        PENDING.put(requestId, new Pending(trainId, callback));
        PacketByteBuf request = PacketByteBufs.create();
        request.writeLong(requestId);
        request.writeLong(trainId);
        try {
            ClientPlayNetworking.send(REQUEST, request);
            return requestId;
        } catch (RuntimeException exception) {
            PENDING.remove(requestId);
            return -1;
        }
    }

    public static void registerReceiver() {
        ClientPlayNetworking.registerGlobalReceiver(RESPONSE, (client, handler, buf, responseSender) -> {
            long requestId = buf.readLong();
            long trainId = buf.readLong();
            int statusCode = buf.readVarInt();
            int value = buf.readInt();
            long ageMillis = buf.readLong();
            // Validate both correlation fields before consuming the callback. A malformed or
            // mismatched response must not discard a legitimate pending request.
            Pending pending = PENDING.get(requestId);
            if (pending == null || pending.trainId != trainId) return;
            if (!PENDING.remove(requestId, pending)) return;
            Status status = switch (statusCode) {
                case 0 -> Status.AVAILABLE;
                case 1 -> Status.NOT_YET_AVAILABLE;
                case 2 -> Status.STALE;
                case 3 -> Status.RATE_LIMITED;
                case 4 -> Status.UNKNOWN_TRAIN;
                default -> Status.PROTOCOL_ERROR;
            };
            Result result = new Result(trainId, status, value, ageMillis);
            client.execute(() -> pending.callback.accept(result));
        });
    }

    public static void clearPending() { PENDING.clear(); }

    public enum Status {
        AVAILABLE, NOT_YET_AVAILABLE, STALE, RATE_LIMITED, UNKNOWN_TRAIN, PROTOCOL_ERROR
    }

    /** value is meaningful only when status is AVAILABLE; every signed int remains a valid signal. */
    public record Result(long trainId, Status status, int value, long ageMillis) {}

    private record Pending(long trainId, Consumer<Result> callback) {}
}

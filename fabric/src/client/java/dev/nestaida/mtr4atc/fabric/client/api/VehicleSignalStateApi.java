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
    /**
     * Requests the latest signal state for a JCM/MTR vehicle wrapper without converting its
     * 64-bit runtime ID through a JavaScript Number.
     *
     * Pass the vehicle wrapper itself from a script:
     * {@code requestLatestSignalStateForVehicle(vehicle, callback)}.
     *
     * The wrapper's public zero-argument {@code getId()} method must return primitive
     * {@code long} or {@link Long}. Reflection boxes a primitive long as Long, preserving
     * all 64 bits before this method delegates to the regular request API.
     *
     * @return positive request ID, or -1 if disconnected, invalid, or the pending queue is full.
     * @throws IllegalArgumentException if the wrapper does not expose an exact long getId().
     */
    public static long requestLatestSignalStateForVehicle(Object vehicleWrapper, Consumer<Result> callback) {
        if (vehicleWrapper == null) {
            throw new IllegalArgumentException("vehicleWrapper must not be null");
        }
        if (callback == null) {
            return -1;
        }

        final long trainId;
        try {
            java.lang.reflect.Method getId = vehicleWrapper.getClass().getMethod("getId");
            Class<?> returnType = getId.getReturnType();
            if (returnType != long.class && returnType != Long.class) {
                throw new IllegalArgumentException(
                        "Vehicle wrapper getId() must return long or Long, got " + returnType.getName()
                );
            }
            Object rawId = getId.invoke(vehicleWrapper);
            if (!(rawId instanceof Long exactId)) {
                throw new IllegalArgumentException("Vehicle wrapper getId() returned null or a non-Long value");
            }
            trainId = exactId.longValue();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException(
                    "Could not read an exact 64-bit train ID from vehicle wrapper "
                            + vehicleWrapper.getClass().getName(),
                    exception
            );
        }

        return requestLatestSignalState(trainId, callback);
    }

    /**
     * Returns the wrapper's exact runtime ID as decimal text for scripting diagnostics.
     * Unlike concatenating getId() in JavaScript, this never converts the long to Number.
     */
    public static String getVehicleIdString(Object vehicleWrapper) {
        if (vehicleWrapper == null) {
            throw new IllegalArgumentException("vehicleWrapper must not be null");
        }
        try {
            java.lang.reflect.Method getId = vehicleWrapper.getClass().getMethod("getId");
            Class<?> returnType = getId.getReturnType();
            if (returnType != long.class && returnType != Long.class) {
                throw new IllegalArgumentException(
                        "Vehicle wrapper getId() must return long or Long, got " + returnType.getName()
                );
            }
            Object rawId = getId.invoke(vehicleWrapper);
            if (!(rawId instanceof Long exactId)) {
                throw new IllegalArgumentException("Vehicle wrapper getId() returned null or a non-Long value");
            }
            return Long.toString(exactId.longValue());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException(
                    "Could not read an exact 64-bit train ID from vehicle wrapper "
                            + vehicleWrapper.getClass().getName(),
                    exception
            );
        }
    }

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
    public record Result(long trainId, Status status, int value, long ageMillis) {
        /** Exact decimal representation safe for JavaScript engines with 53-bit Number integers. */
        public String trainIdString() {
            return Long.toString(trainId);
        }
    }

    private record Pending(long trainId, Consumer<Result> callback) {}
}

package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.api.VehicleSignalStateApi;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/** Registers the public read-only signal-state API. No route/graph management UI remains active. */
public final class Mtr4AtcClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        VehicleSignalStateApi.registerReceiver();
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> VehicleSignalStateApi.clearPending());
    }
}

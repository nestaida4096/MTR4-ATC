package dev.nestaida.mtr4atc.fabric.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Client-only registration for the ATC operator screen. */
public final class Mtr4AtcClient implements ClientModInitializer {
    private static KeyBinding openManagement;

    @Override
    public void onInitializeClient() {
        AtcClientNetworking.register();
        openManagement = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.mtr4_atc.open_management",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.mtr4_atc"
        ));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openManagement.wasPressed()) {
                if (client.player != null && client.currentScreen == null) {
                    client.setScreen(new AtcManagementScreen());
                }
            }
        });
    }
}

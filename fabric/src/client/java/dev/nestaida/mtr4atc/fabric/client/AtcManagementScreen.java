package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.client.MinecraftClient;

/** Entry screen for all operator-facing ATC configuration. */
public final class AtcManagementScreen extends UiEngineScreen {
    public AtcManagementScreen() {
        super(Text.translatable("screen.mtr4_atc.management"), new Identifier(Mtr4AtcFabric.MOD_ID, "ui/atc_management.xml"));
    }

    @Override
    protected void onUiReady() {
        bindClick("close", () -> {
            MinecraftClient.getInstance().setScreen(null);
        });
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}

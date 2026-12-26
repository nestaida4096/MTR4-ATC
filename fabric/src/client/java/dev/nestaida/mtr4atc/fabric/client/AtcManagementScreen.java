package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** Entry screen for all operator-facing ATC configuration. */
public final class AtcManagementScreen extends UiEngineScreen {
    public AtcManagementScreen() {
        super(Text.translatable("screen.mtr4_atc.management"), new Identifier(Mtr4AtcFabric.MOD_ID, "ui/atc_management.xml"));
    }

    @Override
    protected void onUiReady() {
        bindClick("close", () -> {
            if (minecraft != null) minecraft.setScreen(null);
        });
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}

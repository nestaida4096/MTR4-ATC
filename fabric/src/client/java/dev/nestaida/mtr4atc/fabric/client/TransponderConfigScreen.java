package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.TransponderConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;

public final class TransponderConfigScreen extends Screen {
    private final BlockPos terminalPos;
    private final Vec3d anchor;
    private String mode = "static";
    private TextFieldWidget settings;
    private String status = "保存済み設定を読み込み中...";
    private boolean saving;

    public TransponderConfigScreen(BlockPos terminalPos, Vec3d anchor) {
        super(Text.literal("地上子設定"));
        this.terminalPos = terminalPos.toImmutable();
        this.anchor = anchor;
    }
    public void setSaveResult(boolean success, String message) {
        saving = false;
        status = message;
    }
    public void setLoadedConfig(boolean success, String message, String loadedMode, String loadedSettings) {
        status = message;
        if (success) {
            mode = loadedMode;
            if (settings != null) settings.setText(loadedSettings);
        }
    }
    @Override protected void init() {
        int center = width / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("静的"), button -> {
            mode = "static"; status = "未保存: 静的モード";
        }).dimensions(center - 105, 54, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("動的"), button -> {
            mode = "dynamic"; status = "未保存: 動的モード";
        }).dimensions(center + 5, 54, 100, 20).build());
        settings = new TextFieldWidget(textRenderer, center - 150, 88, 300, 20, Text.literal("設定値"));
        settings.setMaxLength(2048);
        settings.setText("0");
        addDrawableChild(settings);
        addDrawableChild(ButtonWidget.builder(Text.literal("保存"), button -> save())
                .dimensions(center - 50, 120, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("閉じる"), button -> close())
                .dimensions(center - 50, 148, 100, 20).build());
        PacketByteBuf request = PacketByteBufs.create();
        request.writeBlockPos(terminalPos);
        ClientPlayNetworking.send(TransponderConfigurationNetworking.LOAD, request);
    }
    private void save() {
        if (saving) return;
        if (client == null || client.getNetworkHandler() == null) { status = "保存失敗: サーバー未接続"; return; }
        PacketByteBuf packet = PacketByteBufs.create();
        packet.writeBlockPos(terminalPos);
        packet.writeDouble(anchor.x); packet.writeDouble(anchor.y); packet.writeDouble(anchor.z);
        packet.writeString(mode, 16);
        packet.writeString(settings.getText(), 2048);
        ClientPlayNetworking.send(TransponderConfigurationNetworking.SAVE, packet);
        saving = true;
        status = "保存要求を送信しました。サーバー応答待ち...";
    }
    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 24, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("設定位置: " + anchor.x + ", " + anchor.y + ", " + anchor.z), width / 2, 40, 0xAAAAAA);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(status), width / 2, 178, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }
    @Override public boolean shouldPause() { return false; }
}

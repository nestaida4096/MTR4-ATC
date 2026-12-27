package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.TransponderConfigurationNetworking;
import dev.nestaida.mtr4atc.fabric.TransponderBlockEntity;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;

public final class TransponderConfigScreen extends Screen {
    private final BlockPos pos;
    private String mode = "static";
    private TextFieldWidget settings;
    private String status = "静的: 32bit整数 / 動的: clear safe maxDistance:value,...";

    public TransponderConfigScreen(BlockPos pos) {
        super(Text.literal("地上子設定"));
        this.pos = pos.toImmutable();
    }

    @Override
    protected void init() {
        int center = width / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("静的"), button -> {
            mode = "static";
            status = "静的モード: 32bit整数値を入力";
        }).dimensions(center - 105, 54, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("動的"), button -> {
            mode = "dynamic";
            status = "動的: clear safe maxDistance:value,...";
        }).dimensions(center + 5, 54, 100, 20).build());
        settings = new TextFieldWidget(textRenderer, center - 150, 88, 300, 20, Text.literal("設定値"));
        settings.setMaxLength(2048);
        settings.setText("0");
        addDrawableChild(settings);
        addDrawableChild(ButtonWidget.builder(Text.literal("保存"), button -> save())
                .dimensions(center - 50, 120, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("閉じる"), button -> close())
                .dimensions(center - 50, 148, 100, 20).build());
    }

    private void save() {
        if (client == null || client.getNetworkHandler() == null) return;
        PacketByteBuf packet = PacketByteBufs.create();
        packet.writeBlockPos(pos);
        packet.writeString(mode, 16);
        packet.writeString(settings.getText(), 2048);
        ClientPlayNetworking.send(TransponderConfigurationNetworking.SAVE, packet);
        status = "サーバーへ設定要求を送信しました。";
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 24, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(pos.toShortString()), width / 2, 40, 0xAAAAAA);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(status), width / 2, 178, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public boolean shouldPause() { return false; }
}

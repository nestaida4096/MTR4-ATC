package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiNode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import java.util.*;

/** Zoomable/pannable top-down MTR TSC rail map. It only renders server-sent immutable graph data. */
public final class RailGraphMapScreen extends UiEngineScreen {
    private AtcClientNetworking.Snapshot snapshot =
            new AtcClientNetworking.Snapshot("Loading TSC rail graph...", List.of(), List.of(), List.of());
    private final Set<String> selected = new LinkedHashSet<>();
    private double scale = 5;
    private double centerX, centerZ;
    private boolean fitted;
    private boolean dragging;
    private double lastMouseX, lastMouseY;
    private long lastPageRequestNanos;
    private String status = "レールをクリックして選択。右ドラッグで移動、ホイールで拡大縮小。";

    public RailGraphMapScreen() { super(Text.literal("MTR4-ATC Rail Graph")); }

    @Override protected UiNode createUi() {
        return new UiNode(UiNode.Kind.COLUMN, "root", "").width(UiNode.Sizing.FILL, 0)
                .height(UiNode.Sizing.FILL, 0);
    }

    @Override protected void onUiReady() {
        AtcClientNetworking.listen(value -> {
            boolean hadGraph = snapshot.graphAvailable();
            snapshot = value;
            if (!fitted && value.graphAvailable() && !value.graphEdges().isEmpty()) {
                fitGraph();
                requestGraphPage();
            }
            if (!value.graphAvailable()) status = value.graphStatus();
            else if (!value.status().isBlank() && !value.status().equals("Loaded current dimension.")) status = value.status();
            else if (!hadGraph) status = "TSCレールグラフを取得しました。";
            relayout();
        });
        AtcClientNetworking.refresh();
    }

    @Override public void removed() {
        AtcClientNetworking.listen(null);
        super.removed();
    }

    private void fitGraph() {
        if (snapshot.graphEdges().isEmpty()) return;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
            for (AtcClientNetworking.MapPoint point : edge.points()) {
                minX = Math.min(minX, point.x());
                maxX = Math.max(maxX, point.x());
                minZ = Math.min(minZ, point.z());
                maxZ = Math.max(maxZ, point.z());
            }
        }
        centerX = (minX + maxX) * 0.5;
        centerZ = (minZ + maxZ) * 0.5;
        double span = Math.max(16, Math.max(maxX - minX, maxZ - minZ));
        scale = Math.max(0.5, Math.min(12, Math.min((width - 80) / span, (height - 100) / span)));
        fitted = true;
    }

    private void requestGraphPage() {
        long now = System.nanoTime();
        if (now - lastPageRequestNanos < 150_000_000L) return;
        lastPageRequestNanos = now;
        double radius = Math.max(width, height) / Math.max(0.25, scale) * 0.75;
        AtcClientNetworking.refreshGraphPage(centerX, centerZ, Math.max(64, Math.min(4096, radius)));
    }

    private double screenX(double worldX) { return width * 0.5 + (worldX - centerX) * scale; }
    private double screenY(double worldZ) { return height * 0.5 + (worldZ - centerZ) * scale; }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xFF101820);
        context.fill(8, 34, width - 8, height - 34, 0xFF17232D);
        if (snapshot.graphAvailable()) {
            for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
                int color = selected.contains(edge.id()) ? 0xFFFFB347 : 0xFF6F9DB5;
                for (int point = 1; point < edge.points().size(); point++) {
                    AtcClientNetworking.MapPoint a = edge.points().get(point - 1);
                    AtcClientNetworking.MapPoint b = edge.points().get(point);
                    drawSegment(context, screenX(a.x()), screenY(a.z()),
                            screenX(b.x()), screenY(b.z()), color);
                }
            }
        }
        context.fill(8, 5, 82, 28, 0xFF34495E);
        context.drawText(textRenderer, "全体表示", 18, 12, 0xFFFFFFFF, true);
        context.fill(88, 5, 188, 28, 0xFF315D46);
        context.drawText(textRenderer, "閉塞として保存", 96, 12, 0xFFFFFFFF, true);
        context.fill(194, 5, 268, 28, 0xFF59413C);
        context.drawText(textRenderer, "選択解除", 205, 12, 0xFFFFFFFF, true);
        context.fill(274, 5, 366, 28, 0xFF34495E);
        context.drawText(textRenderer, "進路管理", 293, 12, 0xFFFFFFFF, true);
        context.drawText(textRenderer, "選択: " + selected.size() + " レール / revision " + snapshot.graphRevision(),
                278, 12, 0xFFE6EDF3, true);
        context.drawText(textRenderer, status, 12, height - 25, 0xFFE6EDF3, true);
        if (!snapshot.graphAvailable()) {
            context.drawText(textRenderer, "TSCレールグラフを取得できません: " + snapshot.graphStatus(),
                    18, height / 2, 0xFFFF7777, true);
        } else if (snapshot.graphTruncated()) {
            context.drawText(textRenderer, "表示範囲が上限に達しました。プレイヤー周辺の一部レールのみ表示しています。",
                    12, 38, 0xFFFFD27A, true);
        }
    }

    private void drawSegment(DrawContext context, double x1, double y1, double x2, double y2, int color) {
        double length = Math.hypot(x2 - x1, y2 - y1);
        int steps = Math.max(1, Math.min(4096, (int) Math.ceil(length)));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int x = (int) Math.round(x1 + (x2 - x1) * t);
            int y = (int) Math.round(y1 + (y2 - y1) * t);
            if (x >= 8 && x < width - 8 && y >= 34 && y < height - 34)
                context.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (y >= 5 && y <= 28 && button == 0) {
            if (x >= 8 && x <= 82) { fitGraph(); return true; }
            if (x >= 88 && x <= 188) {
                if (selected.isEmpty()) status = "先に閉塞に含めるレールを選択してください。";
                else { AtcClientNetworking.saveGraphSection(snapshot.graphRevision(), List.copyOf(selected)); status = "閉塞をサーバーに保存しています..."; }
                return true;
            }
            if (x >= 194 && x <= 268) { selected.clear(); status = "選択を解除しました。"; return true; }
            if (x >= 274 && x <= 366) {
                MinecraftClient.getInstance().setScreen(new AtcManagementScreen());
                return true;
            }
        }
        if (button == 1) { dragging = true; lastMouseX = x; lastMouseY = y; return true; }
        if (button == 0 && y >= 34 && y < height - 34 && snapshot.graphAvailable()) {
            AtcClientNetworking.GraphEdge nearest = null;
            double nearestDistance = 9;
            for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
                double distance = Double.POSITIVE_INFINITY;
                for (int point = 1; point < edge.points().size(); point++) {
                    AtcClientNetworking.MapPoint a = edge.points().get(point - 1);
                    AtcClientNetworking.MapPoint b = edge.points().get(point);
                    distance = Math.min(distance, distanceToSegment(x, y, screenX(a.x()), screenY(a.z()),
                            screenX(b.x()), screenY(b.z())));
                }
                if (distance < nearestDistance) { nearestDistance = distance; nearest = edge; }
            }
            if (nearest != null) {
                if (!selected.add(nearest.id())) selected.remove(nearest.id());
                status = "選択レール: " + selected.size();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragging && button == 1) {
            centerX -= dx / scale;
            centerZ -= dy / scale;
            lastMouseX = x; lastMouseY = y;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 1) { dragging = false; requestGraphPage(); return true; }
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double amount) {
        if (y >= 34 && y < height - 34) {
            double oldScale = scale;
            double nextScale = Math.max(0.25, Math.min(32, scale * (amount > 0 ? 1.15 : 1 / 1.15)));
            double worldX = centerX + (x - width * 0.5) / oldScale;
            double worldZ = centerZ + (y - height * 0.5) / oldScale;
            scale = nextScale;
            centerX = worldX - (x - width * 0.5) / scale;
            centerZ = worldZ - (y - height * 0.5) / scale;
            requestGraphPage();
            return true;
        }
        return super.mouseScrolled(x, y, amount);
    }

    private static double distanceToSegment(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1, dy = y2 - y1;
        double length = dx * dx + dy * dy;
        if (length == 0) return Math.hypot(px - x1, py - y1);
        double t = Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / length));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }
}

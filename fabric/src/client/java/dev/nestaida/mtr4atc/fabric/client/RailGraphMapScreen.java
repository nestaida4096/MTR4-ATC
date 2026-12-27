package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiNode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.*;

/** Zoomable/pannable top-down MTR TSC rail map. It only renders server-sent immutable graph data. */
public final class RailGraphMapScreen extends UiEngineScreen {
    private AtcClientNetworking.Snapshot snapshot =
            new AtcClientNetworking.Snapshot("Loading TSC rail graph...", List.of(), List.of(), List.of());
    private final Set<String> selected = new LinkedHashSet<>();
    private final String sourceSectionId;
    private final boolean splitMode;
    private final Set<String> previewSectionIds;
    private final Set<String> previewConflictSectionIds;
    private final String previewTransponderId;
    private final String previewLabel;
    private final Screen returnScreen;
    private final List<String> mergePreviewSectionIds;
    private final AtcClientNetworking.Snapshot initialSnapshot;
    private List<AtcClientNetworking.DirectionArrow> previewDirectionArrows = List.of();
    private boolean sourceSelectionInitialized;
    private boolean sectionPreviewReady;
    private long previewRevision = -1;
    private List<String> previewSelection = List.of();
    private double scale = 5;
    private double centerX, centerZ;
    private boolean fitted;
    private boolean dragging;
    private double lastMouseX, lastMouseY;
    private long lastPageRequestNanos;
    private String status = "レールをクリックして選択。右ドラッグで移動、ホイールで拡大縮小。";

    public RailGraphMapScreen() {
        this(null, false, Set.of(), Set.of(), "", "", null, List.of(), null);
    }

    public RailGraphMapScreen(String sourceSectionId, boolean splitMode) {
        this(sourceSectionId, splitMode, Set.of(), Set.of(), "", "", null, List.of(), null);
    }

    public RailGraphMapScreen(Set<String> routeSections, String transponderId, String previewLabel) {
        this(routeSections, Set.of(), transponderId, previewLabel);
    }

    public RailGraphMapScreen(Set<String> routeSections, Set<String> conflictSections,
                              String transponderId, String previewLabel) {
        this(null, false, routeSections, conflictSections, transponderId, previewLabel, null, List.of(), null);
    }

    public RailGraphMapScreen(Set<String> routeSections, Set<String> conflictSections,
                              String transponderId, String previewLabel, Screen returnScreen) {
        this(null, false, routeSections, conflictSections, transponderId, previewLabel, returnScreen, List.of(), null);
    }

    public RailGraphMapScreen(Set<String> routeSections, Set<String> conflictSections,
                              String transponderId, String previewLabel, Screen returnScreen,
                              List<AtcClientNetworking.DirectionArrow> directionArrows) {
        this(routeSections, conflictSections, transponderId, previewLabel, returnScreen);
        this.previewDirectionArrows = directionArrows == null ? List.of() : List.copyOf(directionArrows);
    }

    public RailGraphMapScreen(List<String> mergePreviewSectionIds,
                              AtcClientNetworking.Snapshot initialSnapshot, Screen returnScreen) {
        this(null, false, Set.of("preview"), Set.of(), "", "閉塞統合プレビュー",
                returnScreen, mergePreviewSectionIds, initialSnapshot);
    }

    private RailGraphMapScreen(String sourceSectionId, boolean splitMode, Set<String> routeSections,
                               Set<String> conflictSections, String transponderId, String previewLabel,
                               Screen returnScreen, List<String> mergePreviewSectionIds,
                               AtcClientNetworking.Snapshot initialSnapshot) {
        super(Text.literal("MTR4-ATC Rail Graph"));
        this.sourceSectionId = sourceSectionId;
        this.splitMode = splitMode;
        this.previewSectionIds = Set.copyOf(routeSections);
        this.previewConflictSectionIds = Set.copyOf(conflictSections);
        this.previewTransponderId = transponderId == null ? "" : transponderId;
        this.previewLabel = previewLabel == null ? "" : previewLabel;
        this.returnScreen = returnScreen;
        this.mergePreviewSectionIds = List.copyOf(mergePreviewSectionIds);
        this.initialSnapshot = initialSnapshot;
    }

    @Override protected UiNode createUi() {
        return new UiNode(UiNode.Kind.COLUMN, "root", "").width(UiNode.Sizing.FILL, 0)
                .height(UiNode.Sizing.FILL, 0);
    }

    @Override protected void onUiReady() {
        AtcClientNetworking.listen(value -> {
            boolean hadGraph = snapshot.graphAvailable();
            snapshot = value;
            sectionPreviewReady = value.status().startsWith("Preview:");
            if (sectionPreviewReady) {
                previewRevision = value.graphRevision();
                previewSelection = List.copyOf(selected);
            } else if (!value.status().startsWith("Loaded rail graph page.")) {
                previewRevision = -1;
                previewSelection = List.of();
            }
            if (!sourceSelectionInitialized && sourceSectionId != null) {
                sourceSelectionInitialized = true;
                status = splitMode
                        ? "分割するレールを地図上で選択してください。選択は元の閉塞内に限られます。"
                        : "編集後の閉塞に含めるレールを地図上で選択してください。";
            }
            if (!fitted && value.graphAvailable() && value.graphOverview()) {
                fitGraph();
                if (value.graphTruncated())
                    status = "全ネットワーク概要を表示中です。詳細選択は拡大または移動して取得してください。";
            }
            if (!value.graphAvailable()) status = value.graphStatus();
            else if (!value.status().isBlank() && !value.status().equals("Loaded current dimension.")) status = value.status();
            else if (!hadGraph) status = "TSCレールグラフを取得しました。";
            relayout();
        });
        if (initialSnapshot != null) {
            snapshot = initialSnapshot;
            fitGraph();
            status = initialSnapshot.status();
            relayout();
        } else if (!mergePreviewSectionIds.isEmpty()) {
            requestMergePreview(true);
        } else {
            AtcClientNetworking.refreshGraphOverview();
        }
    }

    @Override public void removed() {
        AtcClientNetworking.listen(null);
        super.removed();
    }

    private void fitGraph() {
        double minX = snapshot.graphMinX(), maxX = snapshot.graphMaxX();
        double minZ = snapshot.graphMinZ(), maxZ = snapshot.graphMaxZ();
        if (!Double.isFinite(minX) || !Double.isFinite(maxX)
                || !Double.isFinite(minZ) || !Double.isFinite(maxZ)) {
            if (snapshot.graphEdges().isEmpty()) return;
            minX = Double.POSITIVE_INFINITY; maxX = Double.NEGATIVE_INFINITY;
            minZ = Double.POSITIVE_INFINITY; maxZ = Double.NEGATIVE_INFINITY;
            for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
                for (AtcClientNetworking.MapPoint point : edge.points()) {
                    minX = Math.min(minX, point.x());
                    maxX = Math.max(maxX, point.x());
                    minZ = Math.min(minZ, point.z());
                    maxZ = Math.max(maxZ, point.z());
                }
            }
        }
        centerX = (minX + maxX) * 0.5;
        centerZ = (minZ + maxZ) * 0.5;
        double span = Math.max(16, Math.max(maxX - minX, maxZ - minZ));
        scale = Math.max(0.05, Math.min(12, Math.min((width - 80) / span, (height - 100) / span)));
        fitted = true;
    }

    private void requestGraphPage() {
        if (mergePreviewSectionIds.isEmpty()) {
            sectionPreviewReady = false;
            previewRevision = -1;
            previewSelection = List.of();
        }
        long now = System.nanoTime();
        if (now - lastPageRequestNanos < 150_000_000L) return;
        lastPageRequestNanos = now;
        double radius = Math.max(width, height) / Math.max(0.25, scale) * 0.75;
        if (!mergePreviewSectionIds.isEmpty()) requestMergePreview(false);
        else AtcClientNetworking.refreshGraphPage(centerX, centerZ, Math.max(64, Math.min(4096, radius)));
    }

    private void requestMergePreview(boolean overview) {
        double radius = overview ? 4096 : Math.max(width, height) / Math.max(0.05, scale) * 0.75;
        AtcClientNetworking.previewGraphMerge(snapshot.graphRevision(), mergePreviewSectionIds,
                centerX, centerZ, Math.max(64, Math.min(4096, radius)), overview);
    }

    private double screenX(double worldX) { return width * 0.5 + (worldX - centerX) * scale; }
    private double screenY(double worldZ) { return height * 0.5 + (worldZ - centerZ) * scale; }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xFF101820);
        context.fill(8, 34, width - 8, height - 34, 0xFF17232D);
        context.drawText(textRenderer, "赤=分岐 / 黄=端点候補 / 緑=有効閉塞 / 橙=選択 / 水色=閉塞プレビュー / 紫=進路 / 紫矢印=進路方向 / 桃=競合",
                12, 32, 0xFFE6EDF3, true);
        if (snapshot.graphAvailable()) {
            for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
                int color = selected.contains(edge.id()) ? 0xFFFFB347
                        : previewSectionIds.contains(edge.sectionId()) ? 0xFFB48AE0
                        : edge.sectionId().equals("preview") ? 0xFF64D8FF
                        : previewConflictSectionIds.contains(edge.sectionId()) ? 0xFFE06C75
                        : !edge.sectionId().isEmpty() ? 0xFF69B77B : 0xFF6F9DB5;
                for (int point = 1; point < edge.points().size(); point++) {
                    AtcClientNetworking.MapPoint a = edge.points().get(point - 1);
                    AtcClientNetworking.MapPoint b = edge.points().get(point);
                    drawSegment(context, screenX(a.x()), screenY(a.z()),
                            screenX(b.x()), screenY(b.z()), color);
                }
                drawNode(context, edge.firstX(), edge.firstZ(), edge.firstDegree());
                drawNode(context, edge.secondX(), edge.secondZ(), edge.secondDegree());
            }
        }
        context.fill(8, 5, 76, 28, 0xFF34495E);
        context.drawText(textRenderer, "全体表示", 15, 12, 0xFFFFFFFF, true);
        context.fill(82, 5, 174, 28, 0xFF315D46);
        context.drawText(textRenderer, !previewLabel.isBlank() ? "プレビュー中"
                : sourceSectionId == null ? "新規閉塞保存" : splitMode ? "分割を適用" : "編集を適用",
                88, 12, 0xFFFFFFFF, true);
        context.fill(180, 5, 250, 28, 0xFF59413C);
        context.drawText(textRenderer, "選択解除", 187, 12, 0xFFFFFFFF, true);
        context.fill(256, 5, 330, 28, 0xFF34495E);
        context.drawText(textRenderer, returnScreen == null ? "進路管理"
                : returnScreen instanceof AtcManagementScreen ? "進路編集へ戻る" : "閉塞管理へ戻る",
                262, 12, 0xFFFFFFFF, true);
        context.fill(336, 5, 424, 28, 0xFF34495E);
        context.drawText(textRenderer, "閉塞管理", 350, 12, 0xFFFFFFFF, true);
        context.fill(430, 5, 500, 28, 0xFF594F35);
        context.drawText(textRenderer, "適用前確認", 437, 12, 0xFFFFFFFF, true);
        context.drawText(textRenderer, "選択: " + selected.size() + " レール / revision " + snapshot.graphRevision(),
                510, 12, 0xFFE6EDF3, true);
        drawRouteDirectionArrows(context);
        for (AtcClientNetworking.Transponder transponder : snapshot.transponders()) {
            if (!transponder.virtual()) continue;
            double x = screenX(transponder.pos().getX() + 0.5), y = screenY(transponder.pos().getZ() + 0.5);
            if (x >= 8 && x < width - 8 && y >= 34 && y < height - 34) {
                int px = (int) x, py = (int) y;
                int markerColor = transponder.preview() ? 0xFF64D8FF
                        : previewTransponderId.equals(transponder.id()) ? 0xFFB48AE0 : 0xFFFFE66D;
                context.fill(px - 4, py - 1, px + 5, py + 2, markerColor);
                context.fill(px - 1, py - 4, px + 2, py + 5, markerColor);
                if (transponder.directional()) {
                    double magnitude = Math.max(1.0E-9, Math.hypot(transponder.directionX(), transponder.directionZ()));
                    double dx = transponder.directionX() / magnitude * Math.min(18, Math.max(7, scale * 3));
                    double dz = transponder.directionZ() / magnitude * Math.min(18, Math.max(7, scale * 3));
                    drawSegment(context, x, y, x + dx, y + dz, markerColor);
                }
            }
        }
        context.drawText(textRenderer, previewLabel.isBlank() ? status : "プレビュー: " + previewLabel + " / " + status,
                12, height - 25, 0xFFE6EDF3, true);
        if (!snapshot.graphAvailable()) {
            context.drawText(textRenderer, "TSCレールグラフを取得できません: " + snapshot.graphStatus(),
                    18, height / 2, 0xFFFF7777, true);
        } else if (snapshot.graphTruncated()) {
            context.drawText(textRenderer, "表示上限です。地図を移動して別の範囲を取得してください。",
                    12, 38, 0xFFFFD27A, true);
        }
    }

    private void drawRouteDirectionArrows(DrawContext context) {
        for (AtcClientNetworking.DirectionArrow arrow : previewDirectionArrows) {
            double targetX = (arrow.startX() + arrow.endX()) * 0.5;
            double targetZ = (arrow.startZ() + arrow.endZ()) * 0.5;
            AtcClientNetworking.GraphEdge bestEdge = null;
            double bestDistance = Double.POSITIVE_INFINITY;
            double bestX = 0, bestZ = 0, bestDx = 0, bestDz = 0;
            for (AtcClientNetworking.GraphEdge edge : snapshot.graphEdges()) {
                if (!edge.sectionId().equals(arrow.sectionId()) || edge.points().size() < 2) continue;
                double direct = squaredDistance(edge.firstX(), edge.firstZ(), arrow.startX(), arrow.startZ())
                        + squaredDistance(edge.secondX(), edge.secondZ(), arrow.endX(), arrow.endZ());
                double reverse = squaredDistance(edge.firstX(), edge.firstZ(), arrow.endX(), arrow.endZ())
                        + squaredDistance(edge.secondX(), edge.secondZ(), arrow.startX(), arrow.startZ());
                boolean firstToSecond = direct <= reverse;
                AtcClientNetworking.MapPoint firstPoint = edge.points().get(0);
                boolean geometryFirstToSecond =
                        squaredDistance(firstPoint.x(), firstPoint.z(), edge.firstX(), edge.firstZ())
                                <= squaredDistance(firstPoint.x(), firstPoint.z(), edge.secondX(), edge.secondZ());
                boolean forward = firstToSecond == geometryFirstToSecond;
                for (int i = 1; i < edge.points().size(); i++) {
                    AtcClientNetworking.MapPoint a = edge.points().get(i - 1);
                    AtcClientNetworking.MapPoint b = edge.points().get(i);
                    double dx = b.x() - a.x(), dz = b.z() - a.z();
                    double lengthSquared = dx * dx + dz * dz;
                    double t = lengthSquared < 1.0E-12 ? 0 : Math.max(0, Math.min(1,
                            ((targetX - a.x()) * dx + (targetZ - a.z()) * dz) / lengthSquared));
                    double px = a.x() + t * dx, pz = a.z() + t * dz;
                    double distance = squaredDistance(px, pz, targetX, targetZ);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        bestEdge = edge;
                        bestX = px;
                        bestZ = pz;
                        bestDx = forward ? dx : -dx;
                        bestDz = forward ? dz : -dz;
                    }
                }
            }
            if (bestEdge == null) continue;
            double magnitude = Math.hypot(bestDx, bestDz);
            if (magnitude < 1.0E-9) continue;
            double ux = bestDx / magnitude, uz = bestDz / magnitude;
            double length = Math.min(16, Math.max(7, scale * 2.5));
            double cx = screenX(bestX), cy = screenY(bestZ);
            double tipX = screenX(bestX + ux * length * 0.5);
            double tipY = screenY(bestZ + uz * length * 0.5);
            double tailX = screenX(bestX - ux * length * 0.5);
            double tailY = screenY(bestZ - uz * length * 0.5);
            drawSegment(context, tailX, tailY, tipX, tipY, 0xFFD7A8FF);
            double px = -uz, pz = ux;
            drawSegment(context, tipX, tipY,
                    screenX(bestX + ux * length * 0.5 - ux * 4 + px * 3),
                    screenY(bestZ + uz * length * 0.5 - uz * 4 + pz * 3), 0xFFD7A8FF);
            drawSegment(context, tipX, tipY,
                    screenX(bestX + ux * length * 0.5 - ux * 4 - px * 3),
                    screenY(bestZ + uz * length * 0.5 - uz * 4 - pz * 3), 0xFFD7A8FF);
        }
    }

    private static double squaredDistance(double ax, double az, double bx, double bz) {
        double dx = ax - bx, dz = az - bz;
        return dx * dx + dz * dz;
    }

    private void drawNode(DrawContext context, double worldX, double worldZ, int degree) {
        double x = screenX(worldX), y = screenY(worldZ);
        if (x < 8 || x >= width - 8 || y < 34 || y >= height - 34) return;
        int px = (int) Math.round(x), py = (int) Math.round(y);
        int color = degree >= 3 ? 0xFFFF7777 : degree == 1 ? 0xFFE7D27C : 0xFF91A4B2;
        int radius = degree >= 3 ? 3 : 2;
        context.fill(px - radius, py - radius, px + radius + 1, py + radius + 1, color);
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
            if (x >= 8 && x <= 76) {
                fitted = false;
                status = "全ネットワーク概要を取得しています...";
                if (!mergePreviewSectionIds.isEmpty()) requestMergePreview(true);
                else AtcClientNetworking.refreshGraphOverview();
                return true;
            }
            if (x >= 82 && x <= 174) {
                if (!previewLabel.isBlank()) {
                    status = "プレビュー表示中です。進路編集画面へ戻ってください。";
                } else if (selected.isEmpty()) status = "先に閉塞に含めるレールを選択してください。";
                else if (!sectionPreviewReady || previewRevision != snapshot.graphRevision()
                        || !previewSelection.equals(List.copyOf(selected))) {
                    sectionPreviewReady = false;
                    status = "先に「適用前確認」で最新の地図・閉塞・進入地上子を確認してください。";
                } else if (sourceSectionId == null) {
                    AtcClientNetworking.saveGraphSection(snapshot.graphRevision(), List.copyOf(selected));
                    sectionPreviewReady = false;
                    status = "確認済み閉塞をサーバーに保存しています...";
                } else {
                    AtcClientNetworking.manageGraphSections(splitMode ? 4 : 3, List.of(sourceSectionId),
                            false, snapshot.graphRevision(), List.copyOf(selected), "");
                    sectionPreviewReady = false;
                    status = splitMode ? "確認済みの分割をサーバーで適用しています..." : "確認済みの閉塞編集を適用しています...";
                }
                return true;
            }
            if (x >= 180 && x <= 250) { selected.clear(); status = "選択を解除しました。"; return true; }
            if (x >= 256 && x <= 330) {
                MinecraftClient.getInstance().setScreen(returnScreen == null ? new AtcManagementScreen() : returnScreen);
                return true;
            }
            if (x >= 336 && x <= 424) {
                MinecraftClient.getInstance().setScreen(new RailGraphSectionManagementScreen());
                return true;
            }
            if (x >= 430 && x <= 500) {
                if (selected.isEmpty()) status = "確認するレールを選択してください。";
                else {
                    sectionPreviewReady = false;
                    double radius = Math.max(width, height) / Math.max(0.25, scale) * 0.75;
                    AtcClientNetworking.previewGraphSection(snapshot.graphRevision(), List.copyOf(selected),
                            centerX, centerZ, Math.max(64, Math.min(4096, radius)),
                            sourceSectionId == null ? "" : sourceSectionId, splitMode);
                    status = "接続性・境界地上子・方向・重複をサーバーで確認しています...";
                }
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
                sectionPreviewReady = false;
                previewRevision = -1;
                previewSelection = List.of();
                if (selected.contains(nearest.id())) selected.remove(nearest.id());
                else if (selected.size() >= 8192) {
                    status = "1つの閉塞に選択できるレールは最大8192本です。";
                    return true;
                } else selected.add(nearest.id());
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
            double nextScale = Math.max(0.05, Math.min(32, scale * (amount > 0 ? 1.15 : 1 / 1.15)));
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

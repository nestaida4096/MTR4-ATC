package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiNode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Generated-route monitor. Route topology is derived by the server from enabled block sections. */
public final class AtcManagementScreen extends UiEngineScreen {
    private AtcClientNetworking.Snapshot snapshot =
            new AtcClientNetworking.Snapshot("Loading generated routes...", List.of(), List.of(), List.of());
    private String selectedRouteId = "";

    public AtcManagementScreen() {
        super(Text.translatable("screen.mtr4_atc.management"));
    }

    @Override
    protected UiNode createUi() {
        UiNode root = node(UiNode.Kind.COLUMN, "root", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0)
                .padding(8).gap(5);
        root.add(node(UiNode.Kind.LABEL, "title", "MTR4-ATC 自動生成進路", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20));
        root.add(node(UiNode.Kind.LABEL, "status", snapshot.status(), UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 24));
        root.add(node(UiNode.Kind.LABEL, "routes-heading", "閉塞の接続関係から生成された進路（分岐先ごとに別進路）",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18));
        root.add(node(UiNode.Kind.LABEL, "branch-hint", "同じ進入方向からの分岐候補は、安全のため1候補だけ有効化できます。",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18));
        root.add(node(UiNode.Kind.SELECT, "route-select", "進路を選択してください",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0));
        root.add(node(UiNode.Kind.LABEL, "route-details", "進路情報を取得しています。",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 42));
        UiNode actions = node(UiNode.Kind.ROW, "actions", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 24).gap(5);
        actions.add(button("refresh", "更新", 56));
        actions.add(button("sections", "閉塞管理", 76));
        actions.add(button("toggle", "停止 / 有効", 82));
        actions.add(button("map", "選択進路", 76));
        actions.add(button("all-routes", "全進路", 64));
        actions.add(node(UiNode.Kind.SPACER, "spacer", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 1));
        actions.add(button("close", "閉じる", 58));
        root.add(actions);
        return root;
    }

    private UiNode button(String id, String text, int width) {
        return node(UiNode.Kind.BUTTON, id, text, UiNode.Sizing.FIXED, width, UiNode.Sizing.FIXED, 22);
    }

    private static UiNode node(UiNode.Kind kind, String id, String text,
                               UiNode.Sizing width, int widthValue, UiNode.Sizing height, int heightValue) {
        return new UiNode(kind, id, text).width(width, widthValue).height(height, heightValue);
    }

    @Override
    protected void onUiReady() {
        bindClick("refresh", AtcClientNetworking::refresh);
        bindClick("sections", () -> MinecraftClient.getInstance().setScreen(new RailGraphSectionManagementScreen()));
        bindClick("toggle", this::toggleRoute);
        bindClick("map", this::showOnMap);
        bindClick("all-routes", this::showAllRoutesOnMap);
        bindClick("close", () -> MinecraftClient.getInstance().setScreen(null));
        bindClick("route-select", this::updateDetails);
        AtcClientNetworking.listen(this::onSnapshot);
        AtcClientNetworking.refresh();
    }

    @Override
    public void removed() {
        AtcClientNetworking.listen(null);
        super.removed();
    }

    private void onSnapshot(AtcClientNetworking.Snapshot value) {
        snapshot = value;
        UiNode status = component("status");
        if (status != null) status.setText(value.status());
        rebuildOptions();
        updateDetails();
        relayout();
    }

    private void rebuildOptions() {
        UiNode select = component("route-select");
        if (select == null) return;
        select.clearChildren();
        int selectedIndex = -1;
        for (int i = 0; i < snapshot.routes().size(); i++) {
            AtcClientNetworking.Route route = snapshot.routes().get(i);
            if (route.id().equals(selectedRouteId)) selectedIndex = i;
            select.add(node(UiNode.Kind.LIST_ITEM, "", routeLabel(route),
                    UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 22));
        }
        select.selectedIndex(selectedIndex >= 0 ? selectedIndex : snapshot.routes().isEmpty() ? -1 : 0);
        if (snapshot.routes().isEmpty()) select.setText("生成済み進路はありません。閉塞を有効化して接続を確認してください。");
        else select.setText("生成進路 " + snapshot.routes().size() + " 件");
        if (selectedIndex < 0 && !snapshot.routes().isEmpty())
            selectedRouteId = snapshot.routes().get(0).id();
    }

    private String routeLabel(AtcClientNetworking.Route route) {
        String path = route.sections().stream().map(this::sectionLabel)
                .reduce((a, b) -> a + " → " + b).orElse("閉塞未設定");
        String state = !route.enabled() ? "停止" : route.ready() ? "稼働可能" : "待機 / 未接続";
        String lookAhead = route.nextSection() == null ? "終端/次区間なし"
                : "先行 " + sectionLabel(route.nextSection());
        return state + " | " + path + " | " + lookAhead + " | 競合 " + route.conflicts().size();
    }

    private String sectionLabel(String id) {
        return snapshot.graphSections().stream().filter(section -> section.id().equals(id))
                .map(section -> section.label() + " [" + section.totalEdgeCount() + " rails]")
                .findFirst().orElse("閉塞 " + id.substring(0, Math.min(8, id.length())));
    }

    private AtcClientNetworking.Route selectedRoute() {
        UiNode select = component("route-select");
        if (select == null || select.selectedIndex() < 0 || select.selectedIndex() >= snapshot.routes().size())
            return null;
        return snapshot.routes().get(select.selectedIndex());
    }

    private void updateDetails() {
        AtcClientNetworking.Route route = selectedRoute();
        UiNode details = component("route-details");
        if (details == null) return;
        if (route == null) {
            details.setText("閉塞を地図で設定すると、接続関係から進路候補が自動生成されます。");
            return;
        }
        selectedRouteId = route.id();
        String branch = route.sections().size() > 1
                ? "通過順: " + route.sections().stream().map(this::sectionLabel)
                    .reduce((a, b) -> a + " → " + b).orElse("")
                : "単一区間の進路";
        String lookAhead = route.nextSection() == null ? "退出: 終端/なし"
                : "前方閉塞: " + sectionLabel(route.nextSection());
        details.setText((route.enabled() ? route.ready() ? "稼働可能" : "待機中" : "停止中")
                + " / " + branch + " / " + lookAhead + " / 競合進路 " + route.conflicts().size()
                + " / 入口地上子は自動割当");
    }

    private void toggleRoute() {
        AtcClientNetworking.Route route = selectedRoute();
        if (route == null) {
            component("status").setText("状態を変更する自動生成進路を選択してください。");
            return;
        }
        component("status").setText("サーバーで予約状態を確認してから進路状態を変更します...");
        AtcClientNetworking.setEnabled(route.id(), !route.enabled());
    }

    private void showAllRoutesOnMap() {
        if (snapshot.routes().isEmpty()) {
            component("status").setText("表示する自動生成進路がありません。");
            return;
        }
        Set<String> routeSections = new HashSet<>();
        Set<String> conflictSections = new HashSet<>();
        List<AtcClientNetworking.DirectionArrow> arrows = new java.util.ArrayList<>();
        for (AtcClientNetworking.Route route : snapshot.routes()) {
            routeSections.addAll(route.sections());
            if (route.nextSection() != null) routeSections.add(route.nextSection());
            arrows.addAll(route.directionArrows());
            snapshot.routes().stream().filter(other -> route.conflicts().contains(other.id()))
                    .forEach(other -> conflictSections.addAll(other.sections()));
        }
        MinecraftClient.getInstance().setScreen(new RailGraphMapScreen(
                Set.copyOf(routeSections), Set.copyOf(conflictSections),
                null, "全進路表示 (" + snapshot.routes().size() + ")", this, List.copyOf(arrows)));
    }

    private void showOnMap() {
        AtcClientNetworking.Route route = selectedRoute();
        if (route == null) {
            component("status").setText("地図に表示する進路を選択してください。");
            return;
        }
        Set<String> conflictSections = new HashSet<>();
        snapshot.routes().stream().filter(value -> route.conflicts().contains(value.id()))
                .forEach(value -> conflictSections.addAll(value.sections()));
        Set<String> highlightedSections = new HashSet<>(route.sections());
        if (route.nextSection() != null) highlightedSections.add(route.nextSection());
        MinecraftClient.getInstance().setScreen(new RailGraphMapScreen(
                Set.copyOf(highlightedSections), Set.copyOf(conflictSections),
                route.transponderId(), routeLabel(route), this, route.directionArrows()));
    }

    @Override
    public boolean shouldPause() { return false; }
}

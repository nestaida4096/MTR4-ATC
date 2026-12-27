package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiNode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** GUI-only route editor. IDs and coordinates are retained internally, never typed by the operator. */
public final class AtcManagementScreen extends UiEngineScreen {
    private AtcClientNetworking.Snapshot snapshot =
            new AtcClientNetworking.Snapshot("Loading ATC configuration...", List.of(), List.of(), List.of());
    private final List<String> sectionIds = new ArrayList<>();
    private final List<BlockPos> sectionPositions = new ArrayList<>();
    private final List<String> transponderIds = new ArrayList<>();
    private final List<BlockPos> transponderPositions = new ArrayList<>();
    private final List<String> protectedIds = new ArrayList<>();
    private final List<String> nextIds = new ArrayList<>();
    private final List<String> routeIds = new ArrayList<>();
    private final List<String> conflictIds = new ArrayList<>();
    private String editingRouteId = "";
    private boolean pendingNewSave;
    private boolean previewDraftPending;
    private final List<String> previewDraftSections = new ArrayList<>();
    private final List<String> previewDraftConflicts = new ArrayList<>();
    private String previewDraftTransponder = "";
    private String previewDraftProtected = "";
    private String previewDraftNext = "";

    public AtcManagementScreen() {
        super(Text.translatable("screen.mtr4_atc.management"));
    }

    @Override
    protected UiNode createUi() {
        UiNode root = node(UiNode.Kind.COLUMN, "root", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0)
                .padding(8).gap(4);
        root.add(node(UiNode.Kind.LABEL, "title", "MTR4-ATC 進路管理", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18));
        root.add(node(UiNode.Kind.LABEL, "status", snapshot.status(), UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 22));
        root.add(selectorRow("route-select-row", "保存済み進路", "route-select"));
        root.add(selectorRow("transponder-row", "地上子", "transponder-select"));
        root.add(selectorRow("protected-row", "保護区間", "protected-select"));
        root.add(selectorRow("next-row", "前方区間", "next-select"));
        UiNode list = node(UiNode.Kind.SCROLL, "selection-list", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0)
                .padding(5).gap(3);
        list.add(node(UiNode.Kind.LABEL, "sections-heading", "進路に含める区間", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        list.add(node(UiNode.Kind.LABEL, "sections-empty", "ロード済み区間を取得しています。", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        list.add(node(UiNode.Kind.SEPARATOR, "separator", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 1));
        list.add(node(UiNode.Kind.LABEL, "conflicts-heading", "競合する進路（任意）", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        list.add(node(UiNode.Kind.LABEL, "conflicts-empty", "競合進路はありません。", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        root.add(list);
        UiNode actions = node(UiNode.Kind.COLUMN, "actions", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 44).gap(3);
        UiNode actionTop = node(UiNode.Kind.ROW, "action-top", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20).gap(4);
        actionTop.add(button("refresh", "更新", 48));
        actionTop.add(button("new", "新規", 48));
        actionTop.add(button("duplicate", "複製", 48));
        actionTop.add(button("save", "保存", 48));
        actionTop.add(button("delete", "削除", 48));
        actionTop.add(node(UiNode.Kind.SPACER, "action-top-spacer", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 1));
        UiNode actionBottom = node(UiNode.Kind.ROW, "action-bottom", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20).gap(4);
        actionBottom.add(button("sections", "閉塞管理", 62));
        actionBottom.add(button("toggle", "停止/有効", 58));
        actionBottom.add(button("preview", "地図確認", 58));
        actionBottom.add(node(UiNode.Kind.SPACER, "action-bottom-spacer", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 1));
        actionBottom.add(button("close", "閉じる", 56));
        actions.add(actionTop).add(actionBottom);
        root.add(actions);
        return root;
    }

    private UiNode selectorRow(String id, String label, String selectorId) {
        UiNode row = node(UiNode.Kind.ROW, id, "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20).gap(6);
        row.add(node(UiNode.Kind.LABEL, id + "-label", label, UiNode.Sizing.FIXED, 86, UiNode.Sizing.FIXED, 18));
        row.add(node(UiNode.Kind.SELECT, selectorId, "選択してください", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20));
        return row;
    }

    private UiNode button(String id, String text, int width) {
        return node(UiNode.Kind.BUTTON, id, text, UiNode.Sizing.FIXED, width, UiNode.Sizing.FIXED, 20);
    }

    private static UiNode node(UiNode.Kind kind, String id, String text,
                               UiNode.Sizing width, int widthValue, UiNode.Sizing height, int heightValue) {
        return new UiNode(kind, id, text).width(width, widthValue).height(height, heightValue);
    }

    @Override
    protected void onUiReady() {
        bindClick("refresh", AtcClientNetworking::refresh);
        bindClick("new", this::newRoute);
        bindClick("duplicate", this::duplicateRoute);
        bindClick("save", this::saveRoute);
        bindClick("sections", () -> MinecraftClient.getInstance().setScreen(new RailGraphSectionManagementScreen()));
        bindClick("delete", this::deleteRoute);
        bindClick("toggle", this::toggleRoute);
        bindClick("preview", this::previewRoute);
        bindClick("close", () -> MinecraftClient.getInstance().setScreen(null));
        bindClick("route-select", this::loadSelectedRoute);
        AtcClientNetworking.listen(this::onSnapshot);
        AtcClientNetworking.refresh();
        rebuildOptions();
        if (previewDraftPending) restorePreviewDraft();
    }

    @Override
    public void removed() {
        AtcClientNetworking.listen(null);
        super.removed();
    }

    private void onSnapshot(AtcClientNetworking.Snapshot value) {
        snapshot = value;
        if (value.status().startsWith("Route saved.") && pendingNewSave && !value.routes().isEmpty()) {
            editingRouteId = value.routes().get(value.routes().size() - 1).id();
        } else if (value.status().startsWith("Route deleted.")) {
            editingRouteId = "";
        }
        pendingNewSave = false;
        UiNode status = component("status");
        if (status != null) status.setText(value.graphAvailable() ? value.status() : value.graphStatus());
        rebuildOptions();
        if (previewDraftPending) restorePreviewDraft();
        else if (!editingRouteId.isEmpty()) selectRouteById(editingRouteId);
        relayout();
    }

    private void rebuildOptions() {
        sectionIds.clear();
        sectionPositions.clear();
        transponderIds.clear();
        transponderPositions.clear();
        protectedIds.clear();
        nextIds.clear();
        routeIds.clear();
        conflictIds.clear();

        Map<String, AtcClientNetworking.Marker> uniqueSections = new LinkedHashMap<>();
        snapshot.sections().stream()
                .sorted(Comparator.comparingInt((AtcClientNetworking.Marker m) -> m.pos().getX())
                        .thenComparingInt(m -> m.pos().getY()).thenComparingInt(m -> m.pos().getZ()))
                .forEach(marker -> {
                    uniqueSections.putIfAbsent(marker.sectionId(), marker);
                });
        for (AtcClientNetworking.Marker marker : uniqueSections.values()) {
            sectionIds.add(marker.sectionId());
            sectionPositions.add(marker.pos());
            protectedIds.add(marker.sectionId());
            nextIds.add(marker.sectionId());
        }
        snapshot.transponders().stream()
                .sorted(Comparator.comparing(AtcClientNetworking.Transponder::id))
                .forEach(marker -> {
                    transponderIds.add(marker.id());
                    transponderPositions.add(marker.pos());
                });
        for (AtcClientNetworking.Route route : snapshot.routes()) routeIds.add(route.id());

        setOptions("route-select", snapshot.routes().stream().map(route -> routeLabel(route)).toList(), -1);
        setOptions("transponder-select", snapshot.transponders().stream()
                .map(marker -> "仮想地上子 " + (transponderIds.indexOf(marker.id()) + 1))
                .toList(), transponderIds.isEmpty() ? -1 : 0);
        setOptions("protected-select", sectionIds.stream().map(this::sectionLabel).toList(), sectionIds.isEmpty() ? -1 : 0);
        List<String> nextLabels = new ArrayList<>();
        nextLabels.add("設定しない");
        nextLabels.addAll(sectionIds.stream().map(this::sectionLabel).toList());
        setOptions("next-select", nextLabels, 0);
        rebuildSelectionChecks();
    }

    private String routeLabel(AtcClientNetworking.Route route) {
        return "進路 " + (snapshot.routes().indexOf(route) + 1) + (route.enabled() ? (route.ready() ? "（稼働可能）" : "（閉塞待機）") : "（停止）") + " — " + route.sections().size() + "区間";
    }

    private String sectionLabel(String id) {
        int index = sectionIds.indexOf(id);
        AtcClientNetworking.GraphSection graphSection = snapshot.graphSections().stream()
                .filter(section -> section.id().equals(id)).findFirst().orElse(null);
        return graphSection == null ? "閉塞 " + (index + 1)
                : graphSection.label() + " (" + graphSection.totalEdgeCount() + "レール)";
    }

    private void setOptions(String id, List<String> labels, int selected) {
        UiNode select = component(id);
        if (select == null) return;
        select.clearChildren();
        for (String label : labels) {
            select.add(node(UiNode.Kind.LIST_ITEM, "", label, UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20));
        }
        select.selectedIndex(selected);
        if (labels.isEmpty()) select.setText("対象がありません");
        else select.setText("選択してください");
    }

    private void rebuildSelectionChecks() {
        UiNode list = component("selection-list");
        list.clearChildren();
        list.add(node(UiNode.Kind.LABEL, "sections-heading", "進路に含める区間（複数選択可）",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        if (sectionIds.isEmpty()) {
            list.add(node(UiNode.Kind.LABEL, "sections-empty", "このディメンションに利用可能な区間がありません。",
                    UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        } else {
            for (int i = 0; i < sectionIds.size(); i++) {
                String id = sectionIds.get(i);
                UiNode check = node(UiNode.Kind.CHECKBOX, "section-check-" + i,
                        sectionLabel(id), UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18);
                check.tooltip("TSCレールグラフ閉塞 / " + sectionLabel(id));
                check.onClick(() -> relayout());
                list.add(check);
            }
        }
        list.add(node(UiNode.Kind.SEPARATOR, "separator", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 1));
        list.add(node(UiNode.Kind.LABEL, "conflicts-heading", "競合する進路（複数選択可・任意）",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        boolean anyConflict = false;
        for (int i = 0; i < snapshot.routes().size(); i++) {
            AtcClientNetworking.Route route = snapshot.routes().get(i);
            if (route.id().equals(editingRouteId)) continue;
            anyConflict = true;
            final String id = route.id();
            UiNode check = node(UiNode.Kind.CHECKBOX, "conflict-check-" + conflictIds.size(),
                    "進路 " + (i + 1), UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18);
            check.onClick(() -> relayout());
            conflictIds.add(id);
            list.add(check);
        }
        if (!anyConflict) list.add(node(UiNode.Kind.LABEL, "conflicts-empty", "競合進路はありません。",
                UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
    }

    private void loadSelectedRoute() {
        previewDraftPending = false;
        UiNode select = component("route-select");
        int index = select.selectedIndex();
        if (index < 0 || index >= snapshot.routes().size()) return;
        AtcClientNetworking.Route route = snapshot.routes().get(index);
        editingRouteId = route.id();
        rebuildSelectionChecks();
        setSelected("transponder-select", transponderIds.indexOf(route.transponderId()));
        setSelected("protected-select", protectedIds.indexOf(route.protectedSection()));
        setSelected("next-select", route.nextSection() == null ? 0 : nextIds.indexOf(route.nextSection()) + 1);
        for (int i = 0; i < sectionIds.size(); i++) {
            UiNode check = component("section-check-" + i);
            if (check != null) check.checked(route.sections().contains(sectionIds.get(i)));
        }
        for (int i = 0; i < conflictIds.size(); i++) {
            UiNode check = component("conflict-check-" + i);
            if (check != null) check.checked(route.conflicts().contains(conflictIds.get(i)));
        }
        relayout();
    }

    private void setSelected(String id, int index) {
        UiNode node = component(id);
        if (node != null && (index == -1 || index >= 0 && index < node.children().size())) node.selectedIndex(index);
    }

    private void selectRouteById(String id) {
        int index = routeIds.indexOf(id);
        if (index >= 0) {
            setSelected("route-select", index);
            loadSelectedRoute();
        }
    }

    private void newRoute() {
        previewDraftPending = false;
        editingRouteId = "";
        setSelected("route-select", -1);
        setSelected("transponder-select", transponderIds.isEmpty() ? -1 : 0);
        setSelected("protected-select", sectionIds.isEmpty() ? -1 : 0);
        setSelected("next-select", 0);
        rebuildSelectionChecks();
        UiNode status = component("status");
        if (status != null) status.setText("新規進路を作成します。区間を選択してください。");
        relayout();
    }

    private void saveRoute() {
        int transponderIndex = component("transponder-select").selectedIndex();
        int protectedIndex = component("protected-select").selectedIndex();
        int nextIndex = component("next-select").selectedIndex();
        if (transponderIndex < 0 || transponderIndex >= transponderIds.size()
                || protectedIndex < 0 || protectedIndex >= protectedIds.size()) {
            component("status").setText("地上子と保護区間を選択してください。");
            return;
        }
        List<String> selectedSectionIds = new ArrayList<>();
        for (int i = 0; i < sectionIds.size(); i++) {
            UiNode check = component("section-check-" + i);
            if (check != null && check.checked()) selectedSectionIds.add(sectionIds.get(i));
        }
        if (selectedSectionIds.isEmpty()) {
            component("status").setText("進路に含める区間を1つ以上選択してください。");
            return;
        }
        if (selectedSectionIds.size() > 128) {
            component("status").setText("1つの進路に選択できる区間は最大128個です。");
            return;
        }
        String protectedSection = protectedIds.get(protectedIndex);
        if (!selectedSectionIds.contains(protectedSection)) {
            component("status").setText("保護区間を進路区間にも含めてください。");
            return;
        }
        String nextSection = nextIndex <= 0 || nextIndex > nextIds.size()
                ? null : nextIds.get(nextIndex - 1);
        if (nextSection != null && selectedSectionIds.contains(nextSection)) {
            component("status").setText("前方区間は進路区間の外から選択してください。");
            return;
        }
        List<String> selectedConflicts = new ArrayList<>();
        for (int i = 0; i < conflictIds.size(); i++) {
            UiNode check = component("conflict-check-" + i);
            if (check != null && check.checked()) selectedConflicts.add(conflictIds.get(i));
        }
        if (selectedConflicts.size() > 128) {
            component("status").setText("競合進路は最大128個まで選択できます。");
            return;
        }
        pendingNewSave = editingRouteId.isEmpty();
        previewDraftPending = false;
        component("status").setText("サーバーで検証・保存しています...");
        AtcClientNetworking.save(editingRouteId, transponderIds.get(transponderIndex),
                selectedSectionIds, protectedSection, nextSection, selectedConflicts);
    }

    private void deleteRoute() {
        if (editingRouteId.isEmpty()) {
            component("status").setText("削除する進路を選択してください。");
            return;
        }
        component("status").setText("サーバーで削除可否を検証しています...");
        AtcClientNetworking.delete(editingRouteId);
    }

    private void duplicateRoute() {
        previewDraftPending = false;
        UiNode select = component("route-select");
        int index = select.selectedIndex();
        if (index < 0 || index >= snapshot.routes().size()) {
            component("status").setText("複製元の進路を選択してください。");
            return;
        }
        AtcClientNetworking.Route source = snapshot.routes().get(index);
        editingRouteId = "";
        rebuildSelectionChecks();
        for (int i = 0; i < sectionIds.size(); i++) {
            UiNode check = component("section-check-" + i);
            if (check != null) check.checked(source.sections().contains(sectionIds.get(i)));
        }
        for (int i = 0; i < conflictIds.size(); i++) {
            UiNode check = component("conflict-check-" + i);
            if (check != null) check.checked(source.conflicts().contains(conflictIds.get(i)));
        }
        setSelected("route-select", -1);
        setSelected("transponder-select", -1);
        setSelected("protected-select", protectedIds.indexOf(source.protectedSection()));
        setSelected("next-select", source.nextSection() == null ? 0 : nextIds.indexOf(source.nextSection()) + 1);
        component("status").setText("複製用の下書きです。別の地上子を選択して保存してください。");
        relayout();
    }

    private void previewRoute() {
        int transponderIndex = component("transponder-select").selectedIndex();
        int protectedIndex = component("protected-select").selectedIndex();
        int nextIndex = component("next-select").selectedIndex();
        if (transponderIndex < 0 || transponderIndex >= transponderIds.size()) {
            component("status").setText("プレビューする地上子を選択してください。");
            return;
        }
        List<String> selectedSections = new ArrayList<>();
        for (int i = 0; i < sectionIds.size(); i++) {
            UiNode check = component("section-check-" + i);
            if (check != null && check.checked()) selectedSections.add(sectionIds.get(i));
        }
        if (selectedSections.isEmpty()) {
            component("status").setText("プレビューする閉塞を1つ以上選択してください。");
            return;
        }
        previewDraftSections.clear();
        previewDraftSections.addAll(selectedSections);
        previewDraftConflicts.clear();
        previewDraftConflicts.addAll(selectedConflicts);
        previewDraftTransponder = transponderIds.get(transponderIndex);
        previewDraftProtected = protectedIndex >= 0 && protectedIndex < protectedIds.size()
                ? protectedIds.get(protectedIndex) : "";
        previewDraftNext = nextIndex > 0 && nextIndex <= nextIds.size() ? nextIds.get(nextIndex - 1) : "";
        previewDraftPending = true;
        String protectedId = protectedIndex >= 0 && protectedIndex < protectedIds.size()
                ? sectionLabel(protectedIds.get(protectedIndex)) : "未選択";
        String nextId = nextIndex > 0 && nextIndex <= nextIds.size()
                ? sectionLabel(nextIds.get(nextIndex - 1)) : "なし";
        List<String> selectedConflicts = new ArrayList<>();
        for (int i = 0; i < conflictIds.size(); i++) {
            UiNode check = component("conflict-check-" + i);
            if (check != null && check.checked()) selectedConflicts.add(conflictIds.get(i));
        }
        java.util.Set<String> conflictSections = new java.util.HashSet<>();
        snapshot.routes().stream().filter(route -> selectedConflicts.contains(route.id()))
                .forEach(route -> conflictSections.addAll(route.sections()));
        String label = selectedSections.size() + "閉塞 / 保護 " + protectedId + " / 前方 " + nextId
                + " / 地上子 " + (transponderIndex + 1) + " / 競合 " + selectedConflicts.size();
        component("status").setText("地図上で進路・地上子・進行方向・競合区間をプレビューします。");
        MinecraftClient.getInstance().setScreen(new RailGraphMapScreen(
                java.util.Set.copyOf(selectedSections), java.util.Set.copyOf(conflictSections),
                transponderIds.get(transponderIndex), label, this));
    }

    private void restorePreviewDraft() {
        if (component("transponder-select") == null) return;
        setSelected("transponder-select", transponderIds.indexOf(previewDraftTransponder));
        setSelected("protected-select", protectedIds.indexOf(previewDraftProtected));
        setSelected("next-select", previewDraftNext.isBlank() ? 0 : nextIds.indexOf(previewDraftNext) + 1);
        for (int i = 0; i < sectionIds.size(); i++) {
            UiNode check = component("section-check-" + i);
            if (check != null) check.checked(previewDraftSections.contains(sectionIds.get(i)));
        }
        for (int i = 0; i < conflictIds.size(); i++) {
            UiNode check = component("conflict-check-" + i);
            if (check != null) check.checked(previewDraftConflicts.contains(conflictIds.get(i)));
        }
        UiNode status = component("status");
        if (status != null) status.setText("プレビューから戻りました。保存前の進路設定を保持しています。");
        relayout();
    }

    private void toggleRoute() {
        int index = component("route-select").selectedIndex();
        if (index < 0 || index >= snapshot.routes().size()) {
            component("status").setText("状態を変更する進路を選択してください。");
            return;
        }
        AtcClientNetworking.Route route = snapshot.routes().get(index);
        component("status").setText("サーバーで予約状態を確認しています...");
        AtcClientNetworking.setEnabled(route.id(), !route.enabled());
    }

    @Override
    public boolean shouldPause() { return false; }
}

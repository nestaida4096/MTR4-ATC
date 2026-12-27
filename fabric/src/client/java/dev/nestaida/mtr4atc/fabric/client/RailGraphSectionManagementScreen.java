package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiEngineScreen;
import dev.nestaida.mtr4atc.fabric.client.ui.engine.UiNode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Operator workflow for graph section lifecycle; all mutations are server validated. */
public final class RailGraphSectionManagementScreen extends UiEngineScreen {
    private AtcClientNetworking.Snapshot snapshot =
            new AtcClientNetworking.Snapshot("Loading graph sections...", List.of(), List.of(), List.of());
    private final Set<String> selected = new LinkedHashSet<>();
    private String labelDraft = "";
    private boolean mergePreviewReady;

    public RailGraphSectionManagementScreen() { super(Text.literal("MTR4-ATC Graph Sections")); }

    @Override protected UiNode createUi() {
        UiNode root = node(UiNode.Kind.COLUMN, "root", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0)
                .padding(8).gap(5);
        root.add(node(UiNode.Kind.LABEL, "title", "レールグラフ閉塞管理", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20));
        root.add(node(UiNode.Kind.LABEL, "status", snapshot.status(), UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 28));
        root.add(node(UiNode.Kind.LABEL, "hint", "閉塞を選択。複数選択で統合、地図から編集・分割できます。", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 18));
        UiNode list = node(UiNode.Kind.SCROLL, "section-list", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FILL, 0).padding(5).gap(3);
        root.add(list);
        root.add(node(UiNode.Kind.LABEL, "name-label", "閉塞名（選択1件の名称変更）", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 16));
        root.add(node(UiNode.Kind.TEXT_FIELD, "section-name", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 24)
                .placeholder("例：駅構内上り").maxLength(48));
        UiNode row1 = node(UiNode.Kind.ROW, "actions1", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 24).gap(4);
        row1.add(button("refresh", "更新", 52));
        row1.add(button("rename", "名称変更", 66));
        row1.add(button("toggle", "有効/無効", 68));
        row1.add(button("duplicate", "複製", 52));
        row1.add(button("delete", "削除", 52));
        root.add(row1);
        UiNode row2 = node(UiNode.Kind.ROW, "actions2", "", UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 24).gap(4);
        row2.add(button("merge", "選択閉塞を統合", 110));
        row2.add(button("edit", "地図で編集", 78));
        row2.add(button("split", "地図で分割", 78));
        row2.add(button("close", "戻る", 52));
        root.add(row2);
        return root;
    }

    private static UiNode node(UiNode.Kind kind, String id, String text,
            UiNode.Sizing width, int widthValue, UiNode.Sizing height, int heightValue) {
        return new UiNode(kind, id, text).width(width, widthValue).height(height, heightValue);
    }
    private UiNode button(String id, String text, int width) {
        return node(UiNode.Kind.BUTTON, id, text, UiNode.Sizing.FIXED, width, UiNode.Sizing.FIXED, 22);
    }

    @Override protected void onUiReady() {
        bindClick("refresh", AtcClientNetworking::refresh);
        bindClick("rename", this::rename);
        bindClick("toggle", this::toggle);
        bindClick("duplicate", () -> operateSingle(2));
        bindClick("delete", () -> operateSingle(1));
        bindClick("merge", this::merge);
        if (component("merge") != null && mergePreviewReady) component("merge").setText("統合を適用");
        bindClick("edit", () -> openMap(false));
        bindClick("split", () -> openMap(true));
        bindClick("close", () -> MinecraftClient.getInstance().setScreen(new RailGraphMapScreen()));
        bindTextChange("section-name", value -> labelDraft = value);
        AtcClientNetworking.listen(this::onSnapshot);
        AtcClientNetworking.refresh();
        rebuildList();
    }

    @Override public void removed() {
        AtcClientNetworking.listen(null);
        super.removed();
    }

    private void onSnapshot(AtcClientNetworking.Snapshot value) {
        snapshot = value;
        Set<String> present = new LinkedHashSet<>();
        value.graphSections().forEach(section -> present.add(section.id()));
        selected.retainAll(present);
        UiNode status = component("status");
        if (value.status().startsWith("Merge preview:")) {
            mergePreviewReady = true;
            if (component("merge") != null) component("merge").setText("統合を適用");
            status("統合結果のプレビューを地図に表示します。");
            rebuildList();
            MinecraftClient.getInstance().setScreen(new RailGraphMapScreen(selectedIds(), value, this));
            return;
        }
        if (value.status().startsWith("Graph section operation completed") || value.status().startsWith("Rejected:")) {
            mergePreviewReady = false;
            if (component("merge") != null) component("merge").setText("統合プレビュー");
        }
        if (status != null) status.setText(value.graphAvailable() ? value.status() : value.graphStatus());
        rebuildList();
        relayout();
    }

    private void rebuildList() {
        UiNode list = component("section-list");
        if (list == null) return;
        list.clearChildren();
        if (snapshot.graphSections().isEmpty()) {
            list.add(node(UiNode.Kind.LABEL, "empty", "保存済みグラフ閉塞はありません。地図でレールを選択して作成してください。",
                    UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20));
            return;
        }
        int index = 0;
        for (AtcClientNetworking.GraphSection section : snapshot.graphSections()) {
            String id = section.id();
            UiNode check = node(UiNode.Kind.CHECKBOX, "section-" + index,
                    (section.enabled() ? "有効" : "無効") + " — " + section.label()
                            + " / " + section.totalEdgeCount() + "レール",
                    UiNode.Sizing.FILL, 0, UiNode.Sizing.FIXED, 20);
            check.checked(selected.contains(id));
            check.tooltip("保存済みレール閉塞");
            check.onClick(() -> {
                if (check.checked()) {
                    mergePreviewReady = false;
                    if (component("merge") != null) component("merge").setText("統合プレビュー");
                    selected.add(id);
                    if (selected.size() == 1) {
                        labelDraft = section.label();
                        UiNode name = component("section-name");
                        if (name != null) name.setText(labelDraft);
                    }
                } else {
                    mergePreviewReady = false;
                    if (component("merge") != null) component("merge").setText("統合プレビュー");
                    selected.remove(id);
                }
            });
            list.add(check);
            index++;
        }
    }

    private List<String> selectedIds() { return new ArrayList<>(selected); }

    private void requireSingle() throws IllegalStateException {
        if (selected.size() != 1) throw new IllegalStateException("閉塞を1件だけ選択してください。");
    }

    private void rename() {
        try {
            requireSingle();
            AtcClientNetworking.manageGraphSections(6, selectedIds(), false, -1, List.of(), labelDraft);
            status("閉塞名を更新しています...");
        } catch (IllegalStateException exception) { status(exception.getMessage()); }
    }

    private void toggle() {
        try {
            requireSingle();
            AtcClientNetworking.GraphSection section = snapshot.graphSections().stream()
                    .filter(value -> selected.contains(value.id())).findFirst().orElseThrow();
            AtcClientNetworking.manageGraphSections(0, selectedIds(), !section.enabled(),
                    snapshot.graphRevision(), List.of(), "");
            status("閉塞状態をサーバーで検証しています...");
        } catch (IllegalStateException exception) { status(exception.getMessage()); }
    }

    private void operateSingle(int operation) {
        try {
            requireSingle();
            AtcClientNetworking.manageGraphSections(operation, selectedIds(), false, -1, List.of(), "");
            status(operation == 1 ? "閉塞を削除しています..." : "無効状態の複製を作成しています...");
        } catch (IllegalStateException exception) { status(exception.getMessage()); }
    }

    private void merge() {
        if (selected.size() < 2) { status("統合する閉塞を2件以上選択してください。"); return; }
        if (selected.size() > 128) { status("一度に統合できる閉塞は最大128件です。"); return; }
        if (mergePreviewReady) {
            AtcClientNetworking.manageGraphSections(5, selectedIds(), false,
                    snapshot.graphRevision(), List.of(), "");
            mergePreviewReady = false;
            status("プレビューした統合をサーバーで適用しています...");
        } else {
            var player = MinecraftClient.getInstance().player;
            double centerX = player == null ? 0 : player.getX();
            double centerZ = player == null ? 0 : player.getZ();
            AtcClientNetworking.previewGraphMerge(snapshot.graphRevision(), selectedIds(),
                    centerX, centerZ, 4096, true);
            status("統合の連結性・進入地上子・重複・在線・進路参照を検証しています...");
        }
    }

    private void openMap(boolean split) {
        try {
            requireSingle();
            String id = selected.iterator().next();
            MinecraftClient.getInstance().setScreen(new RailGraphMapScreen(id, split));
        } catch (IllegalStateException exception) { status(exception.getMessage()); }
    }

    private void status(String value) {
        UiNode node = component("status");
        if (node != null) node.setText(value);
    }

    @Override public boolean shouldPause() { return false; }
}

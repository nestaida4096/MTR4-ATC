package dev.nestaida.mtr4atc.fabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.nestaida.mtr4atc.common.RailGraphSectionPlan;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Atomic, bounded persistence for graph-selected sections and their virtual entry anchors. */
public final class RailGraphSectionStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_SECTIONS = 512;
    private static final int MAX_EDGES_PER_SECTION = 8192;
    private RailGraphSectionStore() {}

    public static synchronized List<Section> load() throws IOException {
        Path file = file();
        if (!Files.exists(file)) return List.of();
        if (Files.size(file) > MAX_BYTES) throw new IOException("rail-graph-sections.json exceeds 2 MiB");
        FileData data;
        try (var reader = Files.newBufferedReader(file)) {
            data = GSON.fromJson(reader, FileData.class);
        } catch (JsonParseException exception) {
            throw new IOException("Invalid rail-graph-sections.json", exception);
        }
        if (data == null || data.apiVersion != 1 || data.sections == null || data.sections.size() > MAX_SECTIONS)
            throw new IOException("Invalid rail graph section store");
        Set<String> ids = new HashSet<>();
        Map<String, String> enabledEdgeOwners = new HashMap<>();
        for (Section section : data.sections) {
            if (section == null || blank(section.dimension) || blank(section.sectionId)
                    || section.edges == null || section.edges.isEmpty() || section.edges.size() > MAX_EDGES_PER_SECTION
                    || section.entryAnchors == null || section.entryAnchors.size() > 128
                    || section.label != null && section.label.length() > 48
                    || !ids.add(section.dimension + "#" + section.sectionId))
                throw new IOException("Invalid or duplicate graph section");
            if (section.label == null || section.label.isBlank()) section.label = "閉塞";
            if (section.edges.stream().anyMatch(RailGraphSectionStore::blank))
                throw new IOException("Graph section contains a blank edge identity");
            if (new HashSet<>(section.edges).size() != section.edges.size())
                throw new IOException("Graph section contains duplicate edge identities");
            if (section.entryAnchors.stream().anyMatch(anchor -> anchor == null || blank(anchor.transponderId)
                    || anchor.externalConnections < 1 || anchor.externalConnections > 64
                    || anchor.approachEdge != null && blank(anchor.approachEdge)))
                throw new IOException("Graph section contains an invalid entry anchor");
            if (section.enabled) {
                for (String edge : section.edges) {
                    String owner = enabledEdgeOwners.putIfAbsent(section.dimension + "#" + edge, section.sectionId);
                    if (owner != null)
                        throw new IOException("Enabled graph sections overlap on rail " + edge
                                + " (" + owner + " and " + section.sectionId + ")");
                }
            }
        }
        return List.copyOf(data.sections);
    }

    public static synchronized List<Section> list(String dimension) throws IOException {
        return load().stream().filter(section -> section.dimension.equals(dimension))
                .map(RailGraphSectionStore::copy).toList();
    }

    private static Section copy(Section source) {
        Section value = new Section();
        value.dimension = source.dimension;
        value.sectionId = source.sectionId;
        value.graphRevision = source.graphRevision;
        value.edges = new ArrayList<>(source.edges);
        value.entryAnchors = new ArrayList<>(source.entryAnchors);
        value.label = source.label;
        value.enabled = source.enabled;
        return value;
    }

    public static synchronized void save(RailGraphSectionPlan plan) throws IOException {
        save(plan, null);
    }

    public static synchronized void validatePlan(RailGraphSectionPlan plan, String replaceSectionId) throws IOException {
        validatePlan(plan, replaceSectionId == null ? Set.of() : Set.of(replaceSectionId));
    }

    public static synchronized void validatePlan(RailGraphSectionPlan plan, Set<String> replaceSectionIds) throws IOException {
        if (plan.edges().isEmpty() || plan.edges().size() > MAX_EDGES_PER_SECTION)
            throw new IOException("Graph section edge count is outside allowed limits");
        Set<String> selected = new HashSet<>();
        plan.edges().forEach(edge -> selected.add(edge.value()));
        if (selected.size() != plan.edges().size()) throw new IOException("Selected rail list contains duplicates");
        for (Section existing : load()) {
            if (!existing.dimension.equals(plan.dimension())
                    || replaceSectionIds.contains(existing.sectionId)
                    || existing.sectionId.equals(plan.sectionId()) || !existing.enabled) continue;
            for (String edge : existing.edges) if (selected.contains(edge))
                throw new IOException("A selected rail already belongs to another enabled ATC section");
            if (hasDuplicateApproach(existing.entryAnchors, plan.entryAnchors()))
                throw new IOException("A generated virtual entry would duplicate an existing section approach trigger");
        }
    }

    public static synchronized void save(RailGraphSectionPlan plan, String replaceSectionId) throws IOException {
        validatePlan(plan, replaceSectionId);
        List<Section> sections = new ArrayList<>(load());
        Set<String> selected = new HashSet<>();
        plan.edges().forEach(edge -> selected.add(edge.value()));
        Section section = new Section();
        section.dimension = plan.dimension();
        section.sectionId = plan.sectionId();
        section.graphRevision = plan.graphRevision();
        section.edges = selected.stream().sorted().toList();
        section.entryAnchors = new ArrayList<>();
        plan.entryAnchors().forEach(anchor -> section.entryAnchors.add(new EntryAnchor(
                anchor.transponderId(), anchor.node().x(), anchor.node().y(), anchor.node().z(), anchor.externalConnections(),
                anchor.approachEdge() == null ? null : anchor.approachEdge().value())));
        section.enabled = true;
        section.label = "閉塞 " + (sections.size() + 1);
        if (replaceSectionId != null) {
            int index = -1;
            for (int i = 0; i < sections.size(); i++) {
                Section existing = sections.get(i);
                if (existing.dimension.equals(plan.dimension()) && existing.sectionId.equals(replaceSectionId)) {
                    index = i;
                    break;
                }
            }
            if (index < 0) throw new IOException("Section to edit no longer exists");
            Section previous = sections.get(index);
            section.label = previous.label;
            section.enabled = previous.enabled;
            section.sectionId = previous.sectionId;
            section.entryAnchors = rekeyAnchors(plan, previous.sectionId);
            sections.set(index, section);
        } else {
            if (sections.stream().anyMatch(existing -> existing.dimension.equals(section.dimension)
                    && existing.sectionId.equals(section.sectionId)))
                throw new IOException("Generated section ID already exists");
            sections.add(section);
        }
        persist(sections);
    }

    public static synchronized void setEnabled(String dimension, String sectionId, boolean enabled) throws IOException {
        List<Section> sections = new ArrayList<>(load());
        Section target = find(sections, dimension, sectionId);
        if (target == null) throw new IOException("Section no longer exists");
        if (enabled) {
            Set<String> own = new HashSet<>(target.edges);
            for (Section other : sections) {
                if (other == target || !other.dimension.equals(dimension) || !other.enabled) continue;
                if (other.edges.stream().anyMatch(own::contains))
                    throw new IOException("Cannot enable overlapping section " + other.label);
            }
        }
        target.enabled = enabled;
        persist(sections);
    }

    public static synchronized void rename(String dimension, String sectionId, String label) throws IOException {
        if (label == null || label.isBlank() || label.length() > 48)
            throw new IOException("Section label must contain 1-48 characters");
        List<Section> sections = new ArrayList<>(load());
        Section target = find(sections, dimension, sectionId);
        if (target == null) throw new IOException("Section no longer exists");
        target.label = label.trim();
        persist(sections);
    }

    public static synchronized void delete(String dimension, String sectionId) throws IOException {
        List<Section> sections = new ArrayList<>(load());
        if (!sections.removeIf(section -> section.dimension.equals(dimension) && section.sectionId.equals(sectionId)))
            throw new IOException("Section no longer exists");
        persist(sections);
    }

    public static synchronized void duplicate(String dimension, String sectionId) throws IOException {
        List<Section> sections = new ArrayList<>(load());
        Section source = find(sections, dimension, sectionId);
        if (source == null) throw new IOException("Section no longer exists");
        if (sections.size() >= MAX_SECTIONS) throw new IOException("Graph section limit reached");
        Section copy = new Section();
        copy.dimension = source.dimension;
        copy.sectionId = "railsec-" + UUID.randomUUID().toString().replace("-", "");
        copy.graphRevision = source.graphRevision;
        copy.edges = new ArrayList<>(source.edges);
        copy.entryAnchors = new ArrayList<>();
        String baseLabel = source.label == null ? "閉塞" : source.label;
        copy.label = (baseLabel.length() > 44 ? baseLabel.substring(0, 44) : baseLabel) + " コピー";
        copy.enabled = false;
        for (EntryAnchor anchor : source.entryAnchors) {
            String id = "vtx-" + UUID.nameUUIDFromBytes((dimension + "|" + copy.sectionId + "|" +
                    anchor.x + "," + anchor.y + "," + anchor.z + "|" + anchor.approachEdge).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .toString().replace("-", "");
            copy.entryAnchors.add(new EntryAnchor(id, anchor.x, anchor.y, anchor.z, anchor.externalConnections, anchor.approachEdge));
        }
        sections.add(copy);
        persist(sections);
    }

    public static synchronized void replaceSections(String dimension, Set<String> removeIds,
                                                       List<RailGraphSectionPlan> additions) throws IOException {
        replaceSections(dimension, removeIds, additions, true);
    }

    public static synchronized void replaceSections(String dimension, Set<String> removeIds,
                                                       List<RailGraphSectionPlan> additions,
                                                       boolean enabled) throws IOException {
        List<Section> sections = new ArrayList<>(load());
        for (String id : removeIds) {
            if (find(sections, dimension, id) == null) throw new IOException("A source section no longer exists: " + id);
        }
        sections.removeIf(section -> section.dimension.equals(dimension) && removeIds.contains(section.sectionId));
        for (RailGraphSectionPlan plan : additions) {
            if (!dimension.equals(plan.dimension())) throw new IOException("Section dimension mismatch");
            if (plan.edges().isEmpty() || plan.edges().size() > MAX_EDGES_PER_SECTION)
                throw new IOException("Replacement graph section edge count is outside allowed limits");
            Set<String> selected = new HashSet<>();
            plan.edges().forEach(edge -> selected.add(edge.value()));
            if (selected.size() != plan.edges().size())
                throw new IOException("Replacement graph section contains duplicate rails");
            for (Section existing : sections) {
                if (!existing.dimension.equals(dimension) || !existing.enabled) continue;
                if (existing.edges.stream().anyMatch(selected::contains))
                    throw new IOException("New section overlaps enabled section " + existing.label);
            }
            Section added = new Section();
            added.dimension = dimension;
            added.sectionId = plan.sectionId();
            added.graphRevision = plan.graphRevision();
            added.edges = selected.stream().sorted().toList();
            added.entryAnchors = rekeyAnchors(plan, added.sectionId);
            added.label = "閉塞 " + (sections.size() + 1);
            added.enabled = enabled;
            sections.add(added);
        }
        if (sections.size() > MAX_SECTIONS) throw new IOException("Graph section limit reached");
        persist(sections);
    }

    private static List<EntryAnchor> rekeyAnchors(RailGraphSectionPlan plan, String sectionId) {
        List<EntryAnchor> result = new ArrayList<>();
        for (var anchor : plan.entryAnchors()) {
            String id = "vtx-" + UUID.nameUUIDFromBytes((plan.dimension() + "|" + sectionId + "|" +
                    anchor.node().value() + "|" + (anchor.approachEdge() == null ? "" : anchor.approachEdge().value())).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .toString().replace("-", "");
            result.add(new EntryAnchor(id, anchor.node().x(), anchor.node().y(), anchor.node().z(),
                    anchor.externalConnections(), anchor.approachEdge() == null ? null : anchor.approachEdge().value()));
        }
        return result;
    }

    private static Section find(List<Section> sections, String dimension, String sectionId) {
        return sections.stream().filter(section -> section.dimension.equals(dimension)
                && section.sectionId.equals(sectionId)).findFirst().orElse(null);
    }

    private static void persist(List<Section> sections) throws IOException {
        if (sections.size() > MAX_SECTIONS) throw new IOException("Graph section limit reached");
        FileData data = new FileData();
        data.apiVersion = 1;
        data.sections = sections;
        Path file = file();
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling("rail-graph-sections.json.tmp");
        Files.writeString(temporary, GSON.toJson(data), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException exception) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("mtr4-atc").resolve("rail-graph-sections.json"); }
    private static boolean hasDuplicateApproach(List<EntryAnchor> existing,
                                                 List<RailGraphSectionPlan.EntryAnchor> incoming) {
        if (existing == null || incoming == null) return false;
        for (EntryAnchor left : existing) {
            if (left == null) continue;
            for (RailGraphSectionPlan.EntryAnchor right : incoming) {
                if (left.x != right.node().x() || left.y != right.node().y() || left.z != right.node().z()) continue;
                if (left.approachEdge == null || left.approachEdge.isBlank()) {
                    if (left.externalConnections == 1) return true;
                } else if (right.approachEdge() != null
                        && left.approachEdge.equals(right.approachEdge().value())) return true;
            }
        }
        return false;
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static final class FileData { int apiVersion; List<Section> sections; }
    public static final class Section {
        public String dimension;
        public String sectionId;
        public long graphRevision;
        public List<String> edges;
        public List<EntryAnchor> entryAnchors;
        public String label = "閉塞";
        public boolean enabled = true;
    }
    public static final class EntryAnchor {
        public String transponderId;
        public long x, y, z;
        public int externalConnections;
        public String approachEdge;
        public EntryAnchor(String id, long x, long y, long z, int externalConnections, String approachEdge) {
            this.transponderId = id; this.x = x; this.y = y; this.z = z;
            this.externalConnections = externalConnections; this.approachEdge = approachEdge;
        }
    }
}

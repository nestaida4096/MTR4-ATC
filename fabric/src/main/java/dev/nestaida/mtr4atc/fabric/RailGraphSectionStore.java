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
        for (Section section : data.sections) {
            if (section == null || blank(section.dimension) || blank(section.sectionId)
                    || section.edges == null || section.edges.isEmpty() || section.edges.size() > MAX_EDGES_PER_SECTION
                    || section.entryAnchors == null || section.entryAnchors.size() > 128
                    || !ids.add(section.dimension + "#" + section.sectionId))
                throw new IOException("Invalid or duplicate graph section");
            if (section.edges.stream().anyMatch(RailGraphSectionStore::blank))
                throw new IOException("Graph section contains a blank edge identity");
        }
        return List.copyOf(data.sections);
    }

    public static synchronized void save(RailGraphSectionPlan plan) throws IOException {
        if (plan.edges().isEmpty() || plan.edges().size() > MAX_EDGES_PER_SECTION)
            throw new IOException("Graph section edge count is outside allowed limits");
        List<Section> sections = new ArrayList<>(load());
        Set<String> selected = new HashSet<>();
        plan.edges().forEach(edge -> selected.add(edge.value()));
        for (Section existing : sections) {
            if (!existing.dimension.equals(plan.dimension()) || existing.sectionId.equals(plan.sectionId())) continue;
            for (String edge : existing.edges) if (selected.contains(edge))
                throw new IOException("A selected rail already belongs to another ATC section");
        }
        Section section = new Section();
        section.dimension = plan.dimension();
        section.sectionId = plan.sectionId();
        section.graphRevision = plan.graphRevision();
        section.edges = selected.stream().sorted().toList();
        section.entryAnchors = new ArrayList<>();
        plan.entryAnchors().forEach(anchor -> section.entryAnchors.add(new EntryAnchor(
                anchor.transponderId(), anchor.node().x(), anchor.node().y(), anchor.node().z(), anchor.externalConnections())));
        sections.add(section);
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
    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static final class FileData { int apiVersion; List<Section> sections; }
    public static final class Section {
        public String dimension;
        public String sectionId;
        public long graphRevision;
        public List<String> edges;
        public List<EntryAnchor> entryAnchors;
    }
    public static final class EntryAnchor {
        public String transponderId;
        public long x, y, z;
        public int externalConnections;
        public EntryAnchor(String id, long x, long y, long z, int externalConnections) {
            this.transponderId = id; this.x = x; this.y = y; this.z = z; this.externalConnections = externalConnections;
        }
    }
}

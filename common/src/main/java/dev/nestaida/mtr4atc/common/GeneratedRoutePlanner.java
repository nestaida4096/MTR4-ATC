package dev.nestaida.mtr4atc.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Derives directional route alternatives from enabled block sections and TSC node connectivity.
 * The planner is pure: it never consults Minecraft worlds or chunks.
 */
public final class GeneratedRoutePlanner {
    private static final int MAX_ROUTES = 4096;
    private static final int MAX_ROUTE_SECTIONS = 32;

    private GeneratedRoutePlanner() {}

    public static List<GeneratedRoute> generate(RailGraphSnapshot graph, Collection<SectionInput> source) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(source, "source");
        Map<String, SectionInput> sections = new TreeMap<>();
        Map<RailEdgeId, String> ownerByEdge = new HashMap<>();
        for (SectionInput section : source) {
            if (!section.enabled()) continue;
            if (sections.putIfAbsent(section.id(), section) != null)
                throw new IllegalArgumentException("Duplicate enabled section: " + section.id());
            if (section.edges().isEmpty()) throw new IllegalArgumentException("Enabled section has no rails: " + section.id());
            for (RailEdgeId id : section.edges()) {
                if (ownerByEdge.putIfAbsent(id, section.id()) != null)
                    throw new IllegalArgumentException("Enabled sections overlap on rail: " + id.value());
                graph.edge(id).orElseThrow(
                        () -> new IllegalArgumentException("Section references missing or stale rail: " + id.value()));
            }
        }
        for (SectionInput section : source) {
            if (section.enabled()) continue;
            for (RailEdgeId id : section.edges()) ownerByEdge.putIfAbsent(id, section.id());
        }

        List<Seed> seeds = new ArrayList<>();
        for (SectionInput section : sections.values()) {
            for (EntryInput entry : section.entries()) {
                if (entry.approachEdge() == null || section.edges().contains(entry.approachEdge()))
                    throw new IllegalArgumentException("Entry approach is missing or inside its protected section: " + entry.id());
                if (!graph.connectedEdges(entry.node()).contains(entry.approachEdge()))
                    throw new IllegalArgumentException("Entry approach is not connected to its boundary: " + entry.id());
                String approachOwner = ownerByEdge.get(entry.approachEdge());
                if (approachOwner != null && !sections.containsKey(approachOwner))
                    throw new IllegalArgumentException("Entry approach belongs to a disabled section: " + entry.id());
                if (!touches(section, graph, entry.node()))
                    throw new IllegalArgumentException("Entry boundary is not part of its section: " + entry.id());
                seeds.add(new Seed(section.id(), entry));
            }
        }
        seeds.sort(Comparator.comparing((Seed seed) -> seed.sectionId)
                .thenComparing(seed -> seed.entry.id()));

        List<Draft> drafts = new ArrayList<>();
        for (Seed seed : seeds) {
            walk(graph, sections, ownerByEdge, seed, seed.sectionId, seed.entry.node(),
                    new ArrayList<>(List.of(seed.sectionId)), new ArrayList<>(), drafts);
            if (drafts.size() > MAX_ROUTES) throw new IllegalArgumentException("Generated route count exceeds safety limit");
        }

        Map<String, Set<String>> conflicts = new TreeMap<>();
        for (int i = 0; i < drafts.size(); i++) {
            Draft left = drafts.get(i);
            Set<String> leftSections = Set.copyOf(left.sectionIds);
            for (int j = i + 1; j < drafts.size(); j++) {
                Draft right = drafts.get(j);
                boolean sharedSection = right.sectionIds.stream().anyMatch(leftSections::contains);
                boolean sharedApproach = left.entry.node().equals(right.entry.node())
                        && left.entry.approachEdge().equals(right.entry.approachEdge());
                boolean sharedExit = left.exitNode != null && left.exitNode.equals(right.exitNode);
                boolean sharedLookAhead = left.lookAheadSection != null
                        && left.lookAheadSection.equals(right.lookAheadSection);
                boolean incompatibleBranch = incompatibleMovements(left, right);
                if (sharedSection || sharedApproach || sharedExit || sharedLookAhead || incompatibleBranch) {
                    conflicts.computeIfAbsent(left.id, ignored -> new TreeSet<>()).add(right.id);
                    conflicts.computeIfAbsent(right.id, ignored -> new TreeSet<>()).add(left.id);
                }
            }
        }

        List<GeneratedRoute> result = new ArrayList<>(drafts.size());
        for (Draft draft : drafts) {
            String trigger = "vtr-" + digest(graph.dimension() + "|" + draft.id + "|" + draft.entry.id()).substring(0, 24);
            result.add(new GeneratedRoute(draft.id, trigger, graph.dimension(), graph.revision(),
                    draft.entry.id(), draft.entry.node(), draft.entry.approachEdge(),
                    draft.sectionIds, draft.transitions, draft.exitNode, draft.lookAheadSection,
                    conflicts.getOrDefault(draft.id, Set.of())));
        }
        result.sort(Comparator.comparing(GeneratedRoute::id));
        return List.copyOf(result);
    }

    private static boolean incompatibleMovements(Draft left, Draft right) {
        if (left.entry.id().equals(right.entry.id()) && !left.transitions.equals(right.transitions)) return true;
        for (Transition a : left.transitions) {
            for (Transition b : right.transitions) {
                if (a.fromSection().equals(b.fromSection()) && a.node().equals(b.node())
                        && !a.toSection().equals(b.toSection())) return true;
            }
        }
        return false;
    }

    private static void walk(RailGraphSnapshot graph, Map<String, SectionInput> sections,
                             Map<RailEdgeId, String> ownerByEdge, Seed seed,
                             String current, RailNodeId entryNode, List<String> path,
                             List<Transition> transitions, List<Draft> output) {
        List<Transition> outgoing = new ArrayList<>();
        List<RailNodeId> loopClosures = new ArrayList<>();
        SectionInput section = sections.get(current);
        for (RailEdgeId id : section.edges()) {
            RailGraphEdge edge = graph.edge(id).orElseThrow();
            for (RailNodeId node : List.of(edge.first(), edge.second())) {
                if (node.equals(entryNode)) continue;
                long sameSectionEdges = graph.connectedEdges(node).stream()
                        .filter(section.edges()::contains).count();
                if (graph.nodeDegree(node) >= 3 && sameSectionEdges > 1)
                    throw new IllegalArgumentException("Branch lies inside one block section; split the block at the branch node: " + current);
                Set<RailEdgeId> knownApproaches = new HashSet<>();
                for (EntryInput entry : section.entries()) {
                    if (entry.node().equals(node)) knownApproaches.add(entry.approachEdge());
                }
                for (RailEdgeId connected : graph.connectedEdges(node)) {
                    if (section.edges().contains(connected)) continue;
                    String next = ownerByEdge.get(connected);
                    if (next == null && knownApproaches.contains(connected)) continue;
                    if (next == null)
                        throw new IllegalArgumentException("Connected rail is not assigned to a block section at " + node.value());
                    if (!sections.containsKey(next))
                        throw new IllegalArgumentException("Connected block section is disabled at " + node.value());
                    if (next.equals(current)) continue;
                    if (path.contains(next)) {
                        loopClosures.add(node);
                        continue;
                    }
                    outgoing.add(new Transition(current, next, node));
                }
            }
        }
        outgoing = outgoing.stream().distinct()
                .sorted(Comparator.comparing(Transition::node)
                        .thenComparing(Transition::toSection)).toList();
        loopClosures = loopClosures.stream().distinct().sorted().toList();
        if (loopClosures.size() > 1)
            throw new IllegalArgumentException("Route has multiple loop exits and is ambiguous: " + current);

        if (!loopClosures.isEmpty())
            addDraft(graph, seed, path, transitions, loopClosures.get(0), null, output);

        if (path.size() >= MAX_ROUTE_SECTIONS) {
            if (outgoing.isEmpty() && loopClosures.isEmpty())
                addDraft(graph, seed, path, transitions, terminalExitNode(graph, section, entryNode), null, output);
            else {
                for (Transition transition : outgoing) {
                    List<Transition> branch = new ArrayList<>(transitions);
                    branch.add(transition);
                    addDraft(graph, seed, path, branch, transition.node(), transition.toSection(), output);
                }
            }
            return;
        }
        if (outgoing.isEmpty()) {
            if (loopClosures.isEmpty())
                addDraft(graph, seed, path, transitions, terminalExitNode(graph, section, entryNode), null, output);
            return;
        }
        for (Transition transition : outgoing) {
            List<String> nextPath = new ArrayList<>(path);
            nextPath.add(transition.toSection());
            List<Transition> nextTransitions = new ArrayList<>(transitions);
            nextTransitions.add(transition);
            walk(graph, sections, ownerByEdge, seed, transition.toSection(),
                    transition.node(), nextPath, nextTransitions, output);
            if (output.size() > MAX_ROUTES) throw new IllegalArgumentException("Generated route count exceeds safety limit");
        }
    }

    private static RailNodeId terminalExitNode(RailGraphSnapshot graph, SectionInput section, RailNodeId entryNode) {
        Set<RailNodeId> nodes = new TreeSet<>();
        Set<RailNodeId> exits = new TreeSet<>();
        for (RailEdgeId id : section.edges()) {
            RailGraphEdge edge = graph.edge(id).orElseThrow();
            for (RailNodeId node : List.of(edge.first(), edge.second())) {
                nodes.add(node);
                if (node.equals(entryNode)) continue;
                boolean approachBoundary = section.entries().stream()
                        .anyMatch(entry -> entry.node().equals(node)
                                && graph.connectedEdges(node).contains(entry.approachEdge()));
                if (graph.nodeDegree(node) == 1 || approachBoundary) exits.add(node);
            }
        }
        if (exits.size() > 1)
            throw new IllegalArgumentException("Block section has multiple unselected exits: " + section.id());
        if (exits.size() == 1) return exits.iterator().next();
        Set<RailNodeId> interior = new HashSet<>(nodes);
        interior.remove(entryNode);
        if (nodes.contains(entryNode) && interior.stream().allMatch(node -> graph.nodeDegree(node) == 2))
            return entryNode;
        if (interior.stream().anyMatch(node -> graph.nodeDegree(node) > 2))
            throw new IllegalArgumentException("Branch lies inside one block section; split the block at the branch node: " + section.id());
        return null;
    }

    private static void addDraft(RailGraphSnapshot graph, Seed seed, List<String> path,
                                 List<Transition> transitions, RailNodeId exitNode,
                                 String lookAheadSection, List<Draft> output) {
        String canonical = graph.dimension() + "|" + seed.sectionId + "|" + seed.entry.id() + "|"
                + seed.entry.node().value() + "|" + seed.entry.approachEdge().value() + "|"
                + String.join(">", path) + "|" + transitions.stream()
                .map(t -> t.fromSection() + "@" + t.node().value() + ">" + t.toSection())
                .reduce((a, b) -> a + ";" + b).orElse("")
                + "|exit=" + (exitNode == null ? "-" : exitNode.value())
                + "|lookahead=" + (lookAheadSection == null ? "-" : lookAheadSection);
        output.add(new Draft("auto-" + digest(canonical).substring(0, 24),
                seed.entry, List.copyOf(path), List.copyOf(transitions), exitNode, lookAheadSection));
    }

    private static boolean touches(SectionInput section, RailGraphSnapshot graph, RailNodeId node) {
        for (RailEdgeId id : section.edges()) {
            RailGraphEdge edge = graph.edge(id).orElseThrow();
            if (edge.first().equals(node) || edge.second().equals(node)) return true;
        }
        return false;
    }

    private static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b));
            return out.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record SectionInput(String id, boolean enabled, Set<RailEdgeId> edges, List<EntryInput> entries) {
        public SectionInput {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Section ID is required");
            edges = Set.copyOf(edges);
            entries = List.copyOf(entries);
        }
    }

    public record EntryInput(String id, RailNodeId node, RailEdgeId approachEdge) {
        public EntryInput {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Entry ID is required");
            Objects.requireNonNull(node);
            Objects.requireNonNull(approachEdge);
        }
    }

    public record Transition(String fromSection, String toSection, RailNodeId node) {}
    public record GeneratedRoute(String id, String transponderId, String dimension, long graphRevision,
                                 String entryId, RailNodeId entryNode, RailEdgeId approachEdge,
                                 List<String> sectionIds, List<Transition> transitions,
                                 RailNodeId exitNode, String lookAheadSection,
                                 Set<String> conflictingRouteIds) {
        public GeneratedRoute {
            sectionIds = List.copyOf(sectionIds);
            transitions = List.copyOf(transitions);
            conflictingRouteIds = Set.copyOf(conflictingRouteIds);
        }
    }

    private record Seed(String sectionId, EntryInput entry) {}
    private record Draft(String id, EntryInput entry, List<String> sectionIds, List<Transition> transitions,
                         RailNodeId exitNode, String lookAheadSection) {}
}

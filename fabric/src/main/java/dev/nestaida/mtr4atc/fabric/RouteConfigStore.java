package dev.nestaida.mtr4atc.fabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Bounded persistent storage for operator-defined ground routes. */
public final class RouteConfigStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_BYTES = 256 * 1024;
    private static final int MAX_ROUTES = 256;
    private RouteConfigStore() {}

    public static synchronized List<RouteConfig> load() throws IOException {
        Path file = file();
        if (!Files.exists(file)) return List.of();
        if (Files.size(file) > MAX_BYTES) throw new IOException("routes.json exceeds 256 KiB");
        FileData data;
        try (var reader = Files.newBufferedReader(file)) {
            data = GSON.fromJson(reader, FileData.class);
        } catch (JsonParseException exception) {
            throw new IOException("Invalid routes.json", exception);
        }
        if (data == null || data.apiVersion != 1 || data.routes == null || data.routes.size() > MAX_ROUTES) {
            throw new IOException("routes.json must use apiVersion 1 and contain at most 256 routes");
        }
        Set<String> routeKeys = new HashSet<>();
        Set<String> transponderKeys = new HashSet<>();
        for (RouteConfig route : data.routes) {
            validate(route);
            if (!routeKeys.add(route.dimension + "#" + route.routeId)
                    || !transponderKeys.add(route.dimension + "#" + route.transponderId)) {
                throw new IOException("Duplicate route ID or transponder binding in routes.json");
            }
        }
        return List.copyOf(data.routes);
    }

    public static synchronized void save(RouteConfig route) throws IOException {
        validate(route);
        List<RouteConfig> routes = new ArrayList<>(load());
        for (RouteConfig existing : routes) {
            if (existing.dimension.equals(route.dimension)
                    && (existing.routeId.equals(route.routeId) || existing.transponderId.equals(route.transponderId))) {
                throw new IOException("Route ID or transponder is already configured in routes.json; edit the file and restart to replace it");
            }
        }
        if (routes.size() >= MAX_ROUTES) throw new IOException("Route configuration limit reached");
        routes.add(route);
        FileData data = new FileData();
        data.apiVersion = 1;
        data.routes = routes;
        Path file = file();
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling("routes.json.tmp");
        Files.writeString(temporary, GSON.toJson(data), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("mtr4-atc").resolve("routes.json");
    }

    private static void validate(RouteConfig route) throws IOException {
        if (route == null || blank(route.dimension) || blank(route.transponderId) || blank(route.routeId)
                || blank(route.protectedSection) || route.sections == null || route.sections.isEmpty()
                || route.sections.size() > 128 || route.conflicts == null || route.conflicts.size() > 128) {
            throw new IOException("Invalid route configuration fields");
        }
        if (route.nextSection != null && route.nextSection.isBlank()) throw new IOException("Blank nextSection");
        if (route.sections.stream().anyMatch(RouteConfigStore::blank)
                || route.conflicts.stream().anyMatch(RouteConfigStore::blank)) throw new IOException("Blank section or conflict ID");
        if (!route.sections.contains(route.protectedSection)) throw new IOException("protectedSection must be in sections");
        if (route.nextSection != null && route.sections.contains(route.nextSection)) throw new IOException("nextSection must be outside sections");
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static final class FileData {
        int apiVersion;
        List<RouteConfig> routes;
    }

    public static final class RouteConfig {
        public String dimension;
        public String transponderId;
        public String routeId;
        public String protectedSection;
        public String nextSection;
        public List<String> sections;
        public List<String> conflicts;
        public int stop;
        public int caution;
        public int proceed;

        public RouteConfig() {}
        public RouteConfig(String dimension, String transponderId, String routeId, String protectedSection,
                           String nextSection, List<String> sections, List<String> conflicts,
                           int stop, int caution, int proceed) {
            this.dimension = dimension;
            this.transponderId = transponderId;
            this.routeId = routeId;
            this.protectedSection = protectedSection;
            this.nextSection = nextSection;
            this.sections = List.copyOf(sections);
            this.conflicts = List.copyOf(conflicts);
            this.stop = stop;
            this.caution = caution;
            this.proceed = proceed;
        }
    }
}
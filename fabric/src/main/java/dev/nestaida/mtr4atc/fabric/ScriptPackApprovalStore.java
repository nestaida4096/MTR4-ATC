package dev.nestaida.mtr4atc.fabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.nestaida.mtr4atc.common.ScriptPackSecurity;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Persistent operator allowlist for exact script-pack manifest hashes. */
final class ScriptPackApprovalStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("mtr4-atc").resolve("approved-packs.json");
    Set<ScriptPackSecurity.Approval> load() throws IOException {
        if (!Files.exists(file)) { Files.createDirectories(file.getParent()); save(Set.of()); return Set.of(); }
        if (Files.size(file) > 64 * 1024) throw new IOException("Approval file exceeds 64 KiB");
        ApprovalFile parsed = GSON.fromJson(Files.readString(file), ApprovalFile.class);
        if (parsed == null || parsed.apiVersion != 1 || parsed.approvals == null || parsed.approvals.size() > 1024)
            throw new IOException("Invalid approved-packs.json");
        Set<ScriptPackSecurity.Approval> result = new HashSet<>();
        for (ApprovalEntry entry : parsed.approvals) {
            if (entry == null) throw new IOException("Null approval entry");
            try {
                if (!result.add(new ScriptPackSecurity.Approval(entry.packId, entry.manifestSha256)))
                    throw new IOException("Duplicate approval entry");
            } catch (RuntimeException invalid) { throw new IOException("Invalid approval entry", invalid); }
        }
        return Set.copyOf(result);
    }
    void save(Set<ScriptPackSecurity.Approval> approvals) throws IOException {
        Files.createDirectories(file.getParent());
        ApprovalFile output = new ApprovalFile();
        approvals.stream().sorted(java.util.Comparator.comparing(ScriptPackSecurity.Approval::packId)
                .thenComparing(ScriptPackSecurity.Approval::manifestSha256))
                .forEach(a -> output.approvals.add(new ApprovalEntry(a.packId(), a.manifestSha256())));
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, GSON.toJson(output));
        try { Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
    }
    private static final class ApprovalFile { int apiVersion = 1; List<ApprovalEntry> approvals = new ArrayList<>(); }
    private static final class ApprovalEntry { String packId; String manifestSha256; ApprovalEntry() {} ApprovalEntry(String p, String h) { packId=p; manifestSha256=h; } }
}
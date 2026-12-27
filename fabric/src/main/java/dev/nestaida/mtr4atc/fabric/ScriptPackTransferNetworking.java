package dev.nestaida.mtr4atc.fabric;

import com.google.gson.Gson;
import dev.nestaida.mtr4atc.common.ScriptPackSecurity;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bounded server-side resource-pack script upload, approval, validation, and cache. */
public final class ScriptPackTransferNetworking {
    public static final Identifier UPLOAD = Mtr4AtcFabric.id("script_pack_upload");
    private static final Gson GSON = new Gson();
    private static final int MAX_PACKET_BYTES = 1_200_000;
    private static final int MAX_MANIFEST_BYTES = 16 * 1024;
    private static final int MAX_SCRIPT_BYTES = 32 * 1024;
    private static final int MAX_SCRIPTS = 128;
    private static final long COOLDOWN_NANOS = 30_000_000_000L;
    private static final ScriptPackSecurity.Cache CACHE = new ScriptPackSecurity.Cache(8 * 1024 * 1024);
    private static final ScriptPackApprovalStore STORE = new ScriptPackApprovalStore();
    private static final Map<UUID, Long> LAST_UPLOAD = new HashMap<>();
    private static Set<ScriptPackSecurity.Approval> approvals = Set.of();
    private ScriptPackTransferNetworking() {}

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(UPLOAD, (server, player, handler, buf, responseSender) -> {
            if (buf.readableBytes() > MAX_PACKET_BYTES) return;
            final Upload upload;
            try {
                String packId = buf.readString(128);
                byte[] manifestBytes = buf.readByteArray(MAX_MANIFEST_BYTES);
                if (manifestBytes.length == 0) return;
                int count = buf.readVarInt();
                if (count < 1 || count > MAX_SCRIPTS) return;
                Map<String, byte[]> payloads = new HashMap<>();
                for (int i = 0; i < count; i++) {
                    String path = buf.readString(192);
                    byte[] content = buf.readByteArray(MAX_SCRIPT_BYTES);
                    if (payloads.putIfAbsent(path, content) != null) return;
                }
                if (buf.isReadable()) return;
                ScriptPackSecurity.Manifest manifest = GSON.fromJson(new String(manifestBytes, StandardCharsets.UTF_8), ScriptPackSecurity.Manifest.class);
                if (manifest == null || !packId.equals(manifest.packId())) return;
                upload = new Upload(manifest, payloads);
            } catch (RuntimeException malformed) {
                Mtr4AtcFabric.LOGGER.warn("Rejected malformed script-pack upload from {}: {}", player.getGameProfile().getName(), malformed.getMessage());
                return;
            }
            server.execute(() -> accept(player, upload));
        });
    }

    private static void accept(ServerPlayerEntity player, Upload upload) {
        long now = System.nanoTime();
        synchronized (ScriptPackTransferNetworking.class) {
            LAST_UPLOAD.entrySet().removeIf(entry -> now - entry.getValue() > 300_000_000_000L);
            Long previous = LAST_UPLOAD.get(player.getUuid());
            if (previous != null && now - previous < COOLDOWN_NANOS) return;
            LAST_UPLOAD.put(player.getUuid(), now);
        }
        try {
            ScriptPackSecurity.VerifiedPack verified = ScriptPackSecurity.verify(upload.manifest(), upload.payloads(), approvals, ScriptPackSecurity.Limits.defaults());
            if (!CACHE.put(verified)) throw new IllegalArgumentException("Server script cache capacity exceeded");
            Mtr4AtcFabric.LOGGER.info("Accepted approved script pack: packId={} manifestSha256={} scripts={} bytes={} player={}",
                    verified.packId(), verified.manifestSha256(), verified.scriptPaths().size(), verified.totalBytes(), player.getGameProfile().getName());
        } catch (SecurityException | IllegalArgumentException rejected) {
            Mtr4AtcFabric.LOGGER.warn("Rejected script pack upload: packId={} manifestSha256={} reason={}",
                    upload.manifest().packId(), upload.manifest().manifestSha256(), rejected.getMessage());
        }
    }

    public static synchronized void reloadApprovals() {
        try { approvals = STORE.load(); CACHE.clear(); Mtr4AtcFabric.LOGGER.info("Loaded {} approved script-pack hashes", approvals.size()); }
        catch (Exception error) { approvals = Set.of(); CACHE.clear(); Mtr4AtcFabric.LOGGER.error("Script-pack approvals unavailable; uploads disabled", error); }
    }
    public static synchronized boolean approve(String packId, String hash) {
        Set<ScriptPackSecurity.Approval> next = new HashSet<>(approvals);
        if (!next.add(new ScriptPackSecurity.Approval(packId, hash))) return false;
        persist(next); return true;
    }
    public static synchronized boolean revoke(String packId, String hash) {
        ScriptPackSecurity.Approval approval = new ScriptPackSecurity.Approval(packId, hash);
        Set<ScriptPackSecurity.Approval> next = new HashSet<>(approvals);
        if (!next.remove(approval)) return false;
        persist(next); CACHE.revoke(packId, hash); return true;
    }
    private static void persist(Set<ScriptPackSecurity.Approval> next) {
        try { STORE.save(Set.copyOf(next)); approvals = Set.copyOf(next); }
        catch (Exception error) { throw new IllegalStateException("Could not persist script-pack approval", error); }
    }
    public static synchronized void clear() { CACHE.clear(); LAST_UPLOAD.clear(); approvals = Set.of(); }
    private record Upload(ScriptPackSecurity.Manifest manifest, Map<String, byte[]> payloads) {}
}
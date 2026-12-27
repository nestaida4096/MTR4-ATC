package dev.nestaida.mtr4atc.fabric.client;

import com.google.gson.Gson;
import dev.nestaida.mtr4atc.common.ScriptPackSecurity;
import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.ScriptPackTransferNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Offers scripts from one selected resource pack; the server independently verifies and approves them. */
public final class ScriptPackClientTransfer {
    private static final Gson GSON = new Gson();
    private static final Identifier MANIFEST_ID = Mtr4AtcFabric.id("scripts/manifest.json");
    private static final int MAX_MANIFEST_BYTES = 16 * 1024;
    private static final int MAX_SCRIPT_BYTES = 32 * 1024;
    private static final int MAX_SCRIPTS = 128;
    private static final int MAX_TOTAL_BYTES = 1024 * 1024;
    private ScriptPackClientTransfer() {}

    public static void offer(MinecraftClient client) {
        if (client.getResourceManager() == null || !ClientPlayNetworking.canSend(ScriptPackTransferNetworking.UPLOAD)) return;
        ResourceManager resources = client.getResourceManager();
        try {
            Resource manifestResource = resources.getResource(MANIFEST_ID).orElse(null);
            if (manifestResource == null) return;
            String packId = manifestResource.getResourcePackName();
            byte[] manifestJson = readBounded(manifestResource.getInputStream(), MAX_MANIFEST_BYTES);
            ManifestFile file = GSON.fromJson(new String(manifestJson, StandardCharsets.UTF_8), ManifestFile.class);
            if (file == null || file.apiVersion != 1 || file.version == null || file.scripts == null
                    || file.scripts.isEmpty() || file.scripts.size() > MAX_SCRIPTS) throw new IOException("Invalid script manifest");
            ScriptPackSecurity.Manifest manifest = new ScriptPackSecurity.Manifest(packId, file.apiVersion, file.version, file.scripts);
            Map<String, byte[]> payloads = new HashMap<>();
            int totalBytes = 0;
            for (ScriptPackSecurity.Descriptor descriptor : manifest.scripts()) {
                Resource resource = resources.getResource(new Identifier(Mtr4AtcFabric.MOD_ID, descriptor.path())).orElse(null);
                if (resource == null || resource.getPack() != manifestResource.getPack())
                    throw new IOException("Script is missing or belongs to another resource pack: " + descriptor.path());
                byte[] content = readBounded(resource.getInputStream(), MAX_SCRIPT_BYTES);
                if (content.length != descriptor.sizeBytes() || !ScriptPackSecurity.sha256(content).equals(descriptor.sha256()))
                    throw new IOException("Script size or SHA-256 mismatch: " + descriptor.path());
                totalBytes = Math.addExact(totalBytes, content.length);
                if (totalBytes > MAX_TOTAL_BYTES) throw new IOException("Script pack exceeds 1 MiB");
                payloads.put(descriptor.path(), content);
            }
            PacketByteBuf packet = PacketByteBufs.create();
            packet.writeString(packId, 128);
            packet.writeByteArray(GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
            packet.writeVarInt(manifest.scripts().size());
            for (ScriptPackSecurity.Descriptor descriptor : manifest.scripts()) {
                packet.writeString(descriptor.path(), 192);
                packet.writeByteArray(payloads.get(descriptor.path()));
            }
            ClientPlayNetworking.send(ScriptPackTransferNetworking.UPLOAD, packet);
            Mtr4AtcFabric.LOGGER.info("Offered resource-pack scripts: packId={} manifestSha256={} scripts={} bytes={}",
                    packId, manifest.manifestSha256(), payloads.size(), totalBytes);
        } catch (Exception invalid) {
            Mtr4AtcFabric.LOGGER.warn("Resource-pack script upload was not sent: {}", invalid.getMessage());
        }
    }

    private static byte[] readBounded(InputStream input, int maximum) throws IOException {
        try (input) {
            byte[] bytes = input.readNBytes(maximum + 1);
            if (bytes.length > maximum) throw new IOException("Resource exceeds byte limit");
            return bytes;
        }
    }
    private static final class ManifestFile {
        int apiVersion;
        String version;
        java.util.List<ScriptPackSecurity.Descriptor> scripts;
    }
}
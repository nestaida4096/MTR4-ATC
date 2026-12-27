package dev.nestaida.mtr4atc.common;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Server-side validation primitives for untrusted resource-pack script uploads.
 *
 * <p>A client-provided pack ID is only a label, never proof of identity. Trust is granted
 * exclusively to the exact (pack ID, canonical manifest SHA-256) pair approved by an operator.</p>
 */
public final class ScriptPackSecurity {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static boolean validPackId(String value) {
        return value != null && !value.isBlank() && value.length() <= 128
                && value.chars().noneMatch(Character::isISOControl);
    }

    private ScriptPackSecurity() {}

    public record Limits(int maxManifestBytes, int maxScripts, int maxScriptBytes, int maxTotalBytes) {
        public Limits {
            if (maxManifestBytes < 1 || maxScripts < 1 || maxScriptBytes < 1 || maxTotalBytes < 1
                    || maxScriptBytes > maxTotalBytes) {
                throw new IllegalArgumentException("Invalid script-pack limits");
            }
        }

        public static Limits defaults() {
            return new Limits(16 * 1024, 128, 32 * 1024, 1024 * 1024);
        }
    }

    public record Descriptor(String path, String sha256, int sizeBytes) {
        public Descriptor {
            if (!validScriptPath(path)) throw new IllegalArgumentException("Invalid script path");
            if (sha256 == null || !SHA256.matcher(sha256).matches())
                throw new IllegalArgumentException("SHA-256 must be 64 lowercase hexadecimal characters");
            if (sizeBytes < 1) throw new IllegalArgumentException("Script size must be positive");
        }
    }

    public record Manifest(String packId, int apiVersion, String version, List<Descriptor> scripts) {
        public Manifest {
            if (!validPackId(packId))
                throw new IllegalArgumentException("Invalid pack ID");
            if (apiVersion != 1) throw new IllegalArgumentException("Unsupported script-pack API version");
            if (version == null || version.isBlank() || version.length() > 64)
                throw new IllegalArgumentException("Invalid pack version");
            if (scripts == null || scripts.isEmpty() || scripts.size() > Limits.defaults().maxScripts())
                throw new IllegalArgumentException("Script pack must contain 1..128 scripts");
            List<Descriptor> copy = new ArrayList<>(scripts);
            copy.forEach(Objects::requireNonNull);
            copy.sort(java.util.Comparator.comparing(Descriptor::path));
            for (int i = 1; i < copy.size(); i++) {
                if (copy.get(i - 1).path().equals(copy.get(i).path()))
                    throw new IllegalArgumentException("Duplicate script path");
            }
            scripts = List.copyOf(copy);
        }

        /** Length-prefixed canonical binary representation; independent of JSON field order. */
        public byte[] canonicalBytes() {
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (DataOutputStream out = new DataOutputStream(bytes)) {
                    out.writeInt(apiVersion);
                    writeUtf8(out, packId);
                    writeUtf8(out, version);
                    out.writeInt(scripts.size());
                    for (Descriptor descriptor : scripts) {
                        writeUtf8(out, descriptor.path());
                        writeUtf8(out, descriptor.sha256());
                        out.writeInt(descriptor.sizeBytes());
                    }
                }
                return bytes.toByteArray();
            } catch (IOException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        public String manifestSha256() {
            return sha256(canonicalBytes());
        }
    }

    public record Approval(String packId, String manifestSha256) {
        public Approval {
            if (!validPackId(packId)
                    || manifestSha256 == null || !SHA256.matcher(manifestSha256).matches()) {
                throw new IllegalArgumentException("Invalid script-pack approval");
            }
        }
    }

    public static final class VerifiedPack {
        private final String packId;
        private final String version;
        private final String manifestSha256;
        private final Map<String, byte[]> scripts;
        private final int totalBytes;

        private VerifiedPack(Manifest manifest, Map<String, byte[]> payloads, int totalBytes) {
            this.packId = manifest.packId();
            this.version = manifest.version();
            this.manifestSha256 = manifest.manifestSha256();
            Map<String, byte[]> copy = new LinkedHashMap<>();
            payloads.forEach((path, bytes) -> copy.put(path, bytes.clone()));
            this.scripts = Collections.unmodifiableMap(copy);
            this.totalBytes = totalBytes;
        }

        public String packId() { return packId; }
        public String version() { return version; }
        public String manifestSha256() { return manifestSha256; }
        public int totalBytes() { return totalBytes; }
        public Set<String> scriptPaths() { return scripts.keySet(); }
        public byte[] script(String path) {
            byte[] bytes = scripts.get(path);
            return bytes == null ? null : bytes.clone();
        }
    }

    public static VerifiedPack verify(Manifest manifest, Map<String, byte[]> payloads,
            Set<Approval> approvals, Limits limits) {
        Objects.requireNonNull(manifest, "manifest");
        Objects.requireNonNull(payloads, "payloads");
        Objects.requireNonNull(approvals, "approvals");
        Objects.requireNonNull(limits, "limits");

        if (manifest.canonicalBytes().length > limits.maxManifestBytes())
            throw new IllegalArgumentException("Manifest exceeds configured byte limit");
        if (manifest.scripts().size() > limits.maxScripts())
            throw new IllegalArgumentException("Too many scripts");
        if (!approvals.contains(new Approval(manifest.packId(), manifest.manifestSha256())))
            throw new SecurityException("Script pack is not approved by the server");

        if (payloads.size() != manifest.scripts().size())
            throw new IllegalArgumentException("Payload set does not match manifest");
        int total = 0;
        for (Descriptor descriptor : manifest.scripts()) {
            byte[] bytes = payloads.get(descriptor.path());
            if (bytes == null) throw new IllegalArgumentException("Missing script payload: " + descriptor.path());
            if (bytes.length != descriptor.sizeBytes())
                throw new IllegalArgumentException("Script size mismatch: " + descriptor.path());
            if (bytes.length > limits.maxScriptBytes())
                throw new IllegalArgumentException("Script exceeds per-file byte limit: " + descriptor.path());
            total = Math.addExact(total, bytes.length);
            if (total > limits.maxTotalBytes()) throw new IllegalArgumentException("Script pack exceeds total byte limit");
            if (!sha256(bytes).equals(descriptor.sha256()))
                throw new SecurityException("Script SHA-256 mismatch: " + descriptor.path());
        }
        for (String path : payloads.keySet()) {
            if (manifest.scripts().stream().noneMatch(descriptor -> descriptor.path().equals(path)))
                throw new IllegalArgumentException("Undeclared script payload: " + path);
        }
        return new VerifiedPack(manifest, payloads, total);
    }

    private static boolean validScriptPath(String path) {
        if (path == null || !path.matches("[a-z0-9_./-]{1,192}") || !path.startsWith("scripts/") || !path.endsWith(".js")
                || path.startsWith("/") || path.contains("\\") || path.indexOf('\0') >= 0) return false;
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
        }
        return true;
    }

    private static void writeUtf8(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    public static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest) result.append(String.format("%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Byte-bounded server-owned LRU cache. Disconnecting a client does not mutate this cache. */
    public static final class Cache {
        private final int maxBytes;
        private final LinkedHashMap<String, VerifiedPack> packs = new LinkedHashMap<>(16, 0.75f, true);
        private int currentBytes;

        public Cache(int maxBytes) {
            if (maxBytes < 1) throw new IllegalArgumentException("maxBytes must be positive");
            this.maxBytes = maxBytes;
        }

        public synchronized boolean put(VerifiedPack pack) {
            Objects.requireNonNull(pack, "pack");
            if (pack.totalBytes() > maxBytes) return false;
            VerifiedPack previous = packs.remove(pack.manifestSha256());
            if (previous != null) currentBytes -= previous.totalBytes();
            while (currentBytes + pack.totalBytes() > maxBytes && !packs.isEmpty()) {
                String eldest = packs.keySet().iterator().next();
                currentBytes -= packs.remove(eldest).totalBytes();
            }
            packs.put(pack.manifestSha256(), pack);
            currentBytes += pack.totalBytes();
            return true;
        }

        public synchronized VerifiedPack get(String manifestSha256) {
            return packs.get(manifestSha256);
        }

        public synchronized boolean revoke(String packId, String manifestSha256) {
            VerifiedPack pack = packs.get(manifestSha256);
            if (pack == null || !pack.packId().equals(packId)) return false;
            packs.remove(manifestSha256);
            currentBytes -= pack.totalBytes();
            return true;
        }

        public synchronized void clear() {
            packs.clear();
            currentBytes = 0;
        }

        public synchronized int size() { return packs.size(); }
        public synchronized int currentBytes() { return currentBytes; }
    }
}

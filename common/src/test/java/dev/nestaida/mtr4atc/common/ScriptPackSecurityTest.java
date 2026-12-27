package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class ScriptPackSecurityTest {
    private static final ScriptPackSecurity.Limits LIMITS = new ScriptPackSecurity.Limits(4096, 4, 64, 128);
    private static final byte[] SCRIPT = "return input.signal | 0;".getBytes(StandardCharsets.UTF_8);

    private ScriptPackSecurity.Manifest manifest(String packId, String path, byte[] bytes) {
        return new ScriptPackSecurity.Manifest(packId, 1, "1.0.0",
                List.of(new ScriptPackSecurity.Descriptor(path, ScriptPackSecurity.sha256(bytes), bytes.length)));
    }

    private ScriptPackSecurity.VerifiedPack verify(ScriptPackSecurity.Manifest manifest, byte[] bytes) {
        return ScriptPackSecurity.verify(manifest, Map.of(manifest.scripts().get(0).path(), bytes),
                Set.of(new ScriptPackSecurity.Approval(manifest.packId(), manifest.manifestSha256())), LIMITS);
    }

    @Test void verifiesExactApprovedPackAndReturnsDefensiveCopies() {
        var manifest = manifest("example-pack", "scripts/main.js", SCRIPT);
        var pack = verify(manifest, SCRIPT);
        byte[] returned = pack.script("scripts/main.js");
        returned[0] = 0;
        assertArrayEquals(SCRIPT, pack.script("scripts/main.js"));
        assertEquals(manifest.manifestSha256(), pack.manifestSha256());
    }

    @Test void rejectsUnapprovedPackAndPackIdentitySubstitution() {
        var manifest = manifest("example-pack", "scripts/main.js", SCRIPT);
        var approval = new ScriptPackSecurity.Approval("other-pack", manifest.manifestSha256());
        assertThrows(SecurityException.class, () -> ScriptPackSecurity.verify(manifest,
                Map.of("scripts/main.js", SCRIPT), Set.of(approval), LIMITS));
    }

    @Test void rejectsTamperedPayloadAndMismatchedSize() {
        var manifest = manifest("example-pack", "scripts/main.js", SCRIPT);
        byte[] tampered = SCRIPT.clone();
        tampered[0] ^= 1;
        var approval = Set.of(new ScriptPackSecurity.Approval("example-pack", manifest.manifestSha256()));
        assertThrows(SecurityException.class, () -> ScriptPackSecurity.verify(manifest,
                Map.of("scripts/main.js", tampered), approval, LIMITS));
        assertThrows(IllegalArgumentException.class, () -> ScriptPackSecurity.verify(manifest,
                Map.of("scripts/main.js", new byte[1]), approval, LIMITS));
    }

    @Test void rejectsPathTraversalAndDuplicatePaths() {
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptPackSecurity.Descriptor("scripts/../escape.js", ScriptPackSecurity.sha256(SCRIPT), SCRIPT.length));
        var descriptor = new ScriptPackSecurity.Descriptor("scripts/main.js", ScriptPackSecurity.sha256(SCRIPT), SCRIPT.length);
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptPackSecurity.Manifest("pack", 1, "1", List.of(descriptor, descriptor)));
    }

    @Test void rejectsOversizedPayloadAndUndeclaredFiles() {
        var manifest = manifest("example-pack", "scripts/main.js", SCRIPT);
        var approval = Set.of(new ScriptPackSecurity.Approval("example-pack", manifest.manifestSha256()));
        assertThrows(IllegalArgumentException.class, () -> ScriptPackSecurity.verify(manifest,
                Map.of("scripts/main.js", new byte[65]), approval, LIMITS));
        assertThrows(IllegalArgumentException.class, () -> ScriptPackSecurity.verify(manifest,
                Map.of("scripts/main.js", SCRIPT, "scripts/extra.js", SCRIPT), approval, LIMITS));
    }

    @Test void cacheIsByteBoundedLruAndSupportsRevocation() {
        byte[] firstBytes = "a".getBytes(StandardCharsets.UTF_8);
        byte[] secondBytes = "b".getBytes(StandardCharsets.UTF_8);
        var firstManifest = manifest("pack-a", "scripts/a.js", firstBytes);
        var secondManifest = manifest("pack-b", "scripts/b.js", secondBytes);
        var first = verify(firstManifest, firstBytes);
        var second = verify(secondManifest, secondBytes);
        var cache = new ScriptPackSecurity.Cache(1);
        assertTrue(cache.put(first));
        assertTrue(cache.put(second));
        assertNull(cache.get(first.manifestSha256()));
        assertSame(second, cache.get(second.manifestSha256()));
        assertTrue(cache.revoke("pack-b", second.manifestSha256()));
        assertEquals(0, cache.currentBytes());
    }

    @Test void canonicalManifestDigestIsIndependentOfDescriptorOrder() {
        byte[] a = "a".getBytes(StandardCharsets.UTF_8);
        byte[] b = "b".getBytes(StandardCharsets.UTF_8);
        var da = new ScriptPackSecurity.Descriptor("scripts/a.js", ScriptPackSecurity.sha256(a), 1);
        var db = new ScriptPackSecurity.Descriptor("scripts/b.js", ScriptPackSecurity.sha256(b), 1);
        var first = new ScriptPackSecurity.Manifest("pack", 1, "1", List.of(da, db));
        var second = new ScriptPackSecurity.Manifest("pack", 1, "1", List.of(db, da));
        assertEquals(first.manifestSha256(), second.manifestSha256());
    }
}

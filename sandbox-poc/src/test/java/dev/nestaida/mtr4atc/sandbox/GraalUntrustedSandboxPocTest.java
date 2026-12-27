package dev.nestaida.mtr4atc.sandbox;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.SandboxPolicy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class GraalUntrustedSandboxPocTest {
    @BeforeAll
    static void requireExplicitOracleGraalVmRun() {
        Assumptions.assumeTrue(Boolean.getBoolean("mtr4atc.sandbox.poc.enabled"),
                "Run explicitly on Oracle GraalVM for JDK 17 with -Pmtr4atcSandboxPoc=true");
    }

    private Context newContext() {
        return Context.newBuilder("js")
                .sandbox(SandboxPolicy.UNTRUSTED)
                .allowHostAccess(HostAccess.UNTRUSTED)
                .in(new ByteArrayInputStream(new byte[0]))
                .out(new ByteArrayOutputStream())
                .err(new ByteArrayOutputStream())
                .option("engine.MaxIsolateMemory", "64MB")
                .option("sandbox.MaxHeapMemory", "8MB")
                .option("sandbox.MaxCPUTime", "100ms")
                .option("sandbox.MaxStatements", "20000")
                .option("sandbox.MaxStackFrames", "32")
                .option("sandbox.MaxThreads", "1")
                .option("sandbox.MaxASTDepth", "64")
                .option("sandbox.MaxOutputStreamSize", "256B")
                .option("sandbox.MaxErrorStreamSize", "256B")
                .build();
    }

    @Test void normalScriptReturnsPrimitiveValue() {
        try (Context context = newContext()) {
            assertEquals(42, context.eval("js", "(() => 42)()").asInt());
        }
    }

    @Test void hostClassLookupIsDenied() {
        try (Context context = newContext()) {
            assertThrows(PolyglotException.class,
                    () -> context.eval("js", "Java.type('java.lang.System')"));
        }
    }

    @Test void infiniteLoopIsCancelledByCpuOrStatementQuota() {
        try (Context context = newContext()) {
            PolyglotException error = assertThrows(PolyglotException.class,
                    () -> context.eval("js", "let i = 0; while (true) { i++; }"));
            assertTrue(error.isResourceExhausted());
            assertTrue(error.isCancelled());
        }
    }

    @Test void recursiveScriptIsBounded() {
        try (Context context = newContext()) {
            PolyglotException error = assertThrows(PolyglotException.class,
                    () -> context.eval("js", "function recurse(){ return recurse(); } recurse();"));
            assertTrue(error.isResourceExhausted());
        }
    }

    @Test void outputFloodIsBounded() {
        try (Context context = newContext()) {
            PolyglotException error = assertThrows(PolyglotException.class,
                    () -> context.eval("js", "while(true) print('1234567890');"));
            assertTrue(error.isResourceExhausted());
        }
    }

    @Test void hostProcessAndFileGlobalsAreUnavailable() {
        try (Context context = newContext()) {
            assertThrows(PolyglotException.class,
                    () -> context.eval("js", "Java.type('java.lang.Runtime').getRuntime().exec('not-run')"));
            assertTrue(context.eval("js", "typeof process === 'undefined' && typeof require === 'undefined'").asBoolean());
        }
    }
}

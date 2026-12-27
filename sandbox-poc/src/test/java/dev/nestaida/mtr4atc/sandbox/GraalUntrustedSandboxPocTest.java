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

    private Context newContext() { return newContext("100ms", "8MB"); }

    private Context newContext(String cpuTime, String heapMemory) {
        return Context.newBuilder("js")
                .sandbox(SandboxPolicy.UNTRUSTED)
                .allowHostAccess(HostAccess.UNTRUSTED)
                .in(new ByteArrayInputStream(new byte[0]))
                .out(new ByteArrayOutputStream())
                .err(new ByteArrayOutputStream())
                .option("engine.MaxIsolateMemory", "64MB")
                .option("sandbox.MaxHeapMemory", heapMemory)
                .option("sandbox.MaxCPUTime", cpuTime)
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

    @Test void allocationPressureIsBoundedByGuestHeapLimit() {
        try (Context context = newContext("2s", "2MB")) {
            PolyglotException error = assertThrows(PolyglotException.class,
                    () -> context.eval("js", "let a = []; for (let i = 0; i < 100000; i++) a.push(new Array(100).fill('allocation-pressure'));"));
            assertTrue(error.isResourceExhausted());
        }
    }

    @Test void aFreshContextWorksAfterAQuotaCancellation() {
        try (Context limited = newContext()) {
            assertThrows(PolyglotException.class, () -> limited.eval("js", "while (true) {}"));
        }
        try (Context fresh = newContext()) {
            assertEquals(7, fresh.eval("js", "3 + 4").asInt());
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

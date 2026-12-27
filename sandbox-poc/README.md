# GraalVM UNTRUSTED sandbox PoC (Java 17)

This is an isolated proof-of-concept module. It is not linked into the Fabric mod and is not enabled at runtime.

## Runtime requirement

The tests require **Oracle GraalVM for JDK 17** with the JavaScript language and Polyglot sandbox support. The JDK 17 security guide documents the UNTRUSTED policy and its CPU, statement, heap, isolate-memory, stack, AST-depth, thread, and output limits. GraalVM Community Edition does not provide the ISOLATED/UNTRUSTED sandbox policy for this JDK 17 line. A normal Temurin/OpenJDK 17 runtime is not sufficient.

Do not silently fall back to TRUSTED or CONSTRAINED when the requested sandbox is unavailable. The production feature must remain disabled unless the exact runtime and policy are verified.

## Run

On a machine already provisioned with the supported Oracle GraalVM JDK 17:

```sh
java -version
gradle :sandbox-poc:test -Pmtr4atcSandboxPoc=true
```

The tests exercise a normal result, host class lookup denial, infinite-loop CPU/statement cancellation, recursion limits, output limits, and absence of process/Node-style globals. CI on the project's standard Temurin 17 image compiles this module but deliberately does not claim to validate the UNTRUSTED policy.

## Production constraints not proven by this PoC

- A bounded worker/process boundary is still required so a script can never execute on the TSC simulation thread.
- Each trust domain must have a distinct Polyglot Engine; do not share compiled code across untrusted pack identities.
- Host inputs must be copied into guest-owned primitive/JSON data. Do not expose Minecraft, MTR, Java collections, callbacks, or mutable host objects.
- Use one-shot immutable output (one signed 32-bit integer) and validate it again on the host.
- The sandbox limits are per-context controls, not a substitute for OS-level process isolation and server-wide concurrency quotas.
- The target Java 17 runtime distribution and licensing/redistribution terms must be settled before bundling or requiring it for production servers.

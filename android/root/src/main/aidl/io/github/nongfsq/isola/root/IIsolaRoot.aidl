package io.github.nongfsq.isola.root;

import io.github.nongfsq.isola.root.CommitResult;
import io.github.nongfsq.isola.root.ExecResult;
import io.github.nongfsq.isola.root.StateBlob;

// The root service interface (ADR-0001 "Root service interface", ADR-0002 and Amendment 1).
// Versioned: once released, a call is only added, never changed, and VERSION goes up with
// each addition. Version 1 is not released yet.
interface IIsolaRoot {
    const int VERSION = 1;

    int version();

    // The rule file (bytes and sha256, by java.io) and the backend facts. No sirm.sh.
    StateBlob readState();

    // isolad <command> for one read-only command: "status", "rules" or "version". "status" and
    // "rules" ask the daemon's socket first and fall back to the CLI. Anything else is refused
    // with exit 2 and nothing is run.
    ExecResult engine(String command);

    // The RuleWriter writes bytes as the rule file if its sha256 is still expectedSha.
    CommitResult commit(String expectedSha, in byte[] bytes);

    // sirm.sh restart <expectedRules>: the backend loads the file.
    ExecResult reload(int expectedRules);
}

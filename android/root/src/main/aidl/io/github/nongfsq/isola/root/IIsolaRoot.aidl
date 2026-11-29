package io.github.nongfsq.isola.root;

import io.github.nongfsq.isola.root.ExecResult;
import io.github.nongfsq.isola.root.RulesBlob;

// The root service interface (ADR-0001 "Root service interface", ADR-0002). Versioned:
// a call is only added, never changed; VERSION goes up with each addition.
// The only writer of the rule file is the bundled sirm.sh, through commit().
interface IIsolaRoot {
    const int VERSION = 1;

    int version();

    // The rule file's bytes and sha256, read directly.
    RulesBlob readRules();

    // sirm.sh status (sirm-contract section 5).
    ExecResult backend();

    // isolad <command> for one read-only command: "status", "rules" or "version".
    // Anything else is refused with exit 2 and nothing is run.
    ExecResult engine(String command);

    // sirm.sh commit <expectedSha> <bytes.length>, with bytes on stdin.
    ExecResult commit(String expectedSha, in byte[] bytes);

    // sirm.sh restart <expectedRules>: the backend loads the file.
    ExecResult reload(int expectedRules);
}

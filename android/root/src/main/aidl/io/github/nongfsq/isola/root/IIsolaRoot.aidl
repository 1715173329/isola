package io.github.nongfsq.isola.root;

import io.github.nongfsq.isola.root.AppOpsResult;
import io.github.nongfsq.isola.root.BackupsBlob;
import io.github.nongfsq.isola.root.CommitResult;
import io.github.nongfsq.isola.root.DirsResult;
import io.github.nongfsq.isola.root.ExecResult;
import io.github.nongfsq.isola.root.StateBlob;

// The root service interface (ADR-0001 "Root service interface", ADR-0002 and Amendment 1).
// Versioned: once released, a call is only added, never changed, and VERSION goes up with
// each addition. Version 1 is not released yet.
interface IIsolaRoot {
    const int VERSION = 2;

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

    // ---- Version 2 (NA3.c): the server sheet, backups and diagnostics. Append only.

    // Storage Isolation's server facts: sirm.sh status, then sirm.sh loaded, in one reply.
    ExecResult legacy();

    // The newest backups with their bytes, newest first (sirm.sh backups).
    BackupsBlob backups();

    // sirm.sh restore semantics through the RuleWriter: file must be a backup from backups(), the
    // rule file must still have expectedSha, and the current file is backed up first.
    CommitResult restore(String file, String expectedSha);

    // sirm.sh mounts semantics: MOUNT= lines from isolad's primary records, or from /proc.
    ExecResult mounts(in String[] pkgs);

    // The N7 Copy diagnostics report, assembled here. Never the rule file's content.
    String diagnostics();

    // ---- Version 2 (NA3.b): the folder tree and the All-files app-op. Append only.

    // Folders under /data/media/0/<path>, depth 1 or 2, hidden ones skipped (`sirm.sh dirs`).
    // java.io in the root process; symbolic links are not followed.
    DirsResult listDirs(String path, int depth);

    // The MANAGE_EXTERNAL_STORAGE app-op of each package (`sirm.sh appinfo`): AppOpsManager as
    // root, falling back to `cmd appops get` for a package where that fails.
    AppOpsResult manageStorageOps(in String[] packages);

    // ---- Version 2 (NA3.d): the S7 settings. Append only.

    // sirm.sh notify on|off: the module's "Ask about new apps" setting. Replies NOTIFY= and
    // WATCH_PID=, as sirm.sh status does.
    ExecResult setNotify(boolean on);

    // sirm.sh force-stop <pkg>...: am force-stop --user 0 for each package. A name that is not a
    // package name gets SKIP= and reaches no program.
    ExecResult forceStop(in String[] pkgs);
}

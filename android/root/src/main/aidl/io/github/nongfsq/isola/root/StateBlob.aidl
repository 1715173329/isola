package io.github.nongfsq.isola.root;

import io.github.nongfsq.isola.root.ExecResult;
import io.github.nongfsq.isola.root.RulesBlob;

// readState(): the rule file and the backend facts, read in the root process without sirm.sh
// (ADR-0002 Amendment 1). :core's BackendStatus.from(BackendProbe) judges them.
parcelable StateBlob {
    RulesBlob rules;
    boolean isoladExecutable;
    boolean engineDisableFile;
    boolean engineRemoveFile;
    // isolad status, when isolad is executable.
    @nullable ExecResult engineStatus;
    // isolad version, only when status gave no complete reply.
    @nullable ExecResult engineVersion;
    // Storage Isolation, only looked up when the engine is not the backend; 0 when not running.
    int serverPid;
    @nullable String serverVersion;
    int daemonPid;
    // Wall time of the whole read in the root process, in microseconds.
    long micros;
}

package io.github.nongfsq.isola.root;

// A RuleWriter's outcome across Binder (RuleWriter.kt has the contract).
parcelable CommitResult {
    const int SAVED = 0;
    const int CONFLICT = 1;
    const int FAILED = 2;

    int outcome;
    // SAVED: the new file's sha256, and the backup's path (null when there was no previous file).
    @nullable String newSha;
    @nullable String backup;
    // FAILED: why, and whether the rule file may have changed.
    @nullable String reason;
    boolean written;
    // Wall time in the root process, in microseconds.
    long micros;
}

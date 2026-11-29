package io.github.nongfsq.isola.root;

// manageStorageOps(): the MANAGE_EXTERNAL_STORAGE app-op per package (`sirm.sh appinfo`).
parcelable AppOpsResult {
    // packages[i] has modes[i], an `appops` mode word: allow, ignore, deny, default, foreground.
    // Invalid package names are skipped, so they have no entry.
    String[] packages;
    String[] modes;
    // Wall time in the root process, in microseconds.
    long micros;
}

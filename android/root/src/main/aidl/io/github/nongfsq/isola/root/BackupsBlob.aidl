package io.github.nongfsq.isola.root;

import io.github.nongfsq.isola.root.BackupFile;

// backups(): the newest backups, newest first, and how many there are in all.
parcelable BackupsBlob {
    List<BackupFile> entries;
    int total;
    // Set when the backups directory exists but could not be read.
    @nullable String error;
    // Wall time in the root process, in microseconds.
    long micros;
}

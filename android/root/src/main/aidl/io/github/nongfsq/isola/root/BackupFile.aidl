package io.github.nongfsq.isola.root;

// One backup in backups/ (sirm-contract §5 `backups`), with its bytes for S7's diff.
parcelable BackupFile {
    String path;
    long size;
    // Modification time, epoch seconds.
    long mtime;
    // Null when it would not fit the reply's budget or could not be read.
    @nullable byte[] bytes;
}

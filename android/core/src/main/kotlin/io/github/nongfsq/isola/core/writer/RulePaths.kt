package io.github.nongfsq.isola.core.writer

/**
 * The paths the rule-file writer touches, as `sirm.sh` names them (sirm-contract §1).
 *
 * [root] plays the part of `SIRM_TEST_ROOT`: it is empty on a device, and a temporary
 * directory in tests and in the differential harness. It does not end with `/`.
 */
public class RulePaths(
    public val root: String = "",
) {
    /** `$R/data/adb/storage-isolation`. */
    public val ruleDir: String = "$root/data/adb/storage-isolation"

    /** `$R/data/adb/storage-isolation/configuration.json`, the rule file. */
    public val config: String = "$ruleDir/configuration.json"

    /** The temp file of one write, in the rule file's own directory. */
    public val temp: String = "$ruleDir/.configuration.json.sirm-tmp"

    /** Isola's data dir, mode 700. */
    public val dataDir: String = "$root/data/adb/storage_isolation_rule_manager"

    /** Backups, mode 700, each file mode 600. */
    public val backupDir: String = "$dataDir/backups"

    /** The path of the backup file called [name]. */
    public fun backup(name: String): String = "$backupDir/$name"
}

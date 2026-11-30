#!/system/bin/sh
# Runs when the module is removed (ADR-0004 §6): delete the shim's state only. The rule
# file, backups and settings stay, as they do when 2.x is removed.
# ISOLA_TEST_ROOT prefixes the path in the host tests; on a phone it is empty.
rm -rf "${ISOLA_TEST_ROOT:-}/data/adb/storage_isolation_rule_manager/shim"

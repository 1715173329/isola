// Isola shim: the root companion's state handling, run in zygiskd when system_server starts.
#ifndef ISOLA_SHIM_COMPANION_H
#define ISOLA_SHIM_COMPANION_H

#include "policy.h"

// Reads the boot facts under `root` ("" on the phone; a temp folder in the host test),
// decides with shim_decide(), and writes the shim state in
// <root>/data/adb/storage_isolation_rule_manager/shim/:
//   armed, last_boot  on arming;
//   off               on a trip, holding the reason ("restart" or "unsettled");
//   status            always: "<boot_id> <state> <reason...>" for service.sh;
//   breaker.log       one line per start.
// `sdk` is ro.build.version.sdk (0 if unreadable).
enum shim_verdict shim_companion_run(const char *root, int sdk);

#endif

# NA4.a new-app notifications on emulator-5556

Date: 2026-11-30, 08:55 UTC. Build: branch `na4a-notify` `9011b4d`. Script:
[`na4a/na4a-notify.sh`](na4a/na4a-notify.sh), unattended, under `emu_lock`.

The AVD is standing-allowed. The data is fictional: the AVD's seed rule file, with the test
APK as the "new app".

## Setup and restore
- **Rule file:** the seed was backed up at rest in `/data/adb/` and checked against the
  original's sha, size, owner, mode, mtime and label.
- **Watcher:** the module's running watcher (2.1.0's script) was paused. Its `known-apps` and
  `new-apps` files were saved.
- **App:** installed with a 30-minute Magisk grant and `POST_NOTIFICATIONS` granted.
- **Script:** the branch's `sirm.sh` was pushed, and its `scan-new` pass recorded the baseline.

## Results
| Step | Result |
|---|---|
| 1. A new app, with Isola allowed to notify | One `scan-new` pass, under 1 s. Isola posted the notification, titled "New app: io.github.nongfsq.isola.test", with one action, "Isolate". The shell posted nothing. |
| 2. Isola may not notify (`POST_NOTIFICATIONS` revoked) | Isola posted nothing, and the receiver answered `result=0`, so `sirm.sh` takes the shell branch. See the finding below for what that branch shows. |
| 3. **Isolate** in the shade | `MainActivity` opened on S2 and turned the switch on once the live file showed. The rule went from 1609 to 1709 B, `root:root` 600, label kept. The engine shows the test APK's rule `enabled=1 state=active`. The notification was gone, and only the test APK was force-stopped ("Restart apps after a change"). |

## Exit checks (all passed)
- The rule file matches the start: sha, size, owner, mode, mtime and label.
- Magisk's policies table matches the start.
- `known-apps` and `new-apps` have the same sha as at the start.
- The module's watcher runs again (`watch-start`).
- No Isola package is left, and no temp file is left.

## Finding: 2.x's shell notification doesn't show on Android 13+ here
- `cmd notification post`, run as root, prints "posting for user 0". But no record appears,
  because `com.android.shell` holds no `POST_NOTIFICATIONS` grant on this Android 16 AVD.
- So without the app, or with Isola's notifications off, the 2.x fallback may be invisible.
  NA4.a's app path is the one that shows.
- Still to check: whether the Pixel 7's shell may notify. That needs a phone sitting, held
  while the test workflow is redesigned.

## Not covered
- The module watcher's own loop calling the new code: the module on 5556 is still 2.1.0's.
  The pass was run with `scan-new` on the branch's script. `setNotify`'s switch to the
  module's script is covered by `RootOpsTest`.
- The Pixel 7.

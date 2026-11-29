# UI speed baseline: why the WebUI feels slow

Date: 2026-11-29 · For: ADR-0001 (UI stack) and the renovation dossier ·
Source commit: `5bf946e` · Device: AVD only. The owner's Pixel was not touched.

The owner reports that refresh and the top-right buttons are slow. This record
measures what each action costs, where the time goes, and what is still unknown.

## 1. How `ksu.exec` runs a command (source read)

KernelSU Next `manager/.../ui/webui/WebViewInterface.kt` (branch `dev`, last change
`e9f2356`, 2026-09-20), lines 79–105:

- `exec(cmd, options, callbackFunc)` is an `@JavascriptInterface` method. It calls
  `withNewRootShell(true) { newJob().add(cmd)….exec() }`. That builds a **new root
  shell** for the call (`ksud debug su -g || su --mount-master || sh`, from
  `ui/util/KsuCli.kt:70–94`), runs the command, waits for it to finish, and only
  then posts the callback with `evaluateJavascript`.
- A `@JavascriptInterface` call is synchronous for the page: JavaScript waits until
  the Java method returns (Android WebView, `addJavascriptInterface`). So
  **each `ksu.exec` blocks the page's JavaScript thread for the whole command**,
  and `Promise.all([sirm('status'), sirm('read'), sirm('apps'), sirm('new-apps')])`
  (`module/webroot/app.js:184`, `:232`) runs the four commands **one after another**,
  not in parallel. Taps that arrive in the meantime wait.
- `spawn(command, args, options, callbackFunc)` (lines 107–179) is asynchronous: it
  enqueues the job on its own shell and returns at once, streaming stdout lines back.
  Isola doesn't use it.
- APatch's `app/.../ui/webui/WebViewInterface.kt` has the same `exec` (new root
  shell per call, synchronous) and `spawn`.

Inference, not yet observed on the phone: the slowness is mostly the number of
sequential root shells per action, multiplied by the cost of starting each one.

## 2. Root shells per action (desktop preview, instrumented)

Built-in browser, `dev/index.html#engine` with the mock bridge, `ksu.exec` wrapped to
log every command:

| Action | Shells | Sequence |
|---|---|---|
| Refresh (pull or menu) | 5 | status, read, apps, new-apps, then loaded |
| Server button (top right) | 2 + N backups shown (N ≤ 10) | backups, loaded, then one show-backup per backup, each awaited in turn (`app.js:857–877`) |
| Isolate or un-isolate one app | 6 | stage-begin, stage-append, apply, status, restart, force-stop |
| Open an app page | 2 | mounts, appinfo |

With the 30 backups the module keeps, the server sheet starts 12 shells before it
is complete.

## 3. Cost per command (AVD, root via Magisk)

AVD `isola_pixel8_api36_gapis` (Android 16, 257 packages, 4 user apps), via
`docs/evidence/ui-speed-baseline-2026-11-29.sh emulator-5554`. The script runs a copy
of `sirm.sh` with `DATA_DIR` under `/data/local/tmp`, so nothing under `/data/adb` is
written. Times are milliseconds for one `su -c "sh sirm.sh <cmd>"`, three runs.

| Command | Run A (host quiet) | Run B (host load average 126) | Output |
|---|---|---|---|
| `su -c true` ×10 | 54–61 (≈ 6 per shell) | 154–229 (≈ 20 per shell) | — |
| raw `dumpsys package packages` | 23–25 | 109–197 | 979 KB |
| `status` (engine path) | 53–54 | 153–328 | 335 B |
| `read` | 17–18 | 44–130 | 1.7 KB |
| `apps` | 190–193 | 343–690 | 25 KB, 257 rows |
| `new-apps` | 12–13 | 23–38 | — |
| `loaded` (engine path) | 44–50 | 112–135 | 442 B |
| `backups` (empty dir) | — | 43–52 | — |

Run A sum for one refresh (status + read + apps + new-apps + loaded): **≈ 320 ms**,
of which `apps` is 60 %. Inside `apps`, the raw dump takes ≈ 24 ms; the rest is
`awk` parsing ≈ 1 MB of dump text plus two `pm list` calls and `appops`, repeated on
every refresh with no cache (`sirm.sh:259–300`).

## 4. Rendering (desktop preview)

`render()` with the list inflated to 451 rows and 19 rules, Chrome on the Mac:

| Measure | Median | Max |
|---|---|---|
| Full list render, JS only | 3.7 ms | 4.9 ms |
| Full list render plus forced layout | 13.5 ms | 22.4 ms |
| Patch render (list unchanged) | 0.5 ms | 9.8 ms |
| `parseApps` for 450 rows | 0.2 ms | 0.3 ms |

Even at 4–6× slower on a phone this is ≈ 50–130 ms for a full rebuild, paid once per
screen change. Rendering is not the main cost; the shells are.

## 5. What these numbers do not cover

- **KernelSU's shell start cost on the Pixel.** Magisk's `su` on the AVD is not
  `ksud debug su -g` plus libsu's shell setup. Unmeasured.
- **Package count and CPU on the Pixel.** A daily phone has far more user apps than
  the AVD's 4, so the dump and the `awk` pass grow. Unmeasured.
- **The blocked JavaScript thread, observed.** Section 1 is from source; nobody has
  timed a tap during an `exec` on the phone.
- The AVD has no WebUI bridge (Magisk), so the real page was never timed end to end.

The script can close the first two, read-only, on the Pixel, once the owner says go.
After ADR-0001 moved Isola to a native app, this record explains why the WebUI is
slow. ADR-0001's probe P1 measures the native root path instead.

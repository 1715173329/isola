# S5: `sirm.sh loaded` keeps its answer after logcat rotates (host only)

Date: 2026-11-29 · Isola 2.1 task S5 · Storage Isolation backend only; the Isola Engine
path (`BACKEND=engine`) is unchanged. All data below is fictional.

## Problem
On the Storage Isolation backend, `loaded` reads the server's config and "Added package"
lines from `logcat -d`. Once the buffer rotates those lines are gone and `loaded` printed
`CONFIG_LOADED=0`, which reads as "the server has no rules". The server still has them.

## Change
- `module/bin/sirm.sh`:
  - `loaded`, when logcat has the running server's config line, prints the report as
    before plus `LOADED_SOURCE=logcat`, and writes the report to
    `/data/adb/storage_isolation_rule_manager/loaded.cache` (Isola's own data dir, mode
    600 via `umask 077`, temp file + rename). The first two lines key it:
    `PID=<server pid>` and `SHA=<sha256 of configuration.json>`.
  - With no config line for that PID, a cache whose PID and SHA both match is printed
    with `LOADED_SOURCE=cache`.
  - With neither, it prints `CONFIG_LOADED=unknown`, any `SERVER_ERROR=` lines still in
    logcat for that PID, and `LOADED_SOURCE=none`. It no longer prints
    `CONFIG_LOADED=0`, because the old reader treats 0 as "not loaded".
  - `restart` also writes the cache from the lines it captured for the new server
    (no new output keys), so a later `loaded` after rotation still answers.
  - Nothing new is written under `/data/adb/storage-isolation`.
  - `SIRM_TEST_ROOT` (test only, unset on a device) prefixes the `/data/adb` paths.
- `module/webroot/app.js`: `CONFIG_LOADED=unknown` sets the Rules row of the server
  sheet to "Unknown · restart to check". A cache answer looks the same as a fresh one.
- `dev/mock.js`: `#loaded=unknown` (turns into `cache` after Restart, as on a device) and
  `#loaded=cache`.
- `design/DESIGN-DRAFT.md`: the "Not checked" note under "Built differently" now
  describes the cache and the Unknown row.

Old readers keep working: the keys they read (`SERVER_PID`, `CONFIG_LOADED`, `ADDED`,
`OBSERVER`, `SERVER_ERROR`) are unchanged. `LOADED_SOURCE` is new, and `unknown` is a new
value of `CONFIG_LOADED` that is not `1`.

## Known limit
The cache stores what logcat said. If the rule file changed while the server kept
running and `loaded` then ran with the old lines still in logcat, the cache is keyed by
the new SHA and repeats the old lines. `loaded` without the cache would print the same
thing, and `restart` writes a correct entry.

## Host tests: `tests/sirm/run.sh`
Stubs `id`, `pidof`, `logcat` and `sha256sum` on PATH and runs `sirm.sh` from a temp
`SIRM_TEST_ROOT` under dash (`SIRM_SH=` picks another shell). The `pidof` stub never
reports an old server to `restart`, so the test never calls `kill` on a host PID.
`scripts/check.sh` does not run these tests yet; task NA1.a adds them.

```
sirm.sh host tests (shell: /bin/dash)
ok   logcat present writes the cache
ok   logcat rotated, cache hit
ok   PID changed gives unknown
ok   SHA changed gives unknown
ok   lines from an older server only give unknown, no cache
ok   server not running prints only SERVER_PID=
ok   restart writes the cache that loaded reads
59 passed, 0 failed
```

Also passes with `SIRM_SH=/bin/sh` (macOS bash 3.2 in sh mode). mksh is not installed on
the host.

## Desktop mock (built-in browser, `dev/index.html`)
- `#loaded=unknown`: the server sheet's Rules row reads "Unknown · restart to check";
  after Restart server it reads "7/7 loaded".
- `#loaded=cache`: "7/7 loaded". No console errors.

## Not checked
- On a device: the WebUI on the phone, `sirm.sh` under Android's mksh, the real
  server's "Added package" lines in logcat, and mounts in `/proc/<pid>/mountinfo`.
  No Pixel or AVD was used and nothing was written under `/data/adb`.

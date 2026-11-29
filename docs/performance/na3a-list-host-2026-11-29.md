# NA3.a S1 list: host numbers

Date: 2026-11-29 · Branch `claude/na3a-list-bdd0fb` · Host: Apple M4 Pro, OpenJDK 17.0.21.1.
Source: `android/app/src/test/kotlin/io/github/nongfsq/isola/feature/list/ListPerfTest.kt`,
which `./gradlew check` runs and which writes `android/app/build/reports/na3a-perf.txt`.

These numbers come from the host JVM. Device frame times and cold start are NA5's job
(Macrobenchmark on the AVD, then the Pixel with the owner's go).

## Setup

- 500 fictional apps. Every 5th is a system app, every 4th has no storage grant, every 37th
  is disabled, and every 50th is in a shared-UID group. Every 10th has a rule.
- Each timing is the median of 30 runs after 10 warm-up runs.

## Results

| What | p50 | max | Runs where |
| --- | --- | --- | --- |
| Rows plus model, no search (`AppList.rows` + `ListModels.build`) | 938 µs | 1,170 µs | `Dispatchers.Default`, on every input change |
| Model for one search keystroke ("app 4") | 155 µs | 1,283 µs | `Dispatchers.Default` |
| Model with filters on, sorted by update time | 380 µs | 1,162 µs | `Dispatchers.Default` |
| Snapshot decode, 500 apps (35 KB, v2) | 130 µs | 165 µs | IO, before the first frame |
| Label cache decode, 500 labels (18 KB) | 61 µs | 67 µs | IO, in `PackageSource.load` |
| Robolectric: first composition to idle, 500 rows | 502 ms | — | Not a device number: it includes Compose and Robolectric start-up |
| Robolectric: scroll, 20 jumps through the list | 26 ms per jump | — | Not a frame time: no real rendering |

Notes:
- The first build took 2.9 ms. `AppList.sorted` then made one `Collator.compare` call per
  comparison. It now builds one `CollationKey` per row, which cut the build to 0.94 ms.
- Nothing listed here runs on the main thread. The list is a `LazyColumn` keyed by package,
  with a `contentType` per row kind, so only the visible rows compose.
- The cold first paint renders from the cached snapshot (NA2), whose decode time is above.
  The first frame also waits for the filter choices and the known-app set, two small reads
  on IO that run in parallel with the snapshot decode.
- Icons are not measured on the host, because `loadUnbadgedIcon` needs real packages. The
  loader runs four loads in parallel, keeps about 24 MB in memory, and keeps a WebP disk
  cache keyed by package, last update time and pixel size. It prefetches one screen ahead
  of the last visible row.

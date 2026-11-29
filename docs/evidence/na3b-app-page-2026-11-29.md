# NA3.b: app page, shared folders and preview (S2–S4) with inline conflict checks (N6)

Date: 2026-11-29 · Branch: `claude/na3b-app-page-849bd5`, from main `0e9dd54` · Plan:
`docs/plans/native-app-plan.md` NA3.b · Status: **host checks pass; the device timing sitting
is waiting** (it needs the control centre's plan check and the owner's OK to install).

## What was built

| Area | Requirement | Where |
|---|---|---|
| S2 app page: header with the permission label (All files from the app-op), A6 warnings as banners, the isolation card with shared-UID members [A3] and the mount status line [G1], the Access group (Shared folders, Exports, System providers) | A1–A3, A6, F1, G1 | `feature/app/` |
| System providers sheet: Default, Shared, Isolated, selected by fill; engine wording per engine ADR-0008 D2; "not available" on the engine until its `mediastore` record exists (engine P7). With the record, the row shows the filter's real state for an app it should cover ("Isolated · Applies after a reboot", "Filter turned off", …), typed from the P7 branch's CONTROL-API §3a | F1 | `feature/app/AppPageParts.kt`, `:core` `SystemProviders` |
| S3 Choose: quick picks [B1], the tree of real storage from `listDirs` with the B2/B4 states and reasons, crumbs, back goes up a level, custom folders by path (add, rename, remove) | B1–B4 | `feature/folders/` |
| S4 Preview: Real, Private, Mixed tags and the hidden list [B7] | B7 | `:core` `FolderPreview`, `feature/folders/` |
| N6: duplicates, nested folders, folders a template covers, `Android`, invalid paths, an export from a visible folder, a repeated export; a typed path checked as it is typed; **Fix** tidies the redundant folders | E2, N6 | `:core` `FolderConflicts`, `FolderEdits` |
| Root calls `listDirs(path, depth)` and `manageStorageOps(pkgs)`, AIDL version 2 | ADR-0001 interface | `:root` `DirLister`, `AppOpsReader` |

## Host evidence

`./scripts/check.sh`: OK (shellcheck, sirm.sh and packaging host tests, JSON, module.prop,
`./gradlew check` with ktlint, detekt, Android lint, the no-INTERNET check, and the build).

| Suite | Before | After | New |
|---|---:|---:|---|
| `:core` JVM | 92 | 108 | `FolderConflictsTest` (8, N6), `AccessTest` (8: providers byte for byte, private roots, exports, preview, path edits, providers support, the `mediastore` record and its notes) |
| `:root` JVM | 14 | 20 | `StorageOpsTest` (6: `dirs` semantics, depth 2, refusals, links, app-op modes, the `appops` reply) |
| `:app` JVM | 31 | 55 | `AppPageScreenTest` (8) and `FoldersScreenTest` (10), each state in light and dark at 360 dp on Robolectric; `AccessViewModelsTest` (6, against `FakeRoot`) |

- The screen tests draw each state at a required width of 360 dp in the teal scheme, light
  and then dark, on a 360 × 1600 dp Robolectric screen (`ui/access/robolectric.properties`).
  On a device they scroll each node into view first.
- `AccessViewModelsTest` holds the commit (`FakeRoot.commitGate`) and checks that the conflict
  an edit causes is in the state before the write lands (N6 "before any commit").
- No skipped or disabled tests.

## Not covered

- **The device timing test.** `RootTimingTest` now also measures `listDirs` (top, depth 2)
  and `manageStorageOps` (1 and 6 packages). It hasn't run: an emulator-5556 sitting needs
  the control centre's plan check, and the owner's OK to install the app and grant root.
  Waiting.
- **AppOpsManager in the root process** is unverified on a device. If it fails, the CLI
  fallback runs, which costs one process per package.
- The screens on the AVD or the Pixel, TalkBack, font scale 2.0, dynamic colour, and
  reduced motion at runtime.
- **After the merge of main `18fdfea`** (NA3.a, NA3.c, na2w), the wiring is done: the S2
  status line reads NA3.c's `mounts(pkgs)` through `:core` `MountCount` (2.1's rule), the
  Exports row opens S5, and S6's folder pickers use `listDirs`. The combination ran only on
  the host (`check.sh`), not on a device.
- The server's "Added package" lines, and `/proc/<pid>/mountinfo`.

## Choices made while building

- `manageStorageOps` reads the raw mode the platform enforces. That's the uid mode when one
  is set, which Settings sets. `sirm.sh appinfo` reads only the package line, so the two can
  differ (see `docs/architecture/root-service.md`).
- `listDirs` doesn't follow links below the listed folder, as `find` doesn't. A path that
  resolves outside `/data/media/0` reads as missing (hardening beyond the script).
- System providers: an existing override is edited in place, and Default on a file without
  one writes nothing. 2.1 moved the entry to the end and always wrote `package_override`.
  The bytes stay the same when nothing changes.
- The `mediastore` record is typed from engine branch `claude/p7-rust-bf0060`'s CONTROL-API
  §3a (not merged into engine main yet), read with `git show`; the engine repo wasn't edited.
  If its grammar changes before P7 merges, `MediaStoreInfo` follows.
- The S4 preview marks a top-level folder Mixed when a template lists a folder inside it. 2.1
  called that folder hidden.
- The custom-folders group and its sheet are new. They reach folders the tree can't show: one
  that doesn't exist yet, one that was renamed, or a bad entry written elsewhere.

## New copy for the owner's review

All other lines are the 2.1 WebUI's, or the addendum's.

- System providers: "Follow Isola Engine"; "Not available with Isola Engine yet"; the filter
  notes "Applies after a reboot", "Filter couldn't start", "Filter turned off", "Filter stopped
  after crashes", "Media Storage is on the DenyList", "Not applied". From engine
  ADR-0008 D2: "They see only this app's files and allowed folders".
- Custom folders: "Custom folders", "Add folder", "Add folder" / "Rename folder" (sheet
  titles), "Folder in real storage", "<path> removed", "<a> renamed to <b>".
- Path hints: "Already listed.", "Inside <x>, which is already visible.", "Already visible via
  <template>.", "Android stays private.", "Not a folder path.", "Replaces <x>.", "The export
  from <x> will copy nothing."
- Conflicts banner: "A folder rule overlaps" / "<n> folder rules overlap", with one line per
  kind ("<x> is listed twice.", "<x> is inside <y>.", "<x> comes with <template>.", "<x> stays
  private.", "“<x>” isn't a folder path.", "The export from <x> copies nothing: the app sees
  <y>.", "<x> is exported twice."). **Fix**, then "Folder rules tidied".

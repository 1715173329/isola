# Requirements: Isola

Status: **approved**; the 2.0 cut (section 5) shipped in Isola 2.0. Date: 2026-11-28.

Goal: **everything Storage Isolation offers, we offer too; where it is weak or
missing, we do it better.** This document covers user needs and features only.
Layout and visuals come later, in the design draft.

## 1. Who it is for and what they need

The user is a rooted Android power user on Android 17. The official Storage
Isolation app can't list apps on Android 17, so they can't manage rules there.

| # | Need (job to be done) | Today |
|---|---|---|
| N1 | Stop an app from writing junk all over internal storage, and give it a private space instead | Possible only by editing JSON by hand |
| N2 | Let an isolated app still **see** the folders it needs (Pictures for a chat app, Download for a browser) and **not see** everything else | Templates only, in v1.0 |
| N3 | Get an isolated app's useful output (saved photos, downloads) into public folders where other apps and the gallery can find it | Not available |
| N4 | Let one app open files that another isolated app created (for example, a file manager opening WeChat downloads) | Not available |
| N5 | Know whether isolation is really working, and what an app actually did to storage | Only a live mount check |
| N6 | Change rules safely: undo, backups, nothing silently overwritten | v1.0 has backups and a conflict check |
| N7 | Set up a new app quickly with sensible defaults, without understanding mount internals | No defaults or suggestions |
| N8 | Keep the system healthy: server status, restart, logs, and a way to recover | Status and restart only |

## 2. Ground rules

- **C1.** We only edit `/data/adb/storage-isolation/configuration.json` and
  control the Rikka server (restart, read its logs and databases). We don't
  replace or patch the server. Every feature below either maps to a field the
  server already reads, or is a read-only tool built around it.
- **C2.** The file stays fully compatible with the official app. Fields we don't
  touch are written back unchanged. When the official app is fixed, users can
  switch back to it.
- **C3.** Features that need the server's **Enhanced mode** (the Zygisk module)
  are marked **EM**.
- **C4.** No network access and no telemetry. We ship no Rikka code, layouts or
  assets.

## 3. Config schema (read from server v355)

The field names below come from the server's own JSON annotations, so they are
the exact names the server parses. A dot means a nested field, and `[]` means
a list.

| Area | Field | Meaning |
|---|---|---|
| App rule | `packages[].package_name`, `user_id`, `enabled` | Isolation on or paused, per app and per user. A shared UID is written as `shared-<id>`. |
|  | `packages[].mount_dirs.flags` | Bit field: `0` none, `1` templates, `2` custom folders, `3` both |
|  | `packages[].mount_dirs.template_ids[]` | Shared-folder templates |
|  | `packages[].mount_dirs.custom_dirs[]` | Custom shared folders, such as `Pictures/WeiXin` |
|  | `packages[].redirect_target` | Isolated storage location for this app. Unset means use `default_target`. |
| Templates | `mount_dirs_templates[].id`, `title`, `list[]` | The built-in templates are Photos (`DCIM`, `Pictures`), Music and Downloads (`Download`, `Documents`). Users can add their own. |
| Folders from other apps | `simple_mounts[].source_package`, `target_package`, `paths[]`, `title`, `enabled`, `user_id`, `id` | Lets the target app see these folders from the source app's isolated storage |
| Export rules | `observers[].package_name`, `user_id`, `enabled`, `id`, `title` | Rule owner |
|  | `observers[].source` → `target` | Copies new files from a folder in isolated storage to a public folder |
|  | `observers[].mask` | Regular expression filter. Empty means all files. |
|  | `observers[].allow_child`, `allow_temp` | Include subfolders; include `.tmp` and `.temp` files |
|  | `observers[].call_media_scan`, `add_to_downloads` | Add exported files to Media Storage; notify through Downloads |
| Enhanced mode | `enhanced_mode.rename_fix` | Fixes moving files between folders (EM) |
|  | `enhanced_mode.app_interaction_fix` | Handles system providers: blocks reaching hidden folders through Media Storage and Download Manager (EM). *Inferred from the app's strings.* |
|  | `enhanced_mode.package_override[]` (`name`, `user_id`, `app_interaction_fix`) | Per-app override of the setting above |
|  | `enhanced_mode.file_monitor` | Records what apps do to storage in `file_monitor.db` (EM) |
|  | `enhanced_mode.disable_export_notification`, `new_app_notification` | Notification switches |
| Global | `default_target`, `kill_media_storage_on_start`, `media_path`, `misc`, `version` | Defaults and device quirks |

## 4. Feature inventory

The **Official** column lists what Storage Isolation 8.8.1 offers (from its UI
strings). **Ours** gives the priority:

- **P1**: needed for the open-source 2.0 release.
- **P2**: soon after.
- **P3**: nice to have.
- **No**: out of scope, with the reason.

### A. Isolating apps

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| A1 | Turn isolation on or off per app | ✓ | **P1** (done in v1.0) | Works on Android 17. One tap, applied automatically and verified in the server log. |
| A2 | Pause a rule without deleting it | ✓ (enabled flag) | **P1** | |
| A3 | Shared-UID groups (one rule covers several apps) | ✓ | **P1** (done) | Show the group members up front |
| A4 | Multi-user and work profile (`user_id`) | ✓ (Settings → Multi-user) | **P2** | One switch per profile on the same app page |
| A5 | App list filters and sort: system apps, disabled apps, apps without storage permission, verified apps; sort by name, install, update or last access time | ✓ | **P1**: search, system apps, sort. **P2**: the rest. "Verified apps" means scoped-storage apps (decision 5). | Show storage-permission status next to the switch (NONE / RD-ONLY / RW) so users know if isolation even matters |
| A6 | Warnings: app has no storage permission, critical system app, Magisk DenyList | ✓ | **P1** | Shown inline, one line each, not as dialogs |
| A7 | Apply the same settings to many apps at once ("Apply to…") | ✓ | **P2** | Multi-select in the list, then apply a template or a whole rule |

### B. Which folders an app can see ("can see / can't see")

The model is an allow list. An isolated app sees its own private space plus
the folders it is allowed to see. Everything else in real storage is hidden
from it.

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| B1 | Shared-folder templates (Photos, Music, Downloads) | ✓ | **P1** (done) | |
| B2 | **Custom folders** (any folder, such as `Pictures/WeiXin` or `Books`) | ✓ (`custom_dirs`) | **P1** | A **folder tree of real storage** with a *Visible / Hidden* toggle on each folder. You see both lists side by side, instead of a picker plus a text list. |
| B3 | Combine templates and custom folders | ✓ (flags 3) | **P1** | |
| B4 | Nested-folder conflicts (`a` and `a/b` can't both be listed; the root and first-level `Android` are blocked) | ✓, with long warning dialogs | **P1** | Prevent invalid picks in the tree itself (greyed out, with a one-line reason) rather than warning after the fact |
| B5 | Create and edit your own templates; apply a template to many apps | ✓ | **P2** | Show how many apps use each template; editing a template updates them all |
| B6 | Default folders for newly isolated apps | ✓ (Settings → Behavior) | **P2** | |
| B7 | **Perspective preview**: "what this app sees" | ✓ (gallery as this app) | **P1** (folder level), **P3** (photos) | Two columns, *Real storage* and *This app sees*, so a hidden folder is obvious |

### C. Where the private space lives

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| C1 | Per-app isolated storage location: *Follow default*, data folder `Android/data/<pkg>/sdcard`, or cache folder `…/cache/sdcard`. The Android Q sandbox option is not offered on Android 11+. | ✓ (`redirect_target`) | **P2** | Explain the trade-off in one line each. For example, the cache folder is wiped when you clear cache. |
| C2 | Global default location | ✓ (`default_target`) | **P2** | |
| C3 | Browse an app's isolated storage (with sort and refresh); *Folder analysis* lists every folder's size and share of the total | ✓ | **P2** | Combine the two: one tree with sizes. The list row shows "N folders isolated", as the official app does. |
| C4 | Move existing junk into the app's private space ("File transfer") | ✓ | **P3** | Preview what will move, with undo |

### D. Getting files out: export rules (`observers`)

These rules restore features such as "save to album" that break once an app is
isolated.

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| D1 | Export rule: a source folder in isolated storage goes to a public target folder | ✓ | **P1** | Suggest rules from what the app actually created. Example: "WeChat saved 23 images to `Pictures/WeiXin` inside its private space. Export them to `Pictures/WeiXin`?" |
| D2 | Filter: regular expression, plus image-only and extension presets | ✓ on Android ≤ 10 only. On 11+ the official form hides it: "partial export isn't possible from Android 11". | **No** on Android 11+. Keep any existing values unchanged when writing. | |
| D3 | Options: include subfolders, include temp files, add to Media Storage, notify | ✓ on Android ≤ 10 only (same reason as D2) | **No** on Android 11+. Keep existing values. | The 11+ form is just *description, source folder in isolated storage, target folder in real storage*, so ours can be a two-folder picker. |
| D4 | Turn export notifications off globally | ✓ | **P2** | |

### E. Sharing between apps (`simple_mounts`)

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| E1 | "Folders from other apps": let app B see chosen folders from app A's isolated storage | ✓ | **P2** | Ask from the user's side: "Let **Solid Explorer** open **WeChat** downloads" |
| E2 | Conflict checks: the same path used twice, or an export source that is also shared | ✓ | **P2** | Shown inline |

### F. Enhanced-mode protections

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| F1 | Handle system providers, globally and per app (`app_interaction_fix`, `package_override`) | ✓ | **P1** | Per app, phrased as "Also block access through Media Storage and Download Manager" |
| F2 | Rename fix | ✓ | **P2** (global setting) | |
| F3 | File monitor on or off | ✓ | **P2** | |
| F4 | Notify when a new app is installed | ✓ (`new_app_notification`) | **P2** (the server sends the notification) | |
| F5 | Kill Media Storage on start; custom media path | ✓ | **P3** (Advanced) | |
| F6 | Block system remount, early start, guaranteed preemptive action | ✓, shown as "cannot be disabled" (always on) | **No**: these are always on, so there is nothing to set. Show them as status only. | |

### G. Seeing what happened

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| G1 | **Live check**: is the app isolated right now | ✗ | **P1** (done in v1.0) | New: proof from `/proc/<pid>/mountinfo` |
| G2 | File history per app: app, result (succeeded, blocked, redirected, failed), time, operation and path. It **cannot record apps that are already isolated**, so it helps you decide *before* isolating. | ✓ (`file_monitor.db`) | **P2** | A timeline with *blocked* and *redirected* highlighted. Each entry offers a one-tap fix ("share this folder" or "export this") |
| G3 | Non-user files the app tried to create | ✓ | **P2** | Combined into G2 |
| G4 | Logs: core-service log, logcat, export of function logs | ✓ | **P2** | One "Copy diagnostics" button for bug reports |

### H. Keeping it safe and recoverable

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| H1 | Backup and restore of the configuration | ✓ (through the Files app) | **P1** (done: automatic before every write, keeps the newest 30) | Automatic versions with a **diff** ("+ Quark, − bilibili Photos") and one-tap restore |
| H2 | Undo the last change | ✗ | **P1** | New |
| H3 | Never overwrite changes made elsewhere | ✗ | **P1** (done: SHA check) | New |
| H4 | Share configuration (NFC, clipboard) | ✓ | **P3**: export or import one app's rule as JSON | |
| H5 | Reset configuration | ✓ | **P3** (with backup) | |

### I. Service and status

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| I1 | Server status, start, stop, restart | ✓ | **P1** (status and restart done) | Restarts are verified against the "Added package" lines in the server log |
| I2 | Working mode: Limited or Enhanced; module version and update hints | ✓ | **P1** (display only) | |
| I3 | Device quirk notices (MIUI, Flyme, Huawei, Samsung) | ✓ | **No**: only Pixel-class devices are tested | |

### J. Help and suggestions

| ID | Feature | Official | Ours | Better-than idea |
|---|---|---|---|---|
| J1 | Online community rules. A card on the app page gives a recommendation with a reason (for example, "Recommended: saves cache, logs and tracking tags to shared storage"), plus hints under each section and import of shared-folder and export rules. | ✓ (network) | **P3**, opt-in | Offline first: suggestions come from the app's isolated storage (C3) and, for apps not yet isolated, from G2, so nothing is sent over the network |
| J2 | Tips for beginners, help pages | ✓ (long text) | **P1**: short contextual hints only | Hints that disappear once the user has done the thing |

### Out of scope

The following are left out:

- purchase, trial and licence screens (the user still needs a valid Storage
  Isolation licence);
- submitting rules to GitHub;
- NFC Beam;
- analytics;
- in-app translation;
- the "Share helper" and Direct Share integration.

## 4b. Walkthrough of the official app (Android 15, app 8.8.1)

I looked through every screen without changing anything. These details go
beyond the strings and change how we design.

**App list**
- Each row shows "Enabled, N folders isolated": a count of the app's
  top-level folders inside isolated storage.
- Work-profile copies appear as separate rows, such as "WeChat - User 999".
- There are filter chips (*Show disabled apps*, *Hide apps without storage
  permission*), a filter menu, and View options (sort).

**App rule page, top to bottom**
1. **Header**: icon, name, package, version, and an **API level + permission
   badge** (for example "API 30 / RW"). Tapping the badge explains what that
   permission allows on this Android version.
2. **Enable storage isolation**: a big switch card.
3. **Online rule card**: a recommendation and its reason.
4. **Accessible folders**: a summary such as "DCIM, Pictures". It opens:
   - the three template cards (Photos, Music, Downloads), each with a
     checkbox and its folder list;
   - a **Custom (this app only)** card. This opens a **tree of real
     shared storage**: a checkbox per folder, a chevron to drill into
     subfolders, translated subtitles for standard folders (Alarms → 闹钟音),
     `Android` greyed out with a reason, and a bottom bar with "N folders
     selected" and OK.
5. **Access other apps' folders**: a list of rules plus *Create new rule*. A
   rule has three fields: **Source** (who creates the files), **Target** (who
   uses them, prefilled with this app), and **Shared folders** (picked from
   the tree). You can also import from online rules.
6. **Export isolated files & redirect system providers**: a rule count. The
   form has only **description, source path (in isolated storage) and target
   path (in real storage)**. You can also import from online rules.
7. **Handle system providers**: a per-app switch, which overrides the global
   setting.
8. **Isolated storage location**: *Follow default (data folder)*, data
   folder, or cache folder, each with two-line pros and cons.
9. Tools:
   - **View gallery as this app**: albums with photo counts, and albums the
     app can't access are marked;
   - **View isolated storage**: a file browser with sort and refresh;
   - **View file history**: empty for isolated apps;
   - **Folder analysis**: size and percentage per folder.

**Settings**
- **Behavior**: multi-user support, accessible-folder templates (each shows
  "used by N apps"), default isolated storage location, real internal storage
  path, and "Compatibility option 1".
- **Enhanced mode**: new-app notification, file monitor, handle system
  providers ("export rules are then used as redirect rules"), and disable
  export notifications. Early start, block remount and guaranteed preemption
  are always on.
- **UI**: language and theme. **Online rules**: on or off. **Startup**:
  delay boot. **More**: integration and privacy.

**Main screen**
- Status card ("Running, handled 4,268 times, 45,616 in total"), working
  mode (Enhanced v29.0.1, Zygisk), app rules (16 isolated), file monitor,
  settings, backup and restore, help, purchases.

**What this changes for us**
- The app page is the heart of the product. It needs seven sections, not two.
  Our version should keep **one scrolling page**, with each advanced section
  folded into a single summary row ("Can see: Photos + 2 folders",
  "Exports: none", "Location: default"). That keeps the simple case simple.
- Export rules on Android 11+ are only a pair of folders, so they're cheap
  to do well: a *from* folder picked in isolated storage and a *to* folder
  picked in real storage.
- The custom-folder tree is the official app's best control. Ours should do
  at least as much, and also show the **effective result** (everything the
  app will see) in one place.

## 4c. Android 17 shim (next release, ADR-0004)

Owner, 2026-11-30: "做垫片，停其余". The next release makes Storage Isolation's own app work on
Android 17. Its features (A–J above) come from SI's app again. Isola's WebUI stays as a frozen
second editor.

| ID | Need | Acceptance |
|---|---|---|
| K1 | SI's app lists the installed apps on Android 17 | With SI's module on, SI's list and home count fill on the Pixel 7. Check: runtime |
| K2 | Isolating an app from SI's app works | One fictional app isolated from SI's app; the probe's `mountinfo` shows the redirect. Check: runtime |
| K3 | It never breaks the phone | Any error passes the transaction through. Two system_server starts in one boot, or an unsettled boot, turn the shim off and nothing else. A full reboot shows no system_server crash. Check: host tests plus runtime |
| K4 | It touches nothing else | Only `activity` `0x5F5F5352`, action 7, from uid 0 is answered; every other code and action passes through. It loads in system_server only. Check: host tests |
| K5 | It stays out of the way | Idle below SDK 37, without SI's app, or when SI no longer asks. Each answer under 100 ms on the Pixel 7. Check: runtime |
| K6 | Install and removal are plain | The installer warns (never aborts) on: no arm64, no Zygisk, no SI app, SDK below 37. It never changes `/data/adb/modules`'s permissions. Removing the module removes the shim at the next reboot and leaves the rule file, backups and settings. Check: AVD plus runtime |
| K7 | The user can tell what it's doing | The module description reads active, idle (with the reason), or off by the breaker. Check: runtime |

Out of scope for this release: the 3.0 app (not shipped), new WebUI features, Isola Engine,
option A (SI's module off), and other ABIs.

## 5. Release cut

- **2.0 (open-source release)** covers all P1 features:
  - Rules: A1–A3, A5 (basic filters and sort), A6.
  - Folder access: B1–B4, B7 (folder level).
  - Exports: D1 (on Android 11+ an export rule is just a source and a target
    folder; D2 and D3 don't apply there).
  - Protections and checks: F1, G1.
  - Safety and service: H1–H3, I1, I2, J2.
- **2.x** covers all P2 features: multi-user, templates, storage location, file
  history, sharing between apps, global enhanced-mode settings and logs.
- **Later**: P3 features.
- **Next release (2.2.0 proposed): the Android 17 shim**, K1–K7 (section 4c). No APK in the zip.

## 6. Acceptance per feature group

- Every config-backed feature round-trips: after writing, the official app's
  own parser (the server) logs the rule. For example, `Added package …
  mount=MountDirsConfig{type=TEMPLATES | CUSTOM …}` for B3, and an
  observer-loaded line for D1. Check: runtime, on a device.
- B2 and B4: you can't pick an invalid folder; a nested pick is disabled with a
  reason. Check: prototype and runtime.
- D1: after an export rule is set up, a file saved by an isolated app shows up
  in the public target folder and in the gallery. Check: runtime.
- H2: Undo restores the previous file byte for byte. Check: automated (SHA
  comparison).

## 7. Decisions

1. D1 auto-suggestions are not in 2.0. The export form lists the app's private
   folders instead; suggestions can come later from a scan.
2. A4 multi-user stays in 2.x.
3. F6 needs no settings: the official app shows these protections as always on.
4. Licence: MIT.
5. A5 "verified apps" (owner, 2026-11-29): Isola reads it as **scoped-storage apps**.
   These are apps that target API 30 or later and don't hold All-files access. Android
   itself keeps them from scattering files across shared storage. Isola works this out
   offline from PackageManager data (`ListModels.scoped` in the native app).
   - This replaces Storage Isolation's meaning, which comes from its online rules. That
     meaning needs the network (C4).
   - The filter menu shows these apps by default. Its *Scoped-storage apps* switch hides
     them.

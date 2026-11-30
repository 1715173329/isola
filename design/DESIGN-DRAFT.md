# Isola 2.0 — design

Status: **approved and built** in Isola 2.0 (`module/webroot/`). Differences from the draft are noted below.

- Built from: [`docs/REQUIREMENTS.md`](../docs/REQUIREMENTS.md). The IDs in brackets, such as [B2], are its feature IDs.
- Canvas: an interactive prototype with screens, states, dark mode and logo options. Its source files are in `design/artifact/`.
- Superseded: the v1 redesign draft `design/prototype.html`. It is kept only locally and is git-ignored, because it contains a real app list.

## The promise

You can isolate an app in seconds and decide exactly what it can see.

1. Find the app and flip its switch.
2. If you need to, open the app and choose which real folders it can see. You can also choose which of its own files get copied back out.

The rules apply by themselves. There is no Save button and no dialog. You can undo every change, and every change is checked against the server log.

## What changed since the first draft

The first draft only covered isolation plus three template tiles. The requirements and the walkthrough of the official app showed that the app page needs seven sections. Here is how this draft handles that while staying simple:

- **One scrolling app page, not tabs.** The simple case stays one switch. Each advanced area is a single summary row that opens its own screen:
  - "Shared folders: Photos + Books"
  - "Exports: 1 · Download/WeiXin"
  - "System providers: Default", which opens a three-option sheet
- **Shared folders becomes a folder tree of real storage [B2–B4].** The template tiles stay at the top as quick picks. Invalid picks can't be made in the first place:
  - a folder that's already covered shows why, in one line;
  - picking a parent replaces its children, and the change is announced.
- **Preview [B7].** The same screen has a second view: the top of storage *as the app sees it*. Each entry is tagged *Real*, *Private* or *Mixed*, with a count of the real folders hidden from it. The official app has nothing like this at folder level.
- **Exports [D1] are two folders.** You pick *From*, a folder in the app's private storage, and *To*, a folder in real storage. A suggestion card offers the export the app's own files point to; whether that ships is an open question below. If the target is a folder the app can already see, the form says the export isn't needed.
- **Inline warnings [A6]:**
  - no storage permission;
  - critical system app;
  - on the Zygisk DenyList.

  Each is one line on the row and one card on the app page, never a dialog.
- **Server sheet [I1, I2, H1]:**
  - status;
  - working mode and versions;
  - "16 of 16 rules loaded", checked in the log;
  - restart;
  - the always-on protections, as status only [F6];
  - two settings;
  - backups that show what each one changed ("+ Quark Cloud Drive").

## Structure

| ID | Screen | Contents |
|---|---|---|
| S1 | List | Large title, a server icon (opens S7), search with a filter menu (system apps, sort) [A5], and the *Isolated* and *Apps* groups. Isolated rows show "Sees Photos + Books · 1 export". |
| S2 | App page | Header (icon, name, package, permission chip "Read & write · API 35"), warnings, the isolation card (title, switch, one status line [G1], shared-UID members [A3]), then *Access*: Shared folders, Exports, System providers [F1]. Each access row is one line plus its current value; System providers opens a sheet with Default, Shared and Isolated. |
| S3 | Shared folders · Choose | Quick picks (Photos, Music, Downloads) [B1]; a picked tile is filled, with no check mark, then the folder tree with breadcrumbs. Tapping a row shows or hides that folder; the chevron opens its subfolders. |
| S4 | Shared folders · Preview | What the app sees at the top of its storage, with Real, Private and Mixed tags, and the hidden count [B7] |
| S5 | Exports | What exports are for, in one line; a suggestion card; the rules with switches; *New export* opens S6 |
| S6 | Export editor (sheet) | From (private) and To (real) pickers, a hint about folders the app already sees, and Save |
| S7 | Server (sheet) | See above |
| S8 | Full-screen states | Storage Isolation missing |

Space is left for 2.x rows without a redesign. Each joins the Access group on S2 as one more summary row:

- Location [C1];
- Folders from other apps [E1];
- File history [G2];
- Folder analysis [C3].

## Rules for every control

- **Isolation switch.** This is our own control.
  - Off: a small grey knob.
  - On: the track fills with teal, and the knob grows and carries a shield.

  It's used in the list and on the app page. There is no separate Pause [A2]: turning the switch off keeps the app's folders and exports, and turning it back on restores them.
- **Folder rows.** The whole row is the target. The leading icon is the state: a filled eye, a crossed-out eye or a lock. A chevron appears at the right edge only when the folder has subfolders. Plain visible and hidden folders have no subtitle; the icon says it. A subtitle appears only when the state needs a reason:
  - *Visible via Photos*
  - *Visible with Pictures*
  - *WeiXin inside is visible*
  - *Always private*

  Tapping a locked row explains how to change it, in a snackbar.
- **Copy.** One line per element at most. Status, not explanation: the isolation card shows only the title, the switch and one status line ("Active in 3 processes"), with no icon.
- **Alignment.** Page gutter 16 px; text inside cards also starts 16 px in, and group labels line up with it.
- **Lists.** Each group is one rounded card; rows inside are separated by spacing only. No divider lines, gaps or dashes.
- **Selection.** A selected tile or chip is shown by its fill alone; no extra check mark.
- **Names.** Screen titles name the thing, not a phrase with the app name ("Shared folders", not "Can see · WeChat"); the back arrow already carries the app.
- **Equal widths.** Tags (Real, Private, Mixed) have one fixed width. Paired actions (Cancel and Save) are equal-width buttons.
- **Frozen order.** A row you just changed stays where it is. The list re-sorts when you go back to it or clear the search. Search results are one flat list with a live count.
- **Status pill.** Hidden when all is well; there is no idle "Running" label. It appears only while something needs attention: *Loading*, *Applying*, *Applied* (briefly), *Stopped* or *Not applied*. On the list it takes the server icon's place.
- **Feedback.** Every change shows a snackbar with **Undo** for 10 s (the native app; 2.1's WebUI keeps its 4 s toast). The pill shows *Applying*, then *Applied*, then hides. If the apply fails, the pill turns red with *Not applied*, and the snackbar says why and offers **Retry**. Your edits are kept.

## States

| State | What you see |
|---|---|
| Loading | Skeleton rows; the pill shows *Loading* |
| First run | A hint card in place of the Isolated group |
| Applying | The pill spins, and a snackbar offers Undo |
| Server stopped | An amber pill, plus a card: "Your rules are saved and take effect when it starts", with **Start server** |
| Changed elsewhere | A card: "Rules were changed outside this page. Nothing was overwritten." with **Reload** [H3] |
| Apply failed | A red pill and the reason, with **Retry** |
| Storage Isolation missing | A full screen with the mark, a one-line explanation and **Check again** |
| Rule for an uninstalled app | A grey row saying *Not installed · rule kept*. Its switch removes the rule. |

## Motion

The motion is short and never blocks the next tap. It is turned off under reduced motion.

| Element | Motion |
|---|---|
| Isolation switch | The knob slides and grows in 180 ms with a small overshoot, the shield fades in and the track colour fades |
| Screens | A new screen enters with a 220 ms fade and a 16 px slide |
| Sheets | Slide up in 280 ms (emphasised decelerate); drag down to close (module build) |
| Snackbar | Rises 16 px and fades in, in 200 ms |
| Pill | The dot becomes a spinner while applying; the colour fades to the result |
| Press | Rows scale to 0.98 while pressed |
| Skeleton | A slow shimmer; static under reduced motion |

## Look

- **Colour:** a teal accent, used only for state. Neutrals are tinted slightly teal.
- **Theme:** light and dark follow the system.
- **Type:** Roboto Flex in the design. The module ships no fonts and uses the system stack: Google Sans or Roboto on the Pixel.
- **Shapes:** large rounded shapes: 28 px cards, 24 px groups and 20 px tiles.
- **Icons:** our own simple line icons. App icons come from the KernelSU manager; the design uses letter tiles.
- **Size:** built for widths from 360 to 480 px, and respects safe areas.

## Logo (choose one)

- **A · Room:** a solid square inside an outlined one — an app with its own room in shared storage.
- **B · Folder shield:** a folder with a shield cut into it. It's literal and readable at 24 px.
- **C · Frame:** one dot held by four corner brackets.

## Decisions

1. **D1 suggestions:** not in 2.0. The export form lists the app's private folders instead.
2. **Multi-user [A4]:** 2.x.
3. **Licence:** MIT.
4. **Logo:** A · Room (`docs/images/logo.svg`).
5. **Release name:** Isola. The module id stays `storage_isolation_rule_manager`, so 1.x updates in place.
6. **UI language:** English only in 2.0.
7. **Restarting running apps after a change:** on by default; a switch in the server sheet turns it off.

## Built differently from the draft

- The DenyList warning [A6] isn't shown: KernelSU has no reliable way to detect it.
- The server's log lines rotate out of the logcat buffer quickly. Isola caches the last count it read for the running server and rule file; with neither log nor cache (after a reboot, or after the file changed) the *Rules* row says "Unknown · restart to check".
- Exporting a file needs the isolated app to save it; files written by root aren't exported.

## With Isola Engine (2.x)

When Isola Engine is installed, the backend is the engine's daemon `isolad`, not Storage Isolation's server. The screens stay the same; S7 and the stopped state change:

- **S7 is titled "Engine".** Its rows are *Engine* (`v0.1.0 · PID 658`, *not running*, *refused* or *unsupported API n*), *Host* (`Magisk · built-in Zygisk`) and *Rules* ("2/3 loaded · 1 not installed", meaning active out of enabled rules). The button is **Reload rules**, or **Start engine** when isolad is down. Protections read "Isolated at launch · Remount repair · Locked until unlock".
- **One amber hint line** when needed: Storage Isolation is still active (refused), Storage Isolation's own server is also running, the engine has stepped aside (standby), no Zygisk, or Magisk's DenyList is on.
- **Stopped:** "Engine stopped · Isolation applies. Exports are paused." with **Start**. The engine isolates at app start without isolad, so changes still restart the affected apps.
- **Refused / unsupported:** "Engine refused to start · Storage Isolation is still active." or "Engine version not supported · Update Isola.", each with **Details**, which opens S7.
- **Both running** (owner, 2026-11-30: "加警告"): the engine isolates and Storage Isolation's own server runs too. S1 shows "Storage Isolation is also running · Both apply rules when an app starts. Use one." with **Details**; S7's hint says the same. Isola stops neither.
- **Standby** (engine P8): isolad stays up but steps aside while Storage Isolation's server runs, until the next reboot. S1 shows an info banner, "Storage Isolation is running · Isola Engine has stepped aside until the next reboot. New apps start with normal storage.", with **Details**. S7 reads *standing by*; its hint says how to get the engine back (turn off Storage Isolation's root in the root manager or uninstall it, then reboot). **Reload rules** still works.
- **Applied** needs every enabled rule to be active. A rule for an app that isn't installed is fine. A rule the engine can't apply (another user, DenyList, shadowed, invalid) turns the pill red with the reason.

## Acceptance for the build

- A1: From a cold start, you can isolate a named app in ≤ 3 taps plus typing, with no dialog. Check: human, on the Pixel.
- A2: The pill reaches *Applied* only after the server logs "Added package" for every rule. Check: runtime, through logcat.
- A3: An invalid folder pick can't be made: a nested or covered folder explains itself, and picking a parent replaces its children. The written `custom_dirs` never holds both `a` and `a/b`. Check: automated plus runtime.
- A4: An export rule round-trips. A file the isolated app saves in *From* appears in *To* and in the gallery. Check: runtime.
- A5: Undo restores the previous file byte for byte. Check: automated (SHA).
- A6: Every state in the table reads correctly in light and dark at 360 px. Check: screenshots.
- A7: With reduced motion on, nothing moves through space. Check: runtime.

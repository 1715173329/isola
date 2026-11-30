# Isola 3.0 — native design addendum

Status: **accepted** 2026-11-29. The owner signed off on every default in section L.
Date: 2026-11-29. Task: NA1.b in [`docs/plans/native-app-plan.md`](../docs/plans/native-app-plan.md).
Lens: design. Decision gate: **passed**, except the owner questions in section L. None of
them changes the screen structure or the NA2 slice.

- **Builds on:** [`DESIGN-DRAFT.md`](DESIGN-DRAFT.md). The draft is still the source for
  screens S1–S8, states, copy and control rules. This addendum says how each one is built
  in Jetpack Compose with Material 3. Where they differ, the difference is listed in
  section B, with its reason.
- **Stack:** [ADR-0001](../docs/architecture/ADR-0001-ui-stack.md): Compose, Material 3,
  a single activity, minSdk 30, no `INTERNET`.
- **Feature IDs** in brackets, such as [A1], are from
  [`docs/REQUIREMENTS.md`](../docs/REQUIREMENTS.md).
- **Files next to this one:**
  - [`native/teal_scheme.py`](native/teal_scheme.py) generates the fallback scheme and its
    contrast checks. It uses the standard library only.
  - [`native/teal-scheme.json`](native/teal-scheme.json) holds the generated palettes,
    roles and contrast results. NA2 builds the theme from it.
  - [`native/scheme-preview.html`](native/scheme-preview.html) is a static 360 px preview
    of the fallback scheme in light and dark, with fictional apps. It isn't a screenshot
    of the app.

## A. What stays the same

These contracts carry over from the draft unchanged. Native code must not break them.

- The promise: find the app, flip its switch. There's no Save button and no dialog, and
  every change offers Undo.
- No divider lines. Each group is one rounded container, and the rows inside it are
  separated by spacing only. That includes `HorizontalDivider`, `ListItem` dividers,
  borders between segments, and tab underlines.
- One line per element at most. Status, not explanation.
- Even buttons. Paired actions are equal-width, and tags have one fixed width.
- A selection is shown by its fill alone, with no check mark. That applies to tiles,
  the system-providers options and the filter sort options.
- Frozen order: a row you just changed stays where it is.
- The status pill is hidden when all is well.
- Screen titles name the thing ("Shared folders"), never the app.
- Copy is English only. Every string in the draft and the 2.1 WebUI is reused as is.
  Nothing comes from Rikka's app.

## B. Decisions

### Owner decision (recorded)

- **B1. Colour: dynamic colour (Material You), with a fixed teal scheme as the fallback.**
  - Dynamic colour applies on Android 12 and later (API 31+). It uses
    `dynamicLightColorScheme` and `dynamicDarkColorScheme`.
  - The teal scheme in section C applies on Android 11 (API 30, the minSdk).
  - The isolation state uses `primary` in both cases, so on the Pixel it takes the
    wallpaper's accent.
  - The amber *caution* role stays fixed in both cases (C4).

### Proposed here (the owner can overturn any of them; section L lists the ones that need an answer)

| ID | Decision | Why | Rejected |
|---|---|---|---|
| B2 | The isolation switch is a custom composable, `IsolationSwitch`, with the draft's geometry and the colour roles of the Material 3 `Switch` | The draft's knob that grows and carries a shield is our own control (ADR-0001). The M3 `Switch` is 52 × 32 and has no large size | M3 `Switch` with a shield icon in the thumb: close, but it has no 64 × 38 size and adds an outline border to the track |
| B3 | Plain on/off settings (exports, server settings) use the stock M3 `Switch`, without its border | It's the platform control, and those settings don't need the shield | A second custom switch |
| B4 | Press feedback on rows is the Material ripple, not the draft's 0.98 scale | The ripple is the Android idiom for a pressed row. Scaling a full-width row inside a clipped group pulls its edges away from the card | Scale plus ripple: two kinds of feedback for one press |
| B5 | Banners are our own composable, `IsolaBanner` | Compose Material 3 has no banner component | `Card` with buttons: wrong semantics and spacing |
| B6 | The Undo snackbar stays 10 s (owner, 2026-11-30, after the Pixel 7 sitting: 5 s was too short), through a custom host that wraps the M3 `Snackbar` | M3's short duration is 4 s, and its host can't follow our reduced-motion rule | `SnackbarDuration.Short` |
| B7 | Choose / Preview on S3–S4 uses pill tabs, our own `PillTabs` | M3 `SegmentedButton` draws borders between segments and shows a check mark; `TabRow` draws an underline. Both break section A | — |
| B8 | Group cards use a per-theme surface mapping (section C3), not one Material role | It keeps the approved look: white groups on a light page, lighter groups on a dark page | `surfaceContainerLow` everywhere: in dark mode the groups would be darker than the page |
| B9 | System font (`FontFamily.Default`, Roboto). No bundled fonts | The draft says the module ships no fonts. It keeps the APK small and the type native | Bundling Roboto Flex |
| B10 | Icons are our own line icons, ported from the WebUI's SVG paths to `ImageVector` (24 dp grid, 2 dp round stroke) | They're our own and already MIT. It avoids the large icons-extended artifact | Material Symbols |
| B11 | A toggle made while the cached snapshot is showing flips at once and commits after the live read. If the live rule for that app differs from the snapshot, the flip is reverted and the *Changed elsewhere* banner shows | It keeps "tap to feedback within one frame" (ADR-0001) without writing over unseen changes. The commit is checked against the live SHA anyway | Disabling switches until live data arrives: a grey-to-active flash on every launch |

## C. Colour

### C1. How colour is chosen

| Where | Scheme |
|---|---|
| Android 12+ (API 31+) | `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)`, plus Isola's caution roles |
| Android 11 (API 30) | The teal scheme below |
| Light or dark | Follows the system (`isSystemInDarkTheme()`). There's no in-app setting |

Colour is used only for state, as in the draft. Isolated means `primary`; caution means
amber; failure means `error`. Everything else is neutral.

### C2. The teal tonal palette (fallback)

Tone is CIELAB L\*, which is the same as HCT tone. The primary palette keeps the
approved 2.x tokens exactly at tones 10, 20, 30, 40, 80 and 90. The other tones are
filled in at hue 196°, with chroma tapering at both ends so nothing leaves sRGB. The
neutrals are tinted slightly teal (hue 176°, chroma ≤ 3), as the draft asks.

| Tone | Primary | Secondary | Tertiary | Neutral | Neutral variant |
|---:|---|---|---|---|---|
| 0 | `#000000` | `#000000` | `#000000` | `#000000` | `#000000` |
| 4 | `#001110` | `#08100F` | `#060F16` | `#0C0F0E` | `#0A0F0E` |
| 6 | `#001716` | `#0C1515` | `#09151D` | `#101413` | `#0E1513` |
| 10 | `#002020` | `#111E1E` | `#081D2B` | `#171D1B` | `#141D1B` |
| 12 | `#002424` | `#142222` | `#0C2230` | `#1B211F` | `#18221F` |
| 17 | `#013030` | `#1E2D2C` | `#152C3C` | `#252B2A` | `#212C29` |
| 20 | `#003736` | `#243333` | `#1B3344` | `#2C3230` | `#283330` |
| 22 | `#003C3B` | `#283837` | `#1F3749` | `#303634` | `#2C3734` |
| 24 | `#004140` | `#2C3C3C` | `#223C4E` | `#343A39` | `#303C38` |
| 30 | `#00504F` | `#384A4A` | `#2E4A5E` | `#424846` | `#3D4946` |
| 40 | `#00696B` | `#4E6262` | `#42627A` | `#59605E` | `#54615D` |
| 50 | `#2D8382` | `#667B7A` | `#5D7A93` | `#727877` | `#6D7A76` |
| 60 | `#499D9D` | `#7F9594` | `#7894AC` | `#8C9290` | `#869390` |
| 70 | `#65B9B8` | `#9AAFAF` | `#94AEC6` | `#A6ADAB` | `#A1AEAA` |
| 80 | `#80D5D3` | `#B4CBCA` | `#B0CAE1` | `#C1C8C6` | `#BCC9C5` |
| 87 | `#9DE7E6` | `#C8DFDE` | `#C4DDF4` | `#D5DBD9` | `#D0DDD9` |
| 90 | `#B5EDEA` | `#D0E7E6` | `#CDE5FC` | `#DDE4E2` | `#D8E5E1` |
| 92 | `#C2F1F0` | `#D8ECEB` | `#D7EBFD` | `#E4E9E8` | `#DFEBE7` |
| 94 | `#CFF5F4` | `#E0F1F1` | `#E1F0FE` | `#EAEFED` | `#E6F0ED` |
| 95 | `#D7F7F6` | `#E4F4F3` | `#E6F2FE` | `#EDF2F0` | `#EAF3F0` |
| 96 | `#DFF9F8` | `#E8F6F6` | `#EBF5FF` | `#F0F4F3` | `#EDF5F3` |
| 98 | `#EEFCFC` | `#F2FBFB` | `#F5FAFF` | `#F7FAF9` | `#F5FBF9` |
| 99 | `#F6FEFD` | `#F8FDFD` | `#FAFCFF` | `#FAFDFC` | `#F8FDFC` |
| 100 | `#FFFFFF` | `#FFFFFF` | `#FFFFFF` | `#FFFFFF` | `#FFFFFF` |

- Error uses the Material 3 baseline palette unchanged: 10 `#410E0B`, 20 `#601410`,
  30 `#8C1D18`, 40 `#B3261E`, 80 `#F2B8B5`, 90 `#F9DEDC`.
- Tertiary (a quiet blue, hue 256°) exists only because a `ColorScheme` needs it.
  Isola uses no tertiary role.

### C3. Roles, light and dark

The tone for each role is the standard Material 3 mapping. The last four rows are Isola's
semantic layer: names that the screens use, each pointing at a Material role. They
resolve the same way under dynamic colour.

| Role | Light | Dark | Used for |
|---|---|---|---|
| `primary` | `#00696B` | `#80D5D3` | Isolation on: switch track, *Real* tag, text buttons, crumbs |
| `onPrimary` | `#FFFFFF` | `#003736` | Switch knob when on, text on filled buttons |
| `primaryContainer` | `#B5EDEA` | `#00504F` | Isolation card when on, picked tiles, *Mixed* tag, *Applied* pill |
| `onPrimaryContainer` | `#002020` | `#B5EDEA` | Text and icons on the above |
| `inversePrimary` | `#80D5D3` | `#00696B` | Snackbar action (**Undo**, **Retry**) |
| `secondary` / `onSecondary` | `#4E6262` / `#FFFFFF` | `#B4CBCA` / `#243333` | Not used |
| `secondaryContainer` / `onSecondaryContainer` | `#D0E7E6` / `#111E1E` | `#384A4A` / `#D0E7E6` | Not used by Isola. Some M3 components may use it |
| `error` | `#B3261E` | `#F2B8B5` | Pill dot and banner icon when an apply failed |
| `onError` | `#FFFFFF` | `#601410` | — |
| `errorContainer` | `#F9DEDC` | `#8C1D18` | *Not applied* pill, error banners |
| `onErrorContainer` | `#410E0B` | `#F9DEDC` | Text on the above |
| `surface` | `#F7FAF9` | `#101413` | — (see `page`) |
| `onSurface` | `#171D1B` | `#DDE4E2` | All primary text |
| `onSurfaceVariant` | `#3D4946` | `#BCC9C5` | All secondary text and icons: subtitles, group labels, values |
| `outline` | `#6D7A76` | `#869390` | The switch knob when off. Never text |
| `outlineVariant` | `#BCC9C5` | `#3D4946` | Not used (it's for dividers) |
| `surfaceContainerLowest` | `#FFFFFF` | `#0C0F0E` | — (see `group`) |
| `surfaceContainerLow` | `#F0F4F3` | `#171D1B` | — (see `page`) |
| `surfaceContainer` | `#EAEFED` | `#1B211F` | — (see `group`) |
| `surfaceContainerHigh` | `#E4E9E8` | `#252B2A` | — (see `field`) |
| `surfaceContainerHighest` | `#DDE4E2` | `#303634` | — (see `track`) |
| `inverseSurface` / `inverseOnSurface` | `#2C3230` / `#EDF2F0` | `#DDE4E2` / `#2C3230` | Snackbar |
| `scrim` | `#000000` | `#000000` | Behind sheets, at the component's default opacity |
| **`page`** | `surfaceContainerLow` `#F0F4F3` | `surface` `#101413` | Screen background, and the sheet container |
| **`group`** | `surfaceContainerLowest` `#FFFFFF` | `surfaceContainer` `#1B211F` | Group cards, the isolation card when off, S7's status card |
| **`field`** | `surfaceContainerHigh` `#E4E9E8` | `surfaceContainerHigh` `#252B2A` | Search field, pill tabs track, crumbs, *Private* tag, tonal buttons, folder-icon wells, the *Loading* and *Applying* pill |
| **`track`** | `surfaceContainerHighest` `#DDE4E2` | `surfaceContainerHighest` `#303634` | Switch track when off, skeleton highlight |

### C4. Caution (amber), an extended role

Material 3 has no warning role. Isola adds four, kept **fixed** in both colour modes so
that a stopped server always reads as amber, whatever the wallpaper.

| Role | Light | Dark |
|---|---|---|
| `caution` | `#7A4A00` | `#FFB95C` |
| `onCaution` | `#FFFFFF` | `#452B00` |
| `cautionContainer` | `#FFE0B8` | `#4A3000` |
| `onCautionContainer` | `#2A1800` | `#FFDDB8` |

Used for: the *Stopped* pill, stopped / refused / not-responding banners, warning
banners on S2 (no storage permission, core system app), and amber hint lines in S6 and S7.

### C5. Contrast

Checked with WCAG 2.2 relative luminance, by `native/teal_scheme.py`. Text needs 4.5:1;
non-text parts that identify a control or its state need 3:1 (WCAG 1.4.11).

| Kind | Pair | Light | Dark | Need |
|---|---|---|---|---|
| text | `onSurface` on `page` | 15.42 | 14.38 | 4.5 |
| text | `onSurface` on `group` | 17.10 | 12.67 | 4.5 |
| text | `onSurface` on `field` | 13.94 | 11.16 | 4.5 |
| text | `onSurfaceVariant` on `page` | 8.46 | 10.87 | 4.5 |
| text | `onSurfaceVariant` on `group` | 9.38 | 9.58 | 4.5 |
| text | `onSurfaceVariant` on `field` | 7.64 | 8.44 | 4.5 |
| text | `primary` on `page` | 5.86 | 10.94 | 4.5 |
| text | `primary` on `group` | 6.50 | 9.64 | 4.5 |
| text | `primary` on `field` | 5.30 | 8.49 | 4.5 |
| text | `onPrimary` on `primary` | 6.50 | 7.74 | 4.5 |
| text | `onPrimaryContainer` on `primaryContainer` | 13.25 | 7.20 | 4.5 |
| text | `onErrorContainer` on `errorContainer` | 12.77 | 7.17 | 4.5 |
| text | `error` on `group` | 6.54 | 9.58 | 4.5 |
| text | `onCautionContainer` on `cautionContainer` | 13.51 | 9.50 | 4.5 |
| text | `caution` on `group` | 7.48 | 9.62 | 4.5 |
| text | `inverseOnSurface` on `inverseSurface` | 11.56 | 10.13 | 4.5 |
| text | `inversePrimary` on `inverseSurface` | 7.71 | 5.03 | 4.5 |
| non-text | `error` dot on `errorContainer` | 5.14 | 5.34 | 3.0 |
| non-text | `caution` dot on `cautionContainer` | 5.92 | 7.20 | 3.0 |
| non-text | `primary` on `primaryContainer` | 5.03 | 5.48 | 3.0 |
| non-text | `primary` track on `group` | 6.50 | 9.64 | 3.0 |
| non-text | `onPrimary` knob on `primary` track | 6.50 | 7.74 | 3.0 |
| non-text | `outline` knob on `track` | 3.46 | 3.87 | 3.0 |
| non-text | `outline` knob on `group` | 4.47 | 5.13 | 3.0 |
| non-text | `outline` knob on `field` | 3.65 | 4.52 | 3.0 |
| non-text | `track` on `group` | 1.29 | 1.33 | 3.0 (see note) |

- Every text pair passes in both themes.
- The off track is deliberately quiet (1.3:1), as in the draft. The switch is identified
  by its knob, which passes 3:1 against both the track and the card. The on state differs
  from off in knob size, knob position, the shield and the track fill, so state never
  rests on colour alone. Section L, Q3 asks the owner whether to add the M3 track border
  anyway.
- **Under dynamic colour.** WCAG contrast depends only on luminance, and an HCT tone
  fixes luminance whatever the hue. Material's dynamic schemes (at standard contrast)
  give each role the same tone as above, so these ratios carry over to any wallpaper.
  If a later Android release shifts a role's tone, NA-A2's check on the Pixel catches
  it. The one thing that can't be
  checked from tones is a dynamic `primary` hue that looks like amber or red (for
  example, an orange wallpaper). That's a meaning risk, not a contrast one, and it's
  covered by never using colour alone: the pill always has a label, and banners have
  icons and text. NA3 screenshots S1 with an orange and a red wallpaper to confirm this.
- Disabled content uses Material's 38 % alpha and is exempt from contrast, as in WCAG.

## D. Type and shape

### D1. Type

The system font, `FontFamily.Default` (Roboto). Titles use weight 600; where the
device's Roboto has no 600 it falls back to the nearest weight. All sizes are in `sp`
and follow the system font scale.

| Isola style | M3 slot | Size / line | Weight | Used for |
|---|---|---|---|---|
| Large title | `headlineMedium` | 28 / 36 | 600 | "Isola" on S1 |
| Page title | `titleLarge` | 22 / 28 | 600 | Top bar titles, app name on S2, isolation card title, sheet titles, S8 title |
| Row title | `bodyLarge` | 16 / 24 | 400 | App names, folder names, setting names |
| Row subtitle | `bodyMedium` | 14 / 20 | 400 | Every one-line status and value |
| Group label | `titleSmall` | 14 / 20 | 500 | "Isolated · 2", "Apps", "Access", "Backups" |
| Label | `labelLarge` | 14 / 20 | 500 | Buttons, pill, crumbs, tiles |
| Tag | `labelMedium` | 12 / 16 | 500 | Real, Private, Mixed; the permission label |
| Code | custom | 13 / 18, `FontFamily.Monospace` | 400 | Package names, folder paths, versions |

Changes from the WebUI's sizes, by design: row subtitles go from 13 to 14 sp (the M3 list
default, and easier to read), and button labels go from 15 to 14 sp.

### D2. Shape

| Token | Radius | Used for |
|---|---|---|
| `extraLarge` (M3) | 28 dp | Isolation card, sheet top corners |
| `group` | 24 dp | Group cards, S7 status card |
| `tile` | 20 dp | Quick-pick tiles, banners |
| `note` | 16 dp | Hint lines with a fill (S6, S7) |
| `medium` (M3) | 12 dp | App icons at 40 dp, folder-icon wells, tags |
| `appIconLarge` | 18 dp | App icon at 56 dp on S2 |
| `full` | 50 % | Pill, buttons, search field, crumbs, pill tabs, switches |

M3's own `Shapes` are set to extraSmall 4, small 8, medium 12, large 16 and extraLarge 28,
so stock components (menus, snackbar, sheets) stay consistent with these.

## E. Layout

- **Gutter:** 16 dp on each side. Text inside a group starts 16 dp in, and group labels
  line up with it (label start padding 16 dp, inside the gutter).
- **Width:** designed for 360–480 dp. Above 600 dp (landscape, foldables) the content is
  capped at 600 dp and centred.
- **Edge-to-edge:** `enableEdgeToEdge()`. The large title scrolls under the status bar.
  Lists pad by the navigation-bar inset. The snackbar sits above the navigation bar and
  the IME. Sheets handle their own insets.
- **Spacing:** 8 dp between stacked banners and between a group label and its group;
  24 dp between groups.
- **Rows:** minimum height 64 dp for app and folder rows, 56 dp for setting rows.
  Every target is at least 48 × 48 dp.

### E1. 360 dp check

The group width at 360 dp is 328 dp. This table shows the tightest line on each screen
at font scale 1.0, and what happens when the text grows (font scale up to 2.0, with
Android 14+'s non-linear scaling).

| Screen | Tightest line at 360 dp | Space for text | At large font scales |
|---|---|---|---|
| S1 top bar | "Isola" (≈ 68 dp) + pill "Not applied" (≈ 120 dp) | 328 dp for both | The title can shrink to `titleLarge` when the bar collapses. The pill never wraps |
| S1 row | 16 + icon 40 + 16 + text + 16 + switch 56 + 16 | 168 dp (≈ 22 characters of the name) | The name wraps to 2 lines, then ends with an ellipsis. The subtitle is 1 line with an ellipsis; the full text is on S2 |
| S2 header | icon 56 + 16 + name | 256 dp | The name wraps to 2 lines. The package name wraps anywhere |
| S2 isolation card | "Not isolated" (≈ 120 dp) + switch 64 | 232 dp | The title wraps; the switch stays top-aligned |
| S3 quick picks | three tiles of 104 dp; "Downloads" ≈ 70 dp of 76 | 76 dp per label | Labels wrap to 2 lines; tiles grow in height, all three together |
| S3 crumbs | a row of crumbs | scrolls sideways | It scrolls to the current folder |
| S4 tags | fixed 68 dp | "Private" ≈ 44 dp | Tag width = max(68 dp, widest of the three labels + 16 dp). All tags share it |
| S5 rule row | 16 + text + switch 52 + 8 + delete 48 + 4 | 188 dp | From and To wrap anywhere, one path per line |
| S6 buttons | Cancel and Save, `weight(1f)` each, 8 dp gap | 160 dp each | Labels never wrap at 2.0 |
| S7 key/value | key column (≈ 96 dp) + value | 216 dp | The value wraps; keys stay one line |
| Snackbar | message + "Undo" | ≈ 240 dp | The message wraps to 2 lines; the action stays on the same line |

Acceptance (NA-A6 below) checks this in screenshots.

## F. Components

Each row maps a draft element to the Compose building block. "Ours" means a small Isola
composable built from foundation and Material pieces.

| Draft element | Compose | Notes |
|---|---|---|
| Screen | `Scaffold` | `containerColor = page`. The snackbar host is ours (F5) |
| S1 large title | `LargeTopAppBar` with `exitUntilCollapsedScrollBehavior` | Colours: `page`, even when scrolled. No elevation tint |
| Other top bars | `TopAppBar` | Back arrow; title `titleLarge`. Trailing slot: the pill when it shows |
| Search | `SearchBarDefaults.InputField` inside our own container | No expanded overlay: results filter the list below, as in the draft. Leading search icon; trailing clear (×) when text is present, then the filter icon |
| Filter menu | `DropdownMenu` | "Show system apps" as a row with a stock `Switch`; sort options selected by fill, no check marks |
| Group label | `Text` | `titleSmall`, `onSurfaceVariant`. Sticky on S1 (`stickyHeader`, `page` background) |
| Group card | `Surface(shape = group, color = group)` | 4 dp vertical padding inside. Rows have transparent containers. No dividers |
| Row | `ListItem` with `colors(containerColor = Transparent)` | Leading icon 40 dp; headline; one supporting line; trailing control |
| Isolation switch | ours, `IsolationSwitch` | Section F1 |
| Other switches | `Switch` | Track border off (`uncheckedBorderColor = Transparent`); no thumb icon |
| Status pill | ours, `StatusPill` | Section F2 |
| Banner | ours, `IsolaBanner` | Section F3 |
| Isolation card | `Surface(shape = extraLarge)` | `group` when off, `primaryContainer` when on |
| Access rows (S2) | `ListItem` + chevron | Headline + current value as the supporting line |
| Permission label (S2) | ours, a tag-styled `Text` | Not a chip: it isn't interactive |
| Quick-pick tiles (S3) | `Surface(selected, onClick)` | `field` when off, `primaryContainer` when picked; no check mark |
| Choose / Preview | ours, `PillTabs` | `field` track, `group` fill moving under the selected tab |
| Crumbs | `Surface(onClick, shape = full, color = field)` | Text `primary`; the current folder is plain `onSurface` text |
| Folder row (S3) | `ListItem` | The row toggles visible / hidden; the chevron is a separate `IconButton` that opens subfolders |
| Tag (S4) | ours, `StateTag` | Real: `primary` / `onPrimary`. Mixed: `primaryContainer` / `onPrimaryContainer`. Private: `field` / `onSurfaceVariant` |
| Primary action | `Button` | `heightIn(min = 48.dp)`, shape full |
| Secondary action | `FilledTonalButton` with `containerColor = field` | Same height |
| Paired actions | two buttons in a `Row`, each `weight(1f)` | Cancel is tonal, Save is filled |
| Text action | `TextButton` | In banners and backup rows |
| Undo snackbar | M3 `Snackbar` in our host | Section F5 |
| Sheets | `ModalBottomSheet` | Section F4 |
| Skeleton | ours, `SkeletonRow` | 40 dp icon block, two text bars, a 56 × 32 switch block, in `field` with a `track` shimmer |
| Folder picker (S6) | `LazyColumn` inside the sheet | Expands under the field that opened it |
| Licences | `LazyColumn` of notices | New screen S9 (G9) |

### F1. Isolation switch

| | List (S1) | App page (S2) |
|---|---|---|
| Track | 56 × 32 dp | 64 × 38 dp |
| Knob, off | 16 dp, `outline` | 18 dp, `outline` |
| Knob, on | 24 dp, `onPrimary`, shield 15 dp in `primary` (2.4 dp stroke) | 28 dp, `onPrimary`, shield 17 dp |
| Knob, pressed | grows by 4 dp from its current size | same |
| Track colour | off `track`, on `primary` | same |
| Touch target | 56 × 48 dp | 64 × 48 dp |

- **Semantics:** `Modifier.toggleable(role = Role.Switch)`. Label "Isolate WeChat". State
  is read as on or off by TalkBack.
- **Behaviour:**
  - It flips in the frame of the tap.
  - The pill goes to *Applying*, and the Undo snackbar appears.
  - If the apply fails, the switch keeps its new position (your edits are kept), the
    pill turns to *Not applied* and the snackbar offers **Retry**.
  - A tap while another change is applying shows the snackbar "A change is still
    applying. Try again in a moment." (as in 2.1).
- **Haptics:** `ToggleOn` or `ToggleOff` on the tap (I4). If the pinned Compose version
  lacks them, there's no haptic.
- **Disabled:** never in normal use. A rule for an uninstalled app keeps an enabled
  switch whose only action is removing the rule.
- **In a row:** the switch is its own target. A tap anywhere else on the row opens S2.

### F2. Status pill

Height 32 dp, shape full, padding 12 dp, gap 8 dp. Its label is `labelLarge`, one line.
It's hidden when all is well. It shows on S1 in place of the server icon, on the trailing
slot of the other top bars, and next to the S7 title. Tapping it opens S7. TalkBack reads
"Server: Applying" (or "Engine: …"), as a polite live region.

| State | Container | Label | Leading mark |
|---|---|---|---|
| *Loading* | `field` | `onSurface` | 8 dp dot, `outline` |
| *Applying* | `field` | `onSurface` | 12 dp spinner, 2 dp stroke, `primary` |
| *Applied* (2.2 s, then hidden) | `primaryContainer` | `onPrimaryContainer` | 16 dp check, `onPrimaryContainer` |
| *Stopped* | `cautionContainer` | `onCautionContainer` | 8 dp dot, `caution` |
| *Not applied* | `errorContainer` | `onErrorContainer` | 8 dp dot, `error` |

*Stopped* covers every backend that isn't running: server stopped, engine stopped,
refused, unsupported, not responding. The banner says which.

### F3. Banners

One composable for every in-page notice. Shape `tile` (20 dp), padding 14 dp top and
bottom, 16 dp start, 6 dp end. A 24 dp icon, then a title (`bodyLarge`) and at most one
subtitle line (`bodyMedium`), then at most one `TextButton`.

| Kind | Container / content | Icon |
|---|---|---|
| Caution | `cautionContainer` / `onCautionContainer` | warning triangle |
| Error | `errorContainer` / `onErrorContainer` | warning triangle |
| Info | `primaryContainer` / `onPrimaryContainer` | info |
| Hint (first run) | `group` / `onSurfaceVariant` | none |

Placement: at the top of the scrolling content, under the top bar. They scroll with the
page; they're not sticky. At most two show at once, in this order:

1. *Rules changed elsewhere*;
2. the backend banner (stopped, refused, unsupported, not responding);
3. a screen's own warnings (S2).

Banner copy is the 2.1 copy, unchanged:

| Banner | Title | Subtitle | Action |
|---|---|---|---|
| Changed elsewhere [H3] | Rules changed elsewhere | Nothing was overwritten. | **Reload** |
| Server stopped | Server stopped | Rules apply when it starts. | **Start** |
| Engine stopped | Engine stopped | Isolation applies. Exports are paused. | **Start** |
| Engine refused | Engine refused to start | Storage Isolation is still active. | **Details** (opens S7) |
| Engine unsupported | Engine version not supported | Update Isola. | **Details** |
| Engine not responding | Engine not responding | Rules may not apply. | **Details** |
| Both running (S1, 2026-11-30) | Storage Isolation is also running | Both apply rules when an app starts. Use one. | **Details** |
| Engine standby (engine P8, info) | Storage Isolation is running | Isola Engine has stepped aside until the next reboot. New apps start with normal storage. | **Details** (S7 says how to get the engine back) |
| No storage permission (S2) [A6] | Has no storage permission. | — | — |
| Core system app (S2) [A6] | Core system app | — | — |

### F4. Sheets

All sheets are `ModalBottomSheet`.

- Container `page`, so the group cards inside stand out the same way as on a screen.
  Shape: 28 dp top corners. The default drag handle (32 × 4 dp).
- Drag down or tap the scrim to close. Predictive back shrinks the sheet, then closes it.
- A sheet never covers another sheet. A sheet action that needs another surface closes
  this sheet first.
- The IME pushes the sheet up (`imePadding`), so the paired buttons stay visible.

| Sheet | Opens from | Opens at | Contents |
|---|---|---|---|
| S6 Export editor | S5 *New export* | Full height | Title "New export"; From and To fields, each opening a folder list underneath it; one hint line; Cancel and Save. Rules are switched off or deleted on S5, not here |
| S7 Server / Engine | The server icon or the pill on S1; **Details** in a banner | Half height, drag for the rest | See G7 |
| System providers [F1] | S2 *System providers* row | Content height | Three options, selected by fill: Default, Shared, Isolated. Choosing one applies it and closes the sheet |

**Backups** stay a section of S7, as in the draft: a group of rows, each with the time,
the change ("+ Quark Cloud Drive") and a **Restore** text button. Restore needs no
confirmation: the current rules are backed up first, and the snackbar offers Undo. The
footer line stays: "Made before every change · newest 30 kept".

### F5. Undo snackbar

- One snackbar at a time. A new message replaces the current one.
- Layout: M3 `Snackbar`, `inverseSurface` with `inverseOnSurface` text; the action is in
  `inversePrimary`. It sits 16 dp from the sides and above the navigation bar and IME.
- It stays 5 s, or longer when accessibility services ask for it
  (`AccessibilityManager.getRecommendedTimeoutMillis`, with content text and controls).
  It stays while a finger is on it.
- **Undo** reverts the most recent change, byte for byte [A5]. Older changes are undone
  through backups.
- Messages are the 2.1 ones: "WeChat isolated", "WeChat sees all storage again",
  "Change undone", "Couldn't apply: <reason>" with **Retry**, "Backup restored. The
  previous rules were backed up first." When the backend isn't running, a change adds
  ". Saved; applies when the server starts." (or "exports resume when the engine starts").
- TalkBack announces it once (the host's live region). There's no duplicate
  announcement from the pill: the pill is polite and the snackbar text differs.

## G. Screens and states

Every state below is built from the roles in section C, so each one has a defined light
and dark form. NA3 checks every row in both themes (NA-A6).

Navigation: Navigation Compose, one activity. Routes: `list`, `app/{pkg}`,
`app/{pkg}/folders` (Choose and Preview are tabs of one route), `app/{pkg}/exports`,
`licences`. Sheets and the filter menu are state on their screen, not routes. S8 replaces
the whole content when it applies.

### G1. S1 List

- **Layout:** `LargeTopAppBar` "Isola" with the server icon (or the pill). Then the
  search field, banners, the *Isolated · N* group and the *Apps* group. The search
  field scrolls away with the content.
- **Rows:** app icon (40 dp, 12 dp corners), name, one subtitle, the isolation switch.
  Subtitles are from 2.1: "Sees Photos + Books · 1 export", "Own storage only",
  "No storage permission", "Core system app" (in `caution`), "Not installed · rule
  kept" (the row's text in `onSurfaceVariant`, the icon greyed).
- **Search:** one flat list with a live count, "3 apps"; no groups. No matches: "No app
  matches "xyz"." centred in `onSurfaceVariant`.
- **Frozen order:** a changed row stays where it is. The list re-sorts when you return
  from S2 (after the back transition finishes, never during a predictive-back preview),
  or when you clear the search.

| State | What you see |
|---|---|
| Cached first frame | The last snapshot's rows, live switches (B11), pill *Loading*. No skeleton |
| Loading, no snapshot | Six skeleton rows under an *Isolated* label; pill *Loading* |
| First run (no rules) | The hint banner "Flip an app's switch to give it its own storage." in place of the *Isolated* group |
| Applying | Pill *Applying*; Undo snackbar |
| Applied | Pill *Applied* for 2.2 s, then hidden |
| Server or engine stopped | Pill *Stopped*; the matching banner |
| Changed elsewhere | The banner with **Reload** |
| Apply failed | Pill *Not applied*; snackbar with the reason and **Retry** |
| No root | S8b |
| Storage Isolation missing | S8 |

### G2. S2 App page

- **Layout:** `TopAppBar` with back. Header: app icon 56 dp (18 dp corners), name
  (`titleLarge`), package (code style), and the permission label ("Read & write · API
  35"). Then warnings (banners), the isolation card, and the *Access* group: Shared
  folders, Exports, System providers.
- **Isolation card:** title "Isolated" or "Not isolated", the large switch, one status
  line [G1] ("Active in 3 processes", "Applies on next start", "Running unisolated ·
  restart the app"). Shared-UID members are listed under it as one line [A3]. When on,
  the card fills with `primaryContainer`.
- **Access rows:** "Shared folders" · "Photos + Books"; "Exports" · "1 · Download/WeiXin";
  "System providers" · "Default". Each opens its screen or sheet. With the engine, the
  System providers row reads per engine ADR-0008 D2 (NA3.b).

| State | What you see |
|---|---|
| Off | Card in `group`, title "Not isolated", no status line |
| On, live | Card in `primaryContainer`; status line from the mount check |
| On, checking | Status line "Checking…" |
| Couldn't check | Status line "Couldn't check" |
| Warnings | One banner per warning, above the card |
| Not installed | Card text "This app isn't installed. Turn its switch off to remove the rule."; the access group is hidden |

### G3. S3 Shared folders · Choose

- **Layout:** `TopAppBar` "Shared folders", then `PillTabs` (Choose, Preview), then
  three quick-pick tiles (Photos, Music, Downloads) [B1], then the crumbs, then the
  folder group [B2].
- **Folder rows:** the leading icon in a 40 dp well shows the state. Visible: a filled
  eye in a `primary` well. Hidden: a crossed-out eye in a `field` well. Locked: a lock,
  `outline`. Via a template or parent: a `primaryContainer` well. Subtitles only when
  the state needs a reason ("Visible via Photos", "Visible with Pictures", "WeiXin
  inside is visible", "Always private").
- **Taps:** tapping a row toggles it and shows the Undo snackbar. The chevron opens its
  subfolders. A locked row explains itself in a snackbar, without Undo [B4].

| State | What you see |
|---|---|
| Loading a folder | Three skeleton rows inside the group |
| Empty folder | "No folders here." in `onSurfaceVariant`, inside the group |
| Couldn't read | "Couldn't read this folder." with **Retry** as a text button |
| Parent picked over children | The snackbar announces the replacement, with Undo |

### G4. S4 Shared folders · Preview [B7]

The same route, Preview tab. One group of top-level entries "as the app sees them", each
with a fixed-width tag (Real, Private, Mixed). Below it, the label "Hidden · 12 real
folders" and one wrapped line of their names. Loading: three skeleton rows.

### G5. S5 Exports [D1]

- **Layout:** `TopAppBar` "Exports". One explainer line: "Copies the app's new files
  from its private storage to real storage." Then the rules group: each row shows From
  and To (code style), a stock `Switch` and a delete `IconButton` (with Undo). Then
  **New export** as a full-width tonal button, which opens S6.
- **States:** no rules: "No exports yet." in `onSurfaceVariant`. Engine stopped: the
  engine banner, which says exports are paused.

### G6. S6 Export editor (sheet)

See F4. Fields are `field`-coloured, 56 dp, with a small label ("From (private)",
"To (real)") and the value or "Choose a folder". The hint line uses `caution` when it
warns: "Download/WeiXin is already exported." or "WeChat already sees the real Download.
Not needed." Save is disabled (38 %) until both folders are chosen.

### G7. S7 Server / Engine (sheet) [I1, I2, H1, F6]

Title "Server" or "Engine", with the pill beside it when it shows. Then:

1. **Status card** (`group`): key/value rows. Storage Isolation: Mode, Core service,
   Rules. Engine: Engine, Host, Rules. One amber hint line when needed. Then the
   full-width tonal button: **Restart server**, **Start server**, **Reload rules** or
   **Start engine**.
2. **Protections**: one row, "Always on", with the list as its subtitle [F6].
3. **Settings**: "Ask about new apps" [F4], "Show system apps", "Restart apps after a
   change", each with a stock `Switch`.
4. **Backups** (F4).
5. **Copy diagnostics** [G4, N7]: a text button at the end. It copies to the clipboard,
   and the snackbar says "Diagnostics copied".
6. **Licences**: a text row that opens S9.

| State | What you see |
|---|---|
| Running, all loaded | No pill; Rules "16/16 loaded" |
| Not checked | Rules "Not checked" (the logcat lines rotated out) |
| Stopped | Pill *Stopped*; the start button |
| Applying a restart | Button disabled, pill *Applying* |
| Backups loading | One row "Loading…" |
| No backups | One row "No backups yet." |
| Notifications blocked | "Ask about new apps" shows the subtitle "Notifications are off for Isola" with a **Settings** text button (Android 13+ `POST_NOTIFICATIONS`). Turning the switch on asks for the permission first |

### G8. S8 Full-screen states

Centred, top to bottom: the mark (96 dp, `primary`), the title (`titleLarge`), one line
(`bodyMedium`, `onSurfaceVariant`), and one tonal button.

| ID | Title | Line | Button |
|---|---|---|---|
| S8 | Storage Isolation not found | Install it and open it once. | **Check again** |
| S8, invalid file | Storage Isolation not found | Its rule file isn't valid JSON: <reason> | **Check again** |
| S8b (new) | Root access needed | Grant Isola root in your root manager. | **Check again** |

S8b is new to the native app. It shows when the root service can't start or root is
denied. The app list itself doesn't need root, but no rule can be read or written.

### G9. S9 Licences (new)

A plain screen required by ADR-0001: `TopAppBar` "Licences", then one group per
dependency with its name and its licence text, in `bodySmall`.

### G10. Platform surfaces (new)

- **Launcher icon:** an adaptive icon of logo A (Room). Foreground: the mark in white;
  background: `#00696B`. A monochrome layer for Android 13+ themed icons.
- **Splash:** the SplashScreen API, with the mark on the `page` colour. It ends on the
  first frame with no exit animation (the cached snapshot is ready).
- **New-app notification** [F4] (NA4.a): title "New app: <name>", one action, **Isolate**.
  Channel "New apps". Tapping it opens S2 for the app; **Isolate** opens S2 and turns its
  switch on once the live file shows, with the usual snackbar and **Undo**. The module's
  watcher asks the app first; when Isola may not notify, the shell posts 2.x's notification.

## H. State matrix

Every surface has a row; "—" means the state can't happen there.

| Surface | Empty | Loading | Partial | Error | Success | No root / no backend |
|---|---|---|---|---|---|---|
| S1 | First-run hint | Snapshot or skeleton | Snapshot + pill *Loading* | Pill *Not applied* + snackbar | Pill *Applied*, then hidden | S8b / S8; stopped banner |
| S2 | — | Header from the list; status "Checking…" | Couldn't check | Apply failed (as S1) | Status line | Stopped banner |
| S3 | Empty folder | Skeleton rows | — | Couldn't read · Retry | Snackbar with Undo | — |
| S4 | No hidden folders: the hidden line is left out | Skeleton rows | — | Couldn't read · Retry | — | — |
| S5 | No exports yet | — | — | Apply failed | Snackbar with Undo | Engine stopped: exports paused |
| S6 | "Choose a folder" | Folder list skeleton | — | Hint line in `caution` | Sheet closes, snackbar | — |
| S7 | No backups yet | "Loading…" rows | Not checked | Amber hint line | Snackbar ("Rules reloaded", "Server restarted") | Start button |
| S8 / S8b | — | Button shows a spinner while checking | — | Same screen again | Goes to S1 | — |
| Sheets | — | — | — | — | — | — |

## I. Motion

The draft's rule stays: motion is short and never blocks the next tap. Every animation
can be interrupted and retargets from where it is.

### I1. Tokens

| Token | Spec | Used for |
|---|---|---|
| `effect` | `tween(150, StandardEasing)` (0.2, 0, 0, 1) | Colour and opacity |
| `knob` | `spring(dampingRatio = 0.7, stiffness = 800)`: settles in ≈ 200 ms with ≈ 5 % overshoot | The switch knob's position and size |
| `spatial` | `spring(dampingRatio = 0.9, stiffness = 700)` (M3's standard default spatial) | Indicators, list placement, banner height, pill width |
| `enter` | `tween(220, EmphasizedDecelerate)` (0.05, 0.7, 0.1, 1) | Screens and snackbar coming in |
| `exit` | `tween(90, EmphasizedAccelerate)` (0.3, 0, 0.8, 0.15) | Screens and snackbar going out |
| `shimmer` | `infiniteRepeatable(tween(1600, EaseInOut))` | Skeleton |

These values are in Isola's own `IsolaMotion` object, so NA2 can check them against the
pinned Material 3 `MotionScheme` and change one place.

### I2. Transitions

| Element | Motion | Draft row |
|---|---|---|
| Isolation switch | Knob slides and grows (`knob`); track colour and shield fade (`effect`). A press grows the knob by 4 dp (`knob`) | Isolation switch |
| Screen forward | New screen: fade in + 16 dp slide from the end (`enter`). Old screen: fade out (`exit`), no slide | Screens |
| Screen back | The reverse, driven by the predictive-back gesture's progress; on release it finishes with `enter` / `exit` | Screens |
| Sheets | The `ModalBottomSheet` default (it settles in about 300 ms, like the draft's 280 ms), drag to close, predictive back | Sheets |
| Snackbar | Rises 16 dp and fades in (`enter`); fades out (`exit`) | Snackbar |
| Pill | Label crossfades (`effect`), width follows (`spatial`), colour fades (`effect`). The dot becomes a spinner while applying | Pill |
| Isolation card | Fill colour fades (`effect`) | — |
| Banner in or out | Height (`spatial`) and fade (`effect`) | — |
| Pill tabs | The fill slides under the new tab (`spatial`); the content crossfades (`effect`) | — |
| Folder level | Deeper: content fades in with a 16 dp slide from the end (`enter`); up: from the start | — |
| List re-sort | `Modifier.animateItem()` with `spatial` placement and `effect` fades, only on return to S1 | Frozen order |
| Search typing | No item animation: results replace at once | — |
| Press | Material ripple (B4) | Press |
| Skeleton | Slow shimmer (`shimmer`) | Skeleton |

### I3. Reduced motion

- **Trigger:** the system's *Remove animations* setting, which sets
  `Settings.Global.ANIMATOR_DURATION_SCALE` to 0. Isola reads it at start and on each
  resume, and exposes it as `LocalReducedMotion`. It doesn't rely only on Compose's own
  duration scaling, because the shimmer and spinner are infinite.
- **Under reduced motion nothing moves through space** (draft acceptance A7):

| Element | Reduced |
|---|---|
| Switch | Jumps to the end state; no overshoot, no press growth |
| Screens, folder levels | Instant swap |
| Sheets | Appear and close at once; dragging still works, because it follows the finger |
| Snackbar | Appears in place, no rise |
| Pill | Instant label and colour; the spinner becomes a static ring (the label "Applying" carries the meaning) |
| Banners | Appear in place, no height animation |
| List re-sort | Instant |
| Skeleton | Static `field` bars, no shimmer |
| Ripple | Kept: it doesn't move through space |

- The information and actions are the same in both modes. Nothing waits for an
  animation to end before it can be tapped.

### I4. Haptics

Only where the system's haptic setting allows: `ToggleOn` / `ToggleOff` on the isolation
switch, `Reject` when an apply fails. Nothing else buzzes.

## J. Accessibility

- TalkBack: every icon button has a label ("Server and backups", "Filter, sort and
  refresh", "Clear search", "Delete export Download/WeiXin"). These are the 2.1 labels.
- Each row reads as name, subtitle, then the switch as its own stop ("Isolate WeChat,
  switch, off").
- The pill and banners are polite live regions. The snackbar is announced by its host.
- Focus: opening a sheet moves focus into it; closing returns it to the control that
  opened it.
- Font scale up to 2.0 (section E1). Nothing is cut off without a way to see the rest.
- No information is carried by colour alone (C5).

## K. Acceptance

These extend the draft's A1–A7 for the native build. IDs are NA-A*n*.

| ID | Behaviour | Check |
|---|---|---|
| NA-A1 | Dynamic colour applies on API 31+; the teal scheme applies on API 30. Both match `native/teal-scheme.json` role for role | Automated (Compose UI test on two AVD API levels) |
| NA-A2 | Every text pair in C5 meets 4.5:1 and every listed non-text pair meets 3:1, in light and dark | Automated (`teal_scheme.py`); plus two wallpapers on the Pixel (human) |
| NA-A3 | No screen draws a divider line, a check mark on a selection, or unequal paired buttons | Human review of the NA-A6 screenshots |
| NA-A4 | The isolation switch flips within one frame of the tap and announces its state | Runtime (Macrobenchmark frame trace) and TalkBack (human) |
| NA-A5 | The Undo snackbar stays 10 s (longer with TalkBack on), and Undo restores the file byte for byte | Automated (SHA) and runtime |
| NA-A6 | Every state in sections G and H renders in light and dark at 360 dp, at font scale 1.0 and 2.0, with nothing clipped | Automated screenshot tests on the AVD, then human review |
| NA-A7 | With *Remove animations* on, nothing moves through space, and the shimmer and spinner are static | Runtime (AVD, setting on) |
| NA-A8 | Predictive back from S2 shows S1 in its frozen order; the re-sort happens only after the back completes | Runtime (AVD, API 34+) |
| NA-A9 | Every target is at least 48 × 48 dp | Automated (Compose accessibility checks) |

## L. Owner decisions

Signed off 2026-11-29: the owner accepted the default for each of Q1–Q6, as written below.

1. **Q1. Dynamic colour on the Pixel: sign off.** The isolation state takes the
   wallpaper's accent, so "isolated" won't always be teal. Default: yes, as you chose.
   The fallback teal is only for Android 11.
2. **Q2. A "Use wallpaper colours" switch in S7?** Default: no switch. It's one more
   setting for little gain, and you chose dynamic colour.
3. **Q3. The switch's off state.** Keep the draft's quiet track with a grey knob (the
   knob passes 3:1), or add Material's outline border around the track? Default: keep
   the draft (no border).
4. **Q4. Press feedback: ripple instead of the 0.98 row scale (B4).** Default: ripple.
5. **Q5. Toggling during the cached first frame (B11).** Default: it flips at once and
   commits after the live read; if the rule changed elsewhere, it reverts and shows the
   banner.
6. **Q6. New copy.** Default: as written. The new lines are:
   - the first-run hint, "Flip an app's switch to give it its own storage.";
   - S8b, "Root access needed" / "Grant Isola root in your root manager.";
   - S5's explainer, "Copies the app's new files from its private storage to real
     storage.";
   - "Notifications are off for Isola".

## M. Handoff

- **Product or design questions still open:** Q1–Q6 above. None changes structure, so
  NA2 can start on the defaults.
- **Architecture decisions needed next:** none. B11 relies on the live SHA check
  already in ADR-0001.
- **Prototype question:** none.
- **Experience spec:** sections G and H are the experience spec for the native app.
- **Ready for task planning:** yes for NA2 (theme, `IsolationSwitch`, `StatusPill`,
  `IsolaBanner`, the snackbar host, S1 and one toggle). NA3 follows sections G and H.
- **Not covered by this addendum:** how it looks on the phone. That needs the running
  app (NA-A6 screenshots, then the Pixel with the owner's go).

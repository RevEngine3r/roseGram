# App Icons

Date: 2026-12-24

## Decision (user)

- Unlock **all** default, custom and premium app icons found in the reference sources under
  `examples/` (`Telegram-Android-master`, `exteraGram-main`) and make **every** one of them
  selectable in settings — no premium gating, no availability gating.
- The **default app icon** is the classic official Telegram paper plane
  (from `examples/Telegram-Android-master`, the icon Telegram Web uses too).
- All Nagram launcher icons were **removed** completely (assets, manifest aliases, enum entries,
  strings, per-icon splash themes).

## Icon inventory (38 selectable)

| Group | Icons | Source |
|---|---|---|
| Default | `DefaultIcon` = official plane (`icon_background`/`icon_foreground` layers + official rasters) | Telegram-Android-master |
| Telegram premium | Nox (icon_2), Nova (icon_3), Aqua (icon_4), Turbo (icon_5), Vintage (icon_6) — already vendored in `res/mipmap-*/icon_*`, now wired via aliases; "Premium" renamed to **Nova** so old enabled-alias overrides from Nagram builds can't silently re-activate | Telegram-Android-master |
| exteraGram | 32 icons: exteraGram red plane (key `EtgIcon`), Winter, Monet, Orbit, Editor, Invincible, Ice Age, Cyberpunk, Space, Sunset, Amethyst, Aurora, Google (key `EtgGoogleIcon`), Mole, Çäkçäk, Hamster, Fish, Jellyfish, Avatar, Frog, Human, Psychosis, NASA, Sponge, Flappy, Nyan Cat, XP, Candy, Guitar, Sus, osu!, Google ’26 | `examples/exteraGram-main` `res-appicons/` (GPLv3, authors credited in the picker: @exteraGram, @whatwherewhywhen, @cIick_cIack, @nneeuurr, @n1ksly, @weizoqq, @impulz3, @nekto_nkt, @MilesBlooper, @ataeshi, @Slucket) |

## Mechanism

- `LauncherIconController.LauncherIcon` enum = single registry: manifest alias key, preview
  background/foreground (mipmap, drawable or color), title string, author credit. All icons are
  free (`premium` flag and splash-theme machinery deleted; `Theme.Nagram.Splash.*` styles removed).
- Manifest: `application android:icon=@mipmap/ic_launcher` (official plane adopted from the
  Telegram source, replacing the old slate-background default); 38 `activity-alias` entries
  (`org.telegram.messenger.<Key>Icon`); `auth.xml`, `contacts.xml`, QR-code overlay and intro
  logo now reference `@mipmap/ic_launcher`.
- Settings: Appearance keeps an **App Icon** row (shows the current icon name) that opens the new
  dedicated `AppIconsActivity` page — a 3-column grid with adaptive preview, name and author,
  tap-to-switch, selection ring, and the standard app-icon bulletin. The old horizontal
  `AppIconsSelectorCell` was deleted; its adaptive preview moved to
  `org.telegram.ui.Components.AdaptiveIconImageView`.
- exteraGram asset renames to avoid clobbering the Telegram default: their plane foreground →
  `ic_launcher_etg_foreground`, their composites → `ic_launcher_etg[_round]`; `@color/white` in
  adaptive XMLs rewritten to `@android:color/white`. Monet needed a pre-API-31 fallback
  (`res/drawable/ic_foreground_monet.xml` static white plane + `ic_background_monet` #3390EC,
  overridden in `values-v31`/`values-night-v31` with system accent colors).
- Upgraders who had a Nagram icon selected: those aliases no longer exist, so the launcher falls
  back to `DefaultIcon` (enabled in manifest) and `tryFixLauncherIconIfNeeded()` normalizes state.

## Removed assets

`res/mipmap-*/ic_launcher_nagram*`, `res/mipmap-anydpi-v26/ic_launcher_nagram*`,
`ic_launcher_spring*` (+ `drawable-v24`), `res/drawable*/ic_launcher_nagram_*`,
`ic_nagram_animated_{blue,blurblue,colorful,darkblue,darkgreen,google,neon,niello}`,
`values-v31/nagram_splash_styles.xml`, `values/ic_launcher_background.xml`, old Nagram
`AppIcon*` strings, all Nagram activity-aliases. Notification/intro branding assets
(`nagram_notification`, `nagram_logo`, base splash `ic_nagram_animated`) were intentionally kept
— they are not launcher icons.

## 2026-12-25 grid rendering fix

- Symptom: selecting an icon "wiped" the whole grid (smear/blank tiles, "finger on cake").
  Cause: tap + the fragment's own `showBulletin` observer called `notifyDataSetChanged()`,
  and the default RecyclerView ItemAnimator snapshots these custom-drawn cells (clipPath +
  out-of-bounds foreground in `AdaptiveIconImageView.draw`) into transient change-animation
  layers, which renders them as smeared/empty bitmaps.
- `AppIconsActivity` now: `setItemAnimator(null)`, tracks `selectedIndex`, notifies only the
  old + new cells, binds selection from `selectedIndex` instead of a
  `PackageManager.getComponentEnabledSetting` binder call per bind, and no longer subscribes
  to its own bulletin notification.

## 2026-12-25 default launcher icon artwork swap

- User supplied a new default-icon image (red rose-petal paper plane on a dark starfield,
  3500x3500, chosen because the plane sits centered with generous margin). It replaces the
  classic official Telegram plane artwork for the **default** icon only; all 37 alternate
  icons are untouched.
- Regenerated from the source via PIL (LANCZOS) in `TMessagesProj/src/main/res/`:
  - `mipmap-*/ic_launcher.png` (48/72/96/144/192) — full-bleed square.
  - `mipmap-*/ic_launcher_round.png` — same with an antialiased circular alpha mask.
  - `mipmap-*/icon_foreground.png` + `icon_foreground_round.png` (108/162/216/324/432) —
    full-bleed adaptive foreground, matching the previous opaque-square convention, so the
    adaptive background (`icon_background`) stays fully covered under any mask shape.
- `mipmap-anydpi-v26/ic_launcher[_round].xml` and the manifest needed no changes; monochrome
  layer (`icon_plane`) left as-is.
- `ic_launcher_sa` (AppStandalone) and the `_sa` foreground/background layers still hold the
  old art — not part of the `TMessagesProj:assembleRelease` build path.

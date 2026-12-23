# 8-Bit Den — Play Store listing & release checklist

Draft for review. Publisher: Quill and Cell LLC. Package: `com.quillandcell.eightbitden`.
Recommended v1.0 edition: **paid** (`bundlePaidRelease`, no billing SDK) at **$3.99–$4.99**: NES.emu is
$3.99, Nostalgia.NES Pro €4.69; 8-Bit Den has more features than either (COMPETITORS.md).

## Listing text

**App name (30):** `8-Bit Den: Retro 8-bit Emulator`

**Short description (80):** `8-bit console emulator: disk games, light gun, palettes, rewind.` (1.1.0: `Play your .nes, .fds and .unf games. Cover art, rewind, cheats, CRT filters.`)

**Full description:**

> 8-Bit Den plays your own 8-bit console game files, powered by the open-source FCEUmm engine
> (200+ cartridge boards), with the comfort features modern players expect.
>
> **Authentic picture.** 13 colour palettes (NTSC composite, Sony CXA2025AS, Smooth, Wavebeam, classic
> RGB, monochrome and more) or load your own .pal. Crop the overscan at the top/bottom and the sides to
> hide scrolling garbage. 4:3 TV, 8:7 raw pixels or fill the screen, integer scaling, sharp bilinear,
> subtle CRT scanlines, LCD grid, and a composite / S-Video / RGB cable filter.
>
> **Better than the original.** Remove the 8-sprite limit to stop flicker, overclock the CPU to cut
> slowdown, switch NTSC / PAL / Dendy per game.
>
> **Real controls.** A responsive touch pad with diagonal assist and an optional Turbo A / Turbo B row
> (adjustable speed). Light-gun games turn the screen into your Zapper. Bluetooth and USB controllers
> (Xbox, PlayStation, 8BitDo, Backbone) work instantly, with full remapping and up to four players.
>
> **Disk and arcade games too.** Plays Famicom Disk System games with a one-tap Flip disk button (add
> the BIOS file from your own Disk System once), and arcade VS games with an Insert coin button.
>
> **Saves you can trust.** In-game saves reach storage within seconds and can never be overwritten by
> rewinds or save states. Rewind, 2×/4× fast-forward, unlimited save states with pictures, auto-save
> when you leave. Export battery saves as .sav for PC emulators and flash carts, or keep them in step
> with a sync folder.
>
> **Cheats and hacks.** Game Genie (6 and 8 letters), Pro Action Replay and raw codes, cheat-file import,
> and .ips/.bps/.ups patches applied without touching your files.
>
> **Your files.** .nes (iNES and NES 2.0), .unf, .fds and .nsf, also inside .zip or .7z. Pick a folder
> with Android's file picker — no storage permission. Clean game titles, favourites, recently played, search.
>
> **Optional cover art download; no ads, no tracking, no accounts.**
>
> 8-Bit Den comes with **no games and no BIOS files**. Play only game files you own and made from your
> own cartridges and disks. Free software (GPLv3): github.com/quillandcell-commits/eight-bit-den.
>
> 8-Bit Den is not affiliated with, endorsed by, or sponsored by Nintendo. Trademarks belong to their owners.

### Trademark rules
* No "Nintendo", "NES", "Famicom", "Mario", "Zelda" etc. in the **title, icon or screenshots**.
* Screenshots: the CC0 Den Test Pattern, homebrew you have rights to, the library with generic names,
  the Quick Menu (palettes, Disk section), the layout editor. **No commercial game footage, no box art.**

## Policy forms
* Data safety: no data collected / shared. Paid edition requests **no permissions**.
* Content rating: Everyone / PEGI 3. Ads: none. Target audience: 13+. App access: no login.
* Privacy policy URL: https://quillandcell.com/eight-bit-den/privacy/ (page: `docs/privacy-eight-bit-den.html`).

## Release steps
1. Create `D:\Keys\eightbitden.jks` (alias `eightbitden`) and `keystore.properties` next to
   `settings.gradle.kts` (never committed): `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
2. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
3. `gradlew bundlePaidRelease` → `app/build/outputs/bundle/paidRelease/app-paid-release.aab`.

## Release notes
* **1.0.1 (versionCode 2):** Added a link to Cartridge Den, our GBA/GBC/GB emulator.
* **1.0.2 (versionCode 3):** "More from the Den" now links all seven Den apps; refreshed the Den64 icon.

**Listing rule (Dec 21, 2026):** no "no ads", "free", "sale", price or "limited time" wording in the title or short description (Play Console flags it as promotional). Every English listing change must also be made in the 13 translated listings.

## GPL compliance checklist (each release)
* [ ] Push and tag the exact release commit to `github.com/quillandcell-commits/eight-bit-den` (public),
      including `third_party/` (FCEUmm + patch 0001, Oboe, LZ4, clownresampler) and build files.
* [ ] In-app ⚙ → Open source licenses shows GPLv2, GPLv3, Apache-2.0, NOTICES and both source links.
* [ ] Store description has the source link. `keystore.properties` / `*.jks` not in the repo.

* **1.1.0 (versionCode 4):** Library grid / list views, sorting, search; cover art (own picture, local image, optional download from libretro-thumbnails, generated tile). Adds INTERNET + ACCESS_NETWORK_STATE, used only for cover downloads.

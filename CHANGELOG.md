# Changelog

All notable changes to Sigma Rebase (Sigma-CN build). Versions follow the upstream `5.1.0bXXpreN` scheme.

## 5.1.0b25pre2 — 2026-11-28

### Rendering

- Reworked the blur pipeline. It is no longer one shared framebuffer blurred once per frame for a single accumulated bounding box: `BlurEngine` now exposes `blurNow(x, y, w, h)` and every element blurs its own rectangle on demand, right before sampling it. Two or more blurred HUD elements can be visible at the same time, and draw order no longer decides which element keeps its blur.
- The on-demand blur samples a HUD-free scene snapshot taken at the end of the 3D pass instead of the composited frame, so blurred panels no longer pick up ghost copies of text drawn earlier in the same frame.
- The blur pass clears the scissor stack before computing its region. A leftover scissor from another HUD element used to clamp the blurred area, which made `TargetHUD` / `InventoryHUD` blur vanish while a `Notification` was on screen.
- `NameTags` backdrop samples from the same snapshot and uses an opaque blit, so the blur is visible instead of compositing away to nothing.
- Player list (the Tab overlay) draws a blurred backdrop behind the list when global blur is enabled.
- `TabGUI` blur reverted to the stock `BlurEngine.endBlur()` path; the scaled/animating variant was removed.
- `InventoryHUD` item icons: fixed z-order and lighting. The old code scaled the z axis to zero, forced `GL_ALWAYS`, and left depth test disabled, so icons ignored draw order; item lighting was enabled and immediately disabled again, and the lightmap coordinate was set *after* the item was drawn, which made icons render dim. Icons now respect draw order and use full GUI lighting.
- Inventory card is drawn early (`@HighestPriority`) so other HUD elements layer above it instead of being overwritten by its icons.
- `TargetHUD` animation slowed down (~45%) with larger, longer-lived particles; auto-anchor layout offsets adjusted.
- `Waypoints` nameplate labels draw below the HUD (`@HighestPriority`) with a lighter background.
- `Sound` / `Glint` / `Chams` unaffected.

### GUI

- Keybind Manager: mouse buttons are now their own section under the keyboard (divider plus `Mouse Buttons` header) with `M3` / `M4` / `M5` keys. They bind as `-100 - button`.
- The `Add Key` popover anchors to the key that was clicked and flips above it when it would overflow the panel, instead of landing in the middle of the keyboard and being clipped.
- Removed the non-functional `Keybind` row from the module settings panel.
- Colour picker gained an alpha slider.

### Removed

- `InputFix` and `ImeGuard`. The IME approach never produced typed CJK characters in 1.16, so the module, its tick hook, its registration and the enter/char guards are gone.
- `HandShader` is disabled (unregistered and its render call is gated off) until the hand overlay is rewritten; it misaligned during movement and could leave the vanilla first-person pass in a broken state.
- `HotbarHUD`, replaced by `InventoryHUD`.

### Fixed

- Crash when taking an F2 screenshot with OptiFine high-resolution screenshots: the resize-and-redraw branch re-entered the world render, which the blur/HUD pipeline cannot handle. Screenshots now always use the single-pass capture path, and a failure is reported instead of crashing.
- Crash on start-up after enabling a module before the module manager exists.

### Build

- `.run/Sigma Rebase.run.xml` is tracked again, so a fresh clone can run `Start` from IDEA without re-creating the configuration.
- `Start` resolves the asset directory in this order: `assetDirectory` environment variable, `run/assets`, `%APPDATA%\.minecraft\assets`, `~/.minecraft/assets`. See the README for how to fill it with the official 1.16.4 assets.
- Version bumped to `5.1.0b25pre2`.

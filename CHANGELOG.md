# Changelog

All notable changes to this build. Versions follow the upstream `5.1.0bXXpreN` scheme.

## 5.1.0b25pre2 — 2026-11-28

### Rendering

- Rebuilt the blur pipeline. There is no longer a single shared framebuffer blurred once per frame for one accumulated bounding box: `BlurEngine` records the pixels it actually blurred (`blurNow(x, y, w, h)`), and every element blurs its own rectangle right before sampling it. Several blurred HUD elements can now be visible at once, and draw order no longer decides which one keeps its blur.
- The on-demand blur samples a HUD-free snapshot of the scene taken at the end of the 3D pass instead of the composited frame, so a blurred panel no longer picks up ghost copies of text drawn earlier in the same frame.
- The blur pass clears the scissor stack before computing its region. A leftover scissor from another element used to clamp the blur area, which made `TargetHUD` / `InventoryHUD` blur disappear while a `Notification` was on screen.
- `InventoryHUD` and `ChestStealer` HUD both call `RenderUtil.drawSampledBlur` before drawing their panel, so they share one screen-space blur path.
- `NameTags` moved out of the 3D world pass into the 2D HUD pass. Each tag anchor is projected to screen space once per frame, the panel is drawn with `RenderUtil.drawSampledBlur` (the same path `ChestStealer` HUD uses), and the text is rendered with `SigmaFont` at a size derived from the projected pixels-per-block. Blur no longer ghosts or double-draws, and tags stay crisp at any distance.
- Player list (the Tab overlay) draws a blurred backdrop behind the list when global blur is enabled.
- `TabGUI` blur reverted to the stock `BlurEngine.endBlur()` path.
- Item icons are back on the upstream renderer: `RenderUtil.renderItem` restored to the `SigmaRebase Clear` implementation (flat GUI lighting, `GL_ALWAYS` depth compare, z-scale 0). The reworked lighting variants drew nothing usable and disturbed later HUD draws on some drivers, so the rewrite is rolled back rather than patched further.
- `TargetHUD` animation slowed down (~45%) with larger, longer-lived particles; auto-anchor layout offsets adjusted.
- `Waypoints` nameplate labels draw below the HUD (`@HighestPriority`) with a lighter background.

### GUI

- New `More` module category holding `Maps`, `Bird`, `ToGo` and `Snake`. The jello click GUI builds one panel per category, so the group appears automatically; under classic mode these modules fold into `Others`.
- Keybind Manager: mouse buttons now have their own section under the keyboard (divider plus `Mouse Buttons` header) with `M3` / `M4` / `M5` keys, bound as `-100 - button`.
- The `Add Key` popover anchors to the clicked key and flips above it when it would overflow the panel, instead of landing in the middle of the keyboard and being clipped.
- Removed the non-functional `Keybind` row from the module settings panel.
- Colour picker gained an alpha slider.

### Removed

- `InputFix` and `ImeGuard`. The IME approach never produced typed CJK characters in 1.16, so the module, its tick hook, its registration and the enter/char guards are gone.
- `HandShader` is disabled (unregistered, render call gated off) until the hand overlay is rewritten.
- `HotbarHUD`, replaced by `InventoryHUD`.

### Fixed

- Crash while ticking a player underwater: `NoClassDefFoundError: UnderwaterAmbientSounds$UnderWaterSound` killed the client. The ambient sound path in `ClientPlayerEntity` and `UnderwaterAmbientSoundHandler` is now guarded, so a missing class degrades to silence instead of a crash. The root cause was a stale build output — IntelliJ and Maven both write `target/classes`, and an incremental build can drop classes that were not recompiled; a full rebuild regenerates them.
- Crash when taking an F2 screenshot with OptiFine high-resolution screenshots: the resize-and-redraw branch re-entered the world render. Screenshots now always use the single-pass capture path, and a failure is reported instead of crashing.
- Crash on start-up after enabling a module before the module manager exists.

### Build

- `.run/Sigma Rebase.run.xml` is tracked, so a fresh clone can run `Start` from IDEA without re-creating the configuration.
- `Start` resolves the asset directory in this order: `assetDirectory` environment variable, `run/assets`, `%APPDATA%\.minecraft\assets`, `~/.minecraft/assets`. The README explains how to fill it from the official 1.16.4 install.
- Version bumped to `5.1.0b25pre2`.

# Changelog

All notable changes to this build. Versions follow the upstream `5.1.0bXXpreN` scheme.

## 5.1.0b26pre4 — 2026-12-11

### Combat

- Integrated Southside's AntiFireball, AutoRod, AutoKnockBack, BackTrack, SuperKnockBack, TimerRange and TriggerBot modules. Added Switch and Stuck Criticals modes with attack-scoped item restoration.
- Added Southside's break-only AutoCrystal alongside the existing placement module, now named Crystal Aura, with legacy profile routing. Removed AutoLog, AutoCity and Burrow from registration.
- Improved modern shield autoblock ownership, hand selection and defensive timing; NoSlow keeps an independent Shields switch. Combat and inventory automation yield while AutoGapple owns the hands.

### Movement and player

- Rebuilt BlockFly around Southside Scaffold Telly / Snap / Normal, retaining Sigma's block counter, inventory transactions and tower options. Added placement prediction, movement correction, manual-use suppression and main-hand item spoofing; the source BlockFly toggle is named Blink Fly. Legacy modes and nested settings migrate into the new configuration.
- Added Heypixel options to NoSlow, InvMove and NoFall, plus NoPush, FastWeb, GhostHand, AntiWeb, Stuck and KeyPearl. Updated Strafe's movement handling.
- Reworked Blink with bounded tick-group buffering, optional slow release and threat-based release. Shared incoming replay and freeze handling is owned by one connection/session, with correction, timeout and world-change cleanup.
- Restored SigmaRemap InvMove's AACP and Hypixel switches, text-input protection and session cleanup; Full Silent keeps its chest container active.

### Inventory

- Updated shared item selection, inventory resource limits and hotbar decisions. AutoTools selects usable ToolItem stacks; ChestStealer retains Instant and its existing Jello interface.
- Added AutoTotem's Health mode with absorption and fall-risk checks. Reworked AutoGapple around a bounded offhand double-swap/use cycle, and coordinated totem and inventory actions with hand and replay ownership.

### Rendering

- Added MotionBlur at the world/HUD boundary, with elapsed-time blending, history invalidation and resource cleanup.
- Repaired ESP projection, target filtering, multi-entity rendering and render-state restoration. Restored the vanilla/OptiFine chunk scheduling path.
- Fixed the HUD/screen depth boundary so HUD item models cannot obscure later GUI layers.

### Client and GUI

- Added HackDetector with bounded evidence, notifications and optional status in the existing NameTags.
- Fixed Account Manager skin loading and caching through official profile textures, including slim models and legacy skins. Corrected preview orientation, pointer tracking and render-state restoration.
- Fixed waypoint drag ordering and trash targeting, scrollbar dragging and checkbox interactions. Restored the mode selector's preblurred background and improved Client window transitions.

### Recording

- Improved capture pacing and concurrent clean-world/HUD frame writes, preserving synchronized timestamps under encoder backpressure.
- Added 1 Kbps bitrate increments, broader FFmpeg compatibility and hardware-probe failure details. On Windows x64, missing FFmpeg can be installed asynchronously from a pinned, SHA-256-verified package.
- Added hardware-assisted preview decoding with software fallback and bounded preview image sizes. Recording deletion removes the selected source tracks while retaining completed exports.

### Build

- Made the release packaging script compatible with Windows PowerShell 5.1 and clarified offline Maven dependency requirements.
- Added regression checks for Southside integration, packet replay, inventory cooperation, account skins, motion blur, GUI interactions and recording compatibility.
- Updated Maven, runtime and documented versions to `5.1.0b26pre4`, with matching in-client release notes and previous release history retained.

## 5.1.0b25pre8 — 2026-12-10

### GUI

- Added `Client` and `Spotlight` launcher modules to More, with saved keybinds. Client opens responsive light Jello windows for Content, Chat and Recording, sharing DPI-aware layout and input coordinates.
- Added a Content Store for local and GitHub-hosted configurations, with search, filters, sorting, details, installation tracking and optional visual-setting imports. Scripts remains an unavailable placeholder.
- Moved music titles and scroll fades into a dedicated header component, and changed startup-logo phases to cubic ease-in-out.
- Fixed export settings scrolling so Continue editing remains reachable in very small windows.

### Configurations

- Migrated legacy `sigma5/profiles/*.profile` files into `sigma5/Config/*.json` without deleting the originals. Global UI, keybind, chat and recording preferences stay outside shareable module configs.
- Unified config saves, loads and deletions through shared storage. Online catalogue refreshes and downloads run off the render thread, validate entries and avoid overwriting local files. The initial `client-config` catalogue is empty.
- Added operation notifications for explicit config downloads, saves and deletions; automatic saves and startup loads remain quiet.
- Fixed command argument classification so textual `.config` actions are recognized instead of being rejected as numbers.

### Chat

- Added opt-in IRC World and Party channels, direct messages, grouped contacts, unread counts, per-conversation drafts and connection settings. No server address is built in; saving settings never connects automatically.
- TLS connections verify certificates and hostnames. IRC contacts and settings are separate from combat friends and module configs, and message history stays in memory.
- Added separate Vanilla, World, Party, Friends and Client HUD views. Standard chat input continues to send Minecraft messages; IRC sending is available in the Client chat window.

### Recording

- Added dual-track clean-world and HUD/GUI capture with shared timestamps, GPU scaling, asynchronous PBO readback and bounded reusable frame queues.
- Added a local recording library, preview, trimming, playback-speed controls, kill markers and export. H.264/MP4 is preferred, with hardware and software encoders plus legacy JPEG/MJPEG fallbacks.
- Added persistent capture resolution and frame rate, video bitrate, Start/Stop hotkeys and library-folder settings. Configuration supports up to 3840×2160 and 200 FPS; actual capture depends on game and encoder throughput, and changing the library folder does not move existing recordings.
- Dropped frames retain real capture timing. Completed video indexes are published atomically, interrupted video fragments remain available for recovery, and older JPEG recordings stay readable. Audio capture is not available.
- Added separate Start/Stop Recording notification controls, including saving-in-progress messages and background save failures.

### Rendering

- `TargetHUD` cards now slide and fade reversibly, preserve stable slots and retain a bounded set of outgoing visuals. Nearby fallback selection uses one pass retaining only the nearest required distinct targets.
- Chunk updates and uploads share the frame deadline, prioritize nearby player edits and bound queued work. Cancelled tasks and results from an old world cannot upload into reused sections; complete sections upload before their metadata is committed, with forward progress preserved in late frames.
- ESP uses per-entity render buffers and restores submission state. GUI Blur gates the HUD blur pipeline and invalidates cached coverage when blur settings change.
- Slick texture uploads isolate packed RGB/RGBA buffers from inherited pixel-store offsets, row alignment and unpack PBO bindings, then restore the caller's upload state.

### Combat and movement

- `KillAura` separates CPS-based legacy click modes from explicit modern weapon-cooldown modes, with legacy-setting migration and timing resets.
- Added `No Hit Delay` to remove the client missed-click penalty while preserving screen, focus, item-use and click-event guards.
- Full Silent hides the chest interface while keeping its container active, so `InvMove` continues to own movement and buffered clicks.

### Build

- Release jars retain `.mcassetsroot` markers and include JelloPrelauncher bootstrap classes and artwork, fixing missing-resource and bootstrap startup failures.
- Added standalone regression checks for Client UI, config storage and imports, IRC chat, recording, operation notifications, TargetHUD motion and chunk scheduling.
- Updated Maven, runtime and documented versions to `5.1.0b25pre8`, with matching in-client release notes and the pre6 history retained.

## 5.1.0b25pre6 — 2026-12-06

### GUI

- Added persistent 100%, 150%, 175% and 200% DPI scaling. Layout, mouse input and framebuffer coordinates use the same scale, and compact options keep the DPI selector reachable in small windows.
- Unified component transforms, clipping and inherited opacity so animated dialogs, the Keybind Manager, Maps and ToGo draw and accept clicks in the same coordinate space.
- UI animations now share a monotonic frame clock and reverse smoothly without jumping when their direction changes.
- Unified text measurement and rendering with Unicode font fallback. Text fields now share one layout for the caret, selection and mouse hit testing, and editing respects Unicode code-point boundaries.
- Added a one-shot animated Sigma Production startup logo, with clipping and scaling for narrow windows.
- Fixed Classic checkbox animation to use the actual two-frame sprite sheet.

### Rendering

- Corrected regional HUD blur coverage, clipping and the sampling margin between blur passes. Scene changes invalidate old coverage, and blur restores the caller's framebuffer, texture, depth, blend and scissor state.
- `TargetHUD` now offers Normal and Simple Jello styles, an optional grid of up to six targets, independent health and animation state per target, combat progress and saved chat-drag positioning. Normal single-target cards retain the FollowTarget option.
- `InventoryHUD` draws slot backgrounds, item models and count/durability overlays in separate passes, preventing depth and lighting state from hiding icons or labels.
- The Tab player list now animates open and closed, with blur covering the complete header, list and footer and following the animated transform.
- `HandOutline` captures only submitted hand geometry into private colour/depth buffers, avoiding world silhouettes and duplicate hand animation callbacks. Trails reset on world changes and use elapsed-time fading.
- Added `Rain Effects` with client rain streaks, configurable wet-ground reflections, puddles, rain and player ripples, HUD droplets and held-item wetness. Wet surfaces refresh after nearby block edits.

### Combat

- Rebuilt `KillAura` with box-based attack reach, separate scan and wall ranges, stable target tracking, tick-based target switching, bounded aiming and protocol-aware autoblock.
- Reworked `AntiKnockBack` with JumpReset and AttackReduce modes, client-thread velocity handling and correction pauses. Removed Legit; unsupported historical modes, including Prediction, now remain as inactive presets that preserve saved settings.
- Reworked `AutoClicker` and aim assistance around game-tick input and configurable aiming constraints. `BowAimbot` trajectories account for bow charge, arrow physics, target movement and intervening entities.
- `AntiBot` now requires explicit bot evidence. `Teams` supports scoreboard, name-colour, prefix and dyed-armour matching without treating missing colours as a team match.
- Hardened crystal and anchor combat with stricter damage/reach checks, difficulty-aware explosion estimates and block-state confirmation. `AutoPush` and `PistonCrystal` use staged plans with bounded retries and restored item selection.

### Inventory

- Rebuilt `InvManager` around a shared inventory policy that keeps useful equipment and resources, applies custom hotbar layouts and resource limits, and replans after each completed action.
- Rebuilt `ChestStealer` to rank useful loot against owned equipment, replan after every move, respect start/click/close delays and support bounded instant looting with optional hotbar and inventory management.
- Improved equipment selection and swap restoration, made `AutoTotem` use a single-transaction offhand swap, refined splash-potion selection and corrected mushroom-stew refilling.

### Movement

- Reworked `Fly` and `Speed` around Rise 6.9.5 mode registries, with per-mode controls, legacy profile migration and cleanup of queued packets and movement state when modes or sessions change.
- Rebuilt `BlockFly` as a unified Normal/Expand scaffold with predicted placement, silent movement correction, intelligent block selection, hotbar spoofing and Motion/Pulldown towers. Compatible settings migrate from the removed legacy modes.
- Reworked `InvMove` with six selectable profiles, window- and session-aware click buffering, and movement input that yields to text fields and recipe search.
- Rebuilt `ToGo` routing around bounded walk, bridge and flight searches, ordered waypoint tracking, live collision/footing checks and replanning when terrain changes or progress stalls.
- Added configurable ground/air `Strafe` strength, speed-bounded `TargetStrafe` planning and collision-checked `ClickTP` paths with an exact final destination.

### Protocol compatibility

- Updated ViaVersion and ViaBackwards to 5.12.3 and ViaRewind to 4.2.0; added ViaAprilFools 4.2.4 and ViaLegacy 3.1.0.
- Locked the target protocol per connection and synchronized real input, horizontal-collision flags and tick-end packets with the native client tick. Corrected movement-stream initialization, repeated-look ground state, legacy heartbeats and session resets.
- Added target-version movement physics for legacy collision shapes, water currents and soul sand, plus modern input normalization, residual-motion thresholds, sprint rules and step-up collision handling.
- Added extended-height world handling for supported 1.18+ targets, preserving extra chunk sections and lighting before translation and extending world, chunk and render bounds to Y -64 through 319.

### Client

- Classic and Jello keep separate keybinds and profile selections, migrate legacy settings and save the outgoing mode before disabling its modules and event listeners.
- Switching modes now cancels music playback, network streams, cover processing and lyric workers, preventing stale background work from restarting Jello music or updating its artwork.

### Build

- Version bumped to `5.1.0b25pre6`.

## 5.1.0b25pre2 — 2026-11-29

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
- `HandShader` re-enabled after the hand overlay rewrite: the vanilla hand buffer is flushed before the pass, the overlay uses `GL_ALWAYS` depth, and Fill / Outline / Both are available again.

### GUI

- New `More` module category holding `Maps`, `Bird`, `ToGo` and `Snake`. The jello click GUI builds one panel per category, so the group appears automatically; under classic mode these modules fold into `Others`.
- Keybind Manager: mouse buttons now have their own section under the keyboard (divider plus `Mouse Buttons` header) with `M3` / `M4` / `M5` keys, bound as `-100 - button`.
- The `Add Key` popover anchors to the clicked key and flips above it when it would overflow the panel, instead of landing in the middle of the keyboard and being clipped.
- Removed the non-functional `Keybind` row from the module settings panel.
- Colour picker gained an alpha slider.

### Removed

- `InputFix` and `ImeGuard`. The IME approach never produced typed CJK characters in 1.16, so the module, its tick hook, its registration and the enter/char guards are gone.
- `HotbarHUD`, replaced by `InventoryHUD`.

### Fixed

- Crash while ticking a player underwater: `NoClassDefFoundError: UnderwaterAmbientSounds$UnderWaterSound` killed the client. The ambient sound path in `ClientPlayerEntity` and `UnderwaterAmbientSoundHandler` is now guarded, so a missing class degrades to silence instead of a crash. The root cause was a stale build output — IntelliJ and Maven both write `target/classes`, and an incremental build can drop classes that were not recompiled; a full rebuild regenerates them.
- Crash when taking an F2 screenshot with OptiFine high-resolution screenshots: the resize-and-redraw branch re-entered the world render. Screenshots now always use the single-pass capture path, and a failure is reported instead of crashing.
- Crash on start-up after enabling a module before the module manager exists.

### Client

- Account Manager now supports all Elara account types: offline, Microsoft web login, Cookie header login, Minecraft access token and Microsoft refresh token. The Jello Add Alt dialog has separate `Cookie` and `Token` fields and no longer needs a separate offline button.
- Account identity is matched by UUID first, so multiple token accounts no longer overwrite each other; `authType` is persisted in `alts.json` and inferred for older accounts.
- Added `Prediction` anti-knockback mode: it queues only the player's `SEntityVelocityPacket` and the matching transaction packet, releases them on yaw alignment, landing or timeout, and keeps an optional jump prediction and horizontal multiplier.

### Build

- `.run/Sigma Rebase.run.xml` is tracked, so a fresh clone can run `Start` from IDEA without re-creating the configuration.
- `Start` resolves the asset directory in this order: `assetDirectory` environment variable, `run/assets`, `%APPDATA%\.minecraft\assets`, `~/.minecraft/assets`. The README explains how to fill it from the official 1.16.4 install.
- Version bumped to `5.1.0b25pre2`.

# Standalone regression checks

These checks exercise combat timing and DPI coordinate logic without starting Minecraft, OpenGL, or a server. They use `main` methods and explicit assertions, so they do not require JUnit and are not automatically executed by Surefire.

Use a JDK 17 or newer for both Maven and Java:

```powershell
mvn -DskipTests test-compile
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.killaura.CombatTimingCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.util.client.render.DpiScaleTest
```

On Linux/macOS, replace the classpath separator `;` with `:`. `mvn -o` can be used when the build dependencies are already cached.

- `CombatTimingCheck` covers all fixed rates from 1–20 CPS, stable delay queries, randomized bounds, reversed/invalid settings, fractional tick remainder, long stalls, idle resets, and monotonic clock wraparound.
- `DpiScaleTest` covers all four DPI choices, 2560×1600 logical sizes, input/render coordinate agreement, native framebuffer multipliers, resized windows, restored draggable panel positions, and small-window DPI menu bounds.

These checks complement compilation. Real server-side damage mitigation and OpenGL presentation still need an in-game check on the target protocol and display.

## Via movement packet regressions

These checks also require the runtime dependencies on the classpath. Use JDK 17 for the offline Via replay (it installs a SecurityManager which rejects sockets/DNS):

```powershell
mvn -o -DskipTests test-compile
mvn -o org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath '-Dmdep.outputFile=target/via-classpath.txt' '-Dmdep.includeScope=test'
$deps = [System.IO.File]::ReadAllText((Join-Path $PWD 'target/via-classpath.txt')).Trim()
$cp = "target/test-classes;target/classes;$deps"
java -cp $cp net.minecraft.network.MovementPacketStreamCheck
java -cp $cp de.florianmichael.viamcp.fixes.ViaMovementBridgeCheck
java -cp $cp net.minecraft.entity.ModernMovementPhysicsMathTest
```

The stream check validates native packet serialization, duplicate-look ground state, heartbeat rotation, independent connection history, reset and riding sentinel behavior. The bridge check runs actual native-754 Via paths and the production codec/platform tick, validating modern input, all four movement flag layouts, real tick ordering, configuration recovery, collision snapshot cleanup, riding/dismount state and EMPTY input resynchronization when replacing the native player. It creates an isolated temporary Via configuration and does not open sockets or initialize Minecraft/OpenGL.

`ModernMovementPhysicsMathTest` covers movement thresholds, diagonal input normalization, minor collision angles, complete voxel-coordinate step candidates (including planes removed by box merging), and corner collision order for 1.8, 1.12.2, 1.13.2, 1.14, native 1.16.4 and 1.21.5. The former attack reservation and movement-boundary auto-block gates have been removed; combat uses the shared protocol-aware attack helper.

## Combat support regressions

After `test-compile`:

```powershell
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.support.CombatMathCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.killaura.RiseKillauraPacketOrderCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.antikb.AntiKnockbackPolicyTest
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.CombatSupportAlgorithmsTest
```

`AntiKnockbackPolicyTest` checks signed packet scaling, fallback motion, additive explosion impulses, delayed impulse ordering/capacity/reset, damage evidence, jump cooldown and finite attack-reduction budgets. `CombatSupportAlgorithmsTest` checks click cadence, neutral initial bot evidence and decay, critical packet patterns, finite WTap recovery and conservative damage observations.

`CombatMathCheck` checks box-surface reach (including eyes inside the box), wrapped turns without overshoot, bow draw speed, unreachable trajectories, and independently replays arrow movement with drag/gravity, inherited player velocity and moving targets. It also covers target locks across list reordering, invalidation, empty worlds, mode changes, timed switching and cycling only after an attack. It requires no Minecraft initialization or runtime libraries.

In-game checks are still required for actual damage, combined module behavior, shield animations, friendly entities obscuring a target, target-protocol behavior, bow inaccuracy/water/collisions and teleport-route acceptance.

## Click-delay regressions

After `test-compile`, include the runtime dependencies in `$cp` as described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.module.impl.combat.NoHitDelayCheck
java -cp $cp com.mentalfrostbyte.jello.module.impl.combat.killaura.ClickTimingCheck
```

`NoHitDelayCheck` drives the production `Minecraft.clickMouse` and held block-input paths with recording fixtures. It checks vanilla behavior while disabled or unregistered, immediate removal of an existing ten-tick miss penalty, repeated air clicks followed by an entity attack on 1.8 and 1.16.4, disable restoration, screen/loading/focus suppression, item-use guards and click-event cancellation. It does not start a game, create a window or connect to a server. No Hit Delay changes the client's missed-click penalty; server damage immunity and weapon damage remain server-controlled.

`ClickTimingCheck` exercises KillAura's production timing policy, profile migration and real mode-setting serialization. Normal/1.8/Hit Select use Min/Max CPS without querying the weapon cooldown, even when an imported profile retains `Cooldown=true`; only explicit 1.9+ modes wait for full weapon cooldown. It covers fixed 1–20 CPS, ranged/reversed bounds, modern weapon intervals independent of CPS, legacy aliases and missing-mode imports, explicit mode precedence, and timing resets after settings/profile changes. The old `Cooldown` field is read only when importing profiles that predate `Click Delay Mode`; the retired switch is no longer shown in either interface.

## BlockFly scaffold regressions

Use JDK 17 and include runtime dependencies for the checks that load Minecraft data or the event bus:

```powershell
mvn -o -DskipTests test-compile
mvn -o org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath '-Dmdep.outputFile=target/blockfly-classpath.txt' '-Dmdep.includeScope=test'
$deps = [System.IO.File]::ReadAllText((Join-Path $PWD 'target/blockfly-classpath.txt')).Trim()
$cp = "target/test-classes;target/classes;$deps"
$java = Join-Path $env:JAVA_HOME 'bin/java.exe'
& $java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.movement.blockfly.ScaffoldPlacementStateCheck
& $java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.movement.blockfly.ScaffoldBlockSelectionCheck
& $java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.movement.blockfly.BlockFlySlotPacketCheck
& $java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.movement.blockfly.BlockFlyIntegrationCheck
```

`ScaffoldPlacementStateCheck` covers grounded height and Same Y, negative coordinates, delay boundaries, candidate scoring, mouse-step alignment and angular-speed limits, invalid rotation parameters, and connected Expand grid traversal from fractional positions, including the horizontal cells crossed at diagonal corners.

`ScaffoldBlockSelectionCheck` covers the ordered block preference chain (favourable, solid, full cube, walking properties, hardness, stack size), legal fallback blocks, and forbidden falling/TNT/cobweb/portal blocks. It initializes data registries without starting Minecraft or rendering.

`BlockFlySlotPacketCheck` drives the production slot transactions and event bus with a recording controller/network. It covers None/Switch/Spoof/LiteSpoof, one event/packet per accepted change, final cancellation and retry, user selections, pause/disable restoration, restoration cancellation, mode changes, placement failure/exception cleanup, and disabled ToGo-style calls.

`BlockFlyIntegrationCheck` exercises production Normal/Expand target search and voxel ray traces in an in-memory world. It covers flat setting serialization and migration from old Scaffold/LiquidBounce/BlockFly arrays, explicit flat-value precedence, build-height-independent rotation state, placement only after an accepted movement generation with position/rotation, target/usability rechecks after submission, actual support-face hits in all rotation modes, Normal stopping on supported ground instead of filling a surrounding ring, single-column straight bridging across positive/negative coordinates, prediction boundaries, live rotation-mode changes, held submitted rotations between placements, diagonal and underfoot Expand fallback, rejection of ray misses in Normal/Expand/Down, rotation limits based on submitted movement, movement correction with/without global Movement Fix, world/disconnect cleanup, slot-cache invalidation, Timer ownership, Down/Safe Walk, Pulldown and sprint suppression. Stabilized retains a usable ray or horizontal look, Center always aims at face centers, and Nearest Rotation evaluates samples without reusing Stabilized's early return. Its usability predicate and final placement action are recording fixtures; actual block-item context/collision prediction, HUD rendering, server acceptance and combined movement physics require an in-game check.

BlockFly directly owns its settings and events. It no longer has a `Type` selector or child modules; saves contain only flat `options`. Legacy top-level item/picking settings and compatible nested scaffold settings are read during migration. Removed server-specific tower names load as the new default `None`. Normal/Expand and Motion/Pulldown are implemented inside BlockFly, with no legacy mode dispatcher.

On the verified Windows environment, Maven needed a smaller initial heap because the default JVM reservation failed. The build succeeded with session-local `MAVEN_OPTS='-Xms32m -Xmx768m -XX:+UseSerialGC -XX:ReservedCodeCacheSize=64m -XX:CompressedClassSpaceSize=128m'`.


## Inventory and chest regressions

Use JDK 17 after `test-compile`, with the dependency classpath (`$cp`) described above:

```powershell
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.item.InventoryDecisionCheck
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.item.InventoryPolicyCheck
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.item.InventoryClickReplayCheck
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.item.InvManagerCheck
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.player.InvMoveCheck
java -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.item.ChestStealerCheck
```

`InventoryPolicyCheck` checks the shared Southside-style best-item decisions, armour and bow scoring, resource limits, stable hotbar layout over the whole inventory, and logical player slots when a chest is open. It uses real item stacks and inventories without starting Minecraft.

`InventoryClickReplayCheck` serializes production click packets and replays them against an independent real player container. It checks every click mode, both compatibility flags, result-stack validation, slot/cursor parity, and reproduces the rejected-THROW/locked-container Fake Armor failure. `InvManagerCheck` drives actual manager and armor actions through a recording connection. It covers one action per tick, FakeInv protocol gating, window and cursor guards, AutoArmor/AutoTotem cooperation, NBT-aware refill and depleted-stack memory, full-inventory offhand swaps and cursor recovery after an interrupted multi-click action.

`InvMoveCheck` drives the six Rise-style modes with deterministic keyboard, clock, packet, and container fixtures. It checks movement-key ownership (including chat/text/ClickGUI protections), bounded FIFO replay of real click transactions, mode/window/world/connection boundaries, packet cancellation ownership, sprint-state synchronization, and Watchdog timing/speed/prediction behavior.

## HUD blur regressions

After `test-compile`, use the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.util.game.render.HudBlurMathCheck
java -cp $cp com.mentalfrostbyte.jello.util.game.render.HudBlurGlCheck
```

`HudBlurMathCheck` checks scene invalidation, replacement of the current output region, strict pixel coverage, offscreen clipping, overflow, the horizontal-pass halo needed by the vertical pass, and Tab animation projection across GUI scales and window sizes. It does not initialize Minecraft or OpenGL.

`HudBlurGlCheck` requires a working OpenGL 3.0+ desktop driver and GLFW natives. It creates a hidden window, compiles the actual HUD blur fragment and vertex resources, and compares regional results to a fullscreen reference over multiple scene colors, transparent/opaque/mixed alpha, unrelated previous framebuffer contents, and screen edges. It also verifies that removing the sampling halo reproduces a detectable rendering error. It does not start Minecraft, connect to a server, or change game settings.

In-game checks remain useful for combined HUD modules, Tab open/close, display resizing, resource reloads, OptiFine shaders, damage/healing flashes, poison/wither/absorption, low food/air, and mounted health. These checks do not measure FPS.

## GUI drawing context regressions

After `test-compile`, use the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.gui.ComponentContextCheck
java -cp $cp com.mentalfrostbyte.jello.util.client.render.ui.MapViewportCheck
java -cp $cp com.mentalfrostbyte.jello.util.client.render.ui.UiShapeGlCheck
java -cp $cp com.mentalfrostbyte.jello.util.client.render.ui.UiManualDrawGlCheck
```

`ComponentContextCheck` checks the legacy Alert opening/closing curves, content-only zoom, ToGo panel slide inheritance, and transformed component hit/clip bounds without creating a Minecraft instance or an OpenGL context. `MapViewportCheck` covers map projection, pointer inversion and dragging across DPI scales.

`UiShapeGlCheck` and `UiManualDrawGlCheck` require a desktop compatibility OpenGL driver and GLFW natives. They use hidden windows to check actual shader pixels, rounded stencil masks, nested component transforms, opacity inherited exactly once, clipping, exception recovery, and raw RGB upload state. They do not start Minecraft. In-game verification is still useful for the complete maps, modal dialog and ToGo screens.

## Jello TargetHUD regressions

Jello's `TargetHUD` supports `Mode: Normal` (the legacy default) and `Simple Jello`. Enable `Multi Show` to display up to six live targets in stable screen-space slots. Each card slides in from its column's side over 280 ms and slides out over 220 ms, with a reversible fade when a target returns during its exit. Unloads and capacity replacements can finish a visual exit without remaining in the live target model; at most six additional outgoing visuals are retained. Column and scale changes ease the slot positions, and blur, content and particles use the same prepared frame coordinates. Normal retains its single-target `FollowTarget` option; multi-target and Simple Jello positioning stay in screen space.

The HUD prioritizes active combat sources, then crosshair/nearby candidates; `Crystal Priority` changes the primary source order. `Range` and `Players Only` apply to crosshair/nearby candidates, which also respect AntiBot. Nearby fallback scans entities once and keeps only the nearest required distinct UUIDs; a valid priority target plus a full combat roster skips the scan. When the primary combat reference has become invalid, the nearest fallback still receives its original primary position before filling the remaining combat slots. Active combat sources retain their own selection rules with a 32-block HUD safety limit. `Keep Last` retains lost live targets for 1.5 seconds before the exit starts. Open chat to drag the entire grid; position is saved on release.

Use JDK 17 after `test-compile`, with the dependency classpath (`$cp`) described above. These are standalone `main` checks, not automatic Surefire tests:

```powershell
java -cp $cp com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudModelCheck
java -cp $cp com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudMotionCheck
java -cp $cp com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudIntegrationCheck
java -cp $cp com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.SimpleJelloGlCheck
java -cp $cp com.mentalfrostbyte.jello.util.game.render.HudBlurMathCheck
java -cp $cp com.mentalfrostbyte.jello.util.game.render.HudBlurGlCheck
```

`TargetHudModelCheck` exercises the production UUID roster, independent health/damage/intro state, stable slot reuse, capacity eviction, single/multi transitions, retained-target expiry, resets, clock boundaries, invalid values, and viewport-constrained layout. `TargetHudMotionCheck` covers both designs' side in/out, unloaded-card retirement, interrupted exits and UUID reappearance, frame-rate-independent motion, stable source reordering, responsive layouts, synchronized coordinate queries, keep-last timing and bounded rapid replacements; it has no game or OpenGL dependencies. `TargetHudIntegrationCheck` drives the production module's target selection and lifecycle with in-memory entities, including configuration migration, combat-source priorities, one-pass bounded nearby selection, reversed iteration, nearest UUID deduplication, range, AntiBot, unloads and stale disabled sources.

`SimpleJelloGlCheck` requires a working compatibility OpenGL desktop driver and GLFW natives. It uses a hidden window to exercise the production card/rounded-avatar renderer and actual sampled Jello Blur path against a prepared texture, checking inherited presence, transformed sampling, independent masks and GL state restoration. `HudBlurGlCheck` separately validates the actual Jello blur shader convolution. These checks do not start a Minecraft game or connect to a server.

For an in-game visual pass, check six simultaneous targets, long/non-ASCII names and skins, damage/healing, trap/anchor progress changes, chat dragging, DPI/Scale changes, resizing, blur disabled or unavailable, F1, world changes and re-enabling the module. The automated checks do not verify live OptiFine shader-pack interaction or server gameplay.

## Rain wet-reflection regression

After `test-compile`, use the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.module.impl.render.rain.WetReflectionGlCheck
java -cp $cp com.mentalfrostbyte.jello.module.impl.render.rain.RainBlockWatcherCheck
```

`WetReflectionGlCheck` uses a hidden compatibility OpenGL window. It compiles and links the production snapshot and SSR shaders, checks depth-copy values, validates inverse-projection math, and renders synthetic colored objects into the wet-surface reflection. It covers crossing refinement, next-frame refresh, foreground rejection, sparse puddles, zero coverage, world-space anchoring, hidden surface layers, back faces, and the production composite's preservation of scene detail, alpha and depth. Reflection color is capped at 1280×720 while depth stays at native resolution; rays use up to 40 march steps and 5 refinement steps over a default 64-block extent. It does not start Minecraft or invoke a Maven build itself.

`RainBlockWatcherCheck` covers the block-edit bridge that backs instant wet-surface updates: one edit invalidates its 3x3 column neighbourhood (the neighbourhood matters because surface exposure and the one-column eave fringe sample neighbouring heightmaps), repeated edits collapse, revision bookkeeping advances only for accepted edits, and the production module consumes the whole set on its next pass while keeping derived heights invalidated.

`World#onBlockStateChange` feeds `RainBlockWatcher` on the client. `RainEffects` drains it in both the tick and the 3D render pass, prioritizes affected columns (up to 4096 per pass), rebuilds the merged ground rows, and then captures the reflection snapshot. Ordinary block edits update the wet film in the same frame; larger batches retain their remaining work. Periodic scans process up to 1024 columns per tick, nearest first, to avoid scanning the full maximum-distance circle in one frame.

`Puddle Coverage` defaults to 0.35 and `Ground Opacity` to 0.45; saved opacity choices are preserved. The mask leaves dry gaps and has no whole-ground reflective baseline. The Fabulous path restores world depth from the translucent target after its final color blit, so the late rain pass has usable occlusion. Secondary views that skip the custom rain event retain native precipitation. Live checks are still needed for Fabulous, RearView, shader packs, glass/water, camera bobbing and representative world scenes; the standalone fixtures do not measure in-game FPS.

## Checkbox sprite-sheet regressions

After `test-compile`, run:

```powershell
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.gui.base.elements.impl.image.types.SpriteSheetLayoutCheck
```

`SpriteSheetLayoutCheck` validates the actual 32×18 checkbox atlas as two 16×18 frames, row-major offsets, and rejects invalid/undersized sprite sheets before rendering.

## Recording GPU capture and codec regressions

Use JDK 17 after `mvn -o -DskipTests test-compile`, with the dependency classpath (`$cp`) described above:

```powershell
& "$env:JAVA_HOME/bin/java.exe" -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.module.impl.gui.jello.MoreScreenEntriesCheck
& "$env:JAVA_HOME/bin/java.exe" -Xms16m -Xmx256m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.util.client.recording.RecordingBackendCheck
& "$env:JAVA_HOME/bin/java.exe" -Xms16m -Xmx512m -XX:+UseSerialGC -cp $cp com.mentalfrostbyte.jello.util.client.recording.GpuCaptureGlCheck
```

`MoreScreenEntriesCheck` covers the Client and Spotlight entries in More, one-shot launch state, search, saved module bindings and existing holder bindings. `RecordingBackendCheck` exercises the legacy JPEG library, bounded writer, clip timing, recovery and exact AVI exports without a game or external codec. `GpuCaptureGlCheck` needs desktop OpenGL 3.0 plus sync support and GLFW natives; it checks real PBO transfers, GPU scaling/vertical flip, BGRA colors, matched clean/HUD timestamps, bounded buffer admission/reuse, state restoration and resource cleanup. A test may wait for a synthetic GPU fixture; production uses a shared-context background worker for fence waits and pixel copies, keeping those waits off the normal render path.

FFmpeg integration checks use an isolated executable supplied by `-Dsigma.ffmpeg=<absolute path>` or `SIGMA_FFMPEG`. Hardware availability must be established by a real encode with the current driver, dimensions, frame rate and concurrent track count. Configuration accepts up to 3840×2160 and 200 FPS; tests do not promise that a particular GPU sustains dual-track 4K/200 FPS during Minecraft gameplay. Live measurements remain necessary for game FPS, encode utilization, shader packs, resizing/minimizing, source bandwidth and long recordings.

## Recording settings and operation notifications

After `mvn -o -DskipTests test-compile`, use JDK 17 and the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.util.client.recording.RecordingSettingsCheck
java -cp $cp com.mentalfrostbyte.jello.util.client.recording.RecordingServiceSettingsCheck
java -cp $cp com.mentalfrostbyte.jello.managers.NotificationOperationsCheck
```

`RecordingSettingsCheck` covers UTF-8 atomic preferences, independent recovery of invalid fields, source dimensions/frame rates, all encoder bitrate arguments, and legacy constructors. Passing an isolated FFmpeg executable path as the main class's final argument also encodes real dual-track footage at different bitrates. `RecordingServiceSettingsCheck` exercises persisted settings through new service instances, switching between real synthetic libraries, Unicode directories, failed directory/preferences writes, recording/export locks, and the production hotkey handler (repeat, text screen, focus and unbound guards, actual writer stop). These checks do not open a game or access saved user configurations.

`NotificationOperationsCheck` exercises the actual operation APIs, per-category and master switches, settings serialization and silent loading, client-thread dispatch and duplicate merging, and explicit command saves/deletions versus quiet automatic saves. `RecordingCanvasGlCheck` additionally checks the production Settings controls, custom bitrate validation, key capture/cancel/clear, Unicode directory input, modal input isolation, and clipped inputs in the smallest viewport. It requires desktop OpenGL and GLFW natives as described below.

## Chunk rendering scheduling regressions

After `test-compile`, run with JDK 17:

```powershell
java -Xms16m -Xmx128m -XX:+UseSerialGC -cp "target/test-classes;target/classes" net.minecraft.client.renderer.chunk.ChunkRenderSchedulingCheck
```

`ChunkRenderSchedulingCheck` exercises the production admission queue, upload queue and monotonic deadline helpers without Minecraft, OpenGL, runtime libraries or network access. It covers nearest-first priority, capacity accounting before the worker mailbox runs and while builders await upload, concurrent producers, repeated cancellation/replacement, world reset/shutdown, late cancellation before GPU work, fixed-builder draw-state order, complete-section upload units, exceptional futures and nanoTime wraparound.

Normal rendering now applies the caller's frame deadline to both chunk uploads and update scheduling. Nearby player edits join the prioritized budgeted update phase; background compilation admits bounded work and cancelled results cannot upload into a reused section or a replacement world. All layers of a section upload together before its metadata is committed. At least one upload and one update attempt can progress in a late frame; a single large rebuild or section upload is indivisible and can exceed the deadline. OptiFine's explicit pause path retains its full drain. These checks verify scheduling and lifecycle correctness, not in-game FPS. Live checks remain necessary for fast travel, mass block edits, render-distance changes, extended-height worlds, translucency, resource reloads and shader packs.

## Light Jello Client UI regressions

After `mvn -o -DskipTests test-compile`, use the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreModelCheck
java -cp $cp com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCanvasGlCheck
java -cp $cp com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.chat.ChatScreenGlCheck
java -cp $cp com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording.RecordingCanvasGlCheck
```

The Client apps share the Maps window geometry (up to 850×550 logical pixels), light surfaces, blue accents, Helvetica Neue typography, content opening transform and clipped pointer coordinates. The GPU checks require a desktop compatibility OpenGL driver and GLFW natives. They draw the production components into hidden framebuffer targets and save PNG readbacks and reports under `target/store-canvas-gl-check`, `target/chat-screen-gl-check`, and `target/recording-canvas-gl-check`.

`StoreModelCheck` covers the real catalogue, preferences and responsive bounds. `StoreCanvasGlCheck` exercises actual light pixels, font loading, catalogue filters, installation/apply dispatch, transformed input, scroll clipping and compact dialogs. `ChatScreenGlCheck` covers drafts, focus, dialogs, channel navigation, transcript scrolling, connection/JOIN gating and sending through an isolated loopback IRC fixture. `RecordingCanvasGlCheck` uses temporary synthetic footage to exercise library filters, rename, windowed clip editing, timeline controls, export options, dialog input isolation and short viewport scrolling. These checks do not start a Minecraft game, access saved user configurations, or contact a public IRC server. A live game remains useful for reviewing the world blur, recording capture and overall display appearance.

## Slick texture upload regressions

After `test-compile`, use JDK 17 and the dependency classpath (`$cp`) described above:

```powershell
java -cp $cp org.newdawn.slick.opengl.renderer.SlickTextureUploadGlCheck
```

`SlickTextureUploadGlCheck` requires a desktop compatibility OpenGL driver and GLFW natives. It uploads actual `BufferedImageUtil` textures and direct Slick subimages in a hidden window, checking exact RGBA/RGB readback, tightly packed six-byte RGB rows, inherited row lengths/skips/alignment and unpack PBOs, preserved buffer bounds, allocation-only uploads, and state restoration after success, GL rejection and a Java exception. The first case safely detects the old stride bug within the source allocation; hazardous inherited states run only after that case passes. It does not start Minecraft or access game settings. The production uploader temporarily isolates packed Slick buffers from Minecraft's pixel unpack state and restores the caller's values afterward.

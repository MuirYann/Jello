# Rise 6.9.5 Flight native port notes

Reference inspected: `Rise-6.9.5-6.9.5/src/main/java/com/alan/clients/module/impl/movement/Flight.java`, every registered class under its `flight` subtree, and the called `MoveUtil`, `DamageUtil`, `BadPacketsComponent`, `BlinkComponent`, `PacketQueueComponent`, `SmoothCameraComponent` and relevant `PlayerUtil` methods. This is a source-behavior port, not evidence that any current anticheat/server accepts the patterns.

## Architecture and compatibility

`Fly` retains `ModuleWithModuleSettings` because `CakeEater` casts to that API, the GUIs enumerate `moduleArray`, and the manager calls its lifecycle methods. Its 35 children are empty `Module` descriptors, not old `fly/*` instances. They declare no event methods or child settings. Only `Fly` declares `EventTarget` methods and dispatches to one `RiseFlightEngine`; the Method-key/getDeclaredMethods EventBus therefore does not lose handlers to repeated mode instances. Old `fly/*` sources remain untouched and unregistered by Fly.

The canonical selector is the flat `Mode`. `Type` get/set remains a compatibility alias, and profile loading migrates old `Type`/`sub-options`, with explicit flat settings winning over nested values. Parameters are flat and prefixed by their registered label, including separate settings for the three duplicate labels. `Cubecraft` maps to `CubeCraft` and old `NCP` to `Old NCP`; unsupported pre-port Sigma mode names load as the default Vanilla, rather than pretending they are Rise modes. Saving removes `sub-options`. Numeric profile values are bounded before lifecycle activation.

## Registered behavior map

| Registered label | Reference class | Implemented observable behavior |
| --- | --- | --- |
| Vanilla | VanillaFlight | Key-controlled vertical motion; native strafe friction; 10-block vector cap; no sneak slowdown |
| Matrix | MatrixFlight | Jump/fall launch, velocity-age lift, first correction confirm/position/jump, second correction disable, timed speed burst |
| Matrix High Jump | MatrixHighJumpFlight | Optional four-jump setup, hurt-triggered sustained height, correction-time motion capture and next full movement restoration |
| Matrix Damage | MatrixDamageFlight | Optional setup jumps, damage gate, speed/timer budget, motion-Y branches, duration disable and three no-event disable packets |
| Grim 1.9-1.18.1 | Grim191181Flight | Ground report on falling, frozen motion reports, local-velocity interception and one additive glide impulse |
| Grim 2 | Grim2Flight | First local velocity enables bounded transaction hold; entity interaction/correction/disable releases it |
| Grim 3 | Grim3Flight | Native START_FALL_FLYING on each airborne motion POST |
| Watchdog Prediction | WatchdogPredictionFlight | Initial ground jump, boost after air tick 5, camera bobbing and alternate reported Y +100 |
| Watchdog Prediction 2 | SlimeNCPFlight | Explicit reference duplicate of Slime NCP |
| Watchdog 2 | Watchdog2Flight | Velocity-age horizontal/vertical adjustments, native friction increment, air-tick landing disable |
| MiniBlox | MiniBloxFlight | Slow timer, same-height nearest solid clipping, collision-edge nudge/position packet, air platform, fast key flight |
| Vulcan 2 | Vulcan2Flight | Transaction delay, minimum speed and diagonal adjustment, distinct three-tick descent pattern |
| Air Walk | AirWalkFlight | Air collision platform after sustained ground state, released while sneaking |
| Old NCP | OldNCPFlight | Alternating random reported-height jitter, zero vertical motion, allowed-distance friction and tiny retained horizontal motion |
| Funcraft | FuncraftFlight | Ground reports and staged launch/decaying horizontal flight, collision/input termination state |
| SkyCave | SkyCaveFlight | Separate staged launch, damage speed, decay and periodic downward move |
| Latest NCP | LatestNCPFlight | Normal under-block launch/decay and separate Clip three-packet/correction/timed-speed sequence |
| Verus | VerusFlight | Fast submode, sprint, ground/air speeds, periodic upward move and air platform |
| Block | BlockFlight | Hotbar block spoof, native use-on-block beneath air, nearby-block jump cadence |
| MMC | MMCFlight | Ground-only 2.5-block clip setup, slow timer, queued native movement/transactions, one ignored position correction |
| Buffer Abuse | BufferAbuseFlight | Key flight, distance-threshold report suppression, guarded idle-packet suppression |
| Zone Craft | ZoneCraftFlight | Ground-only activation; freeze reported origin while actual horizontal motion uses speed 3 |
| Slime NCP | SlimeNCPFlight | Disable Speed, auto jump, three-phase motion save/freeze/restore and saved-motion disable restoration |
| Air Jump | AirJumpFlight | Height-tracking air collision platform and ground auto-jump |
| CubeCraft | CubeCraftFlight | Separate three-packet damage initialization, then threshold flight/idle suppression |
| MineLand | MineLandFlight | Fixed origin return each third tick, directional reported offsets, correction ignore until strong upward velocity, then slow timer |
| Vulcan (Deprecated) | VulcanDeprecatedFlight | Repeated-position correction filter, timed acceleration, air platform; first physical bound-key disable request jumps instead |
| Bloxd | BloxdFlight | Guarded randomized upward water-bucket use-on-block, requiring a real water bucket in the hotbar |
| Verus Damage New | VerusDamageNewFlight | Damage initialization, platform/key flight, threshold reports and 20-report flight expiration |
| Watchdog | WatchdogFlight | Fire-charge selection/use/slot restoration, local velocity plus transaction hold/replay at air tick 7, reference lift/speed phases and short boost counter disable |
| Damage (Deprecated) | DamageDeprecatedFlight | Own damage initialization followed by key flight and strafe speed |
| MMC Fireball | MMCFireballFlight | Fire-charge slot/use, fourth-step Y-8 report, downward aim, threshold movement and eight-desync disable; delayed local velocity/transactions after step 10 |
| Vulcan Damage | VulcanDamageFlight | Optional damage initialization, first velocity-age position report, ten-tick setup, threshold horizontal flight and three-desync disable |
| Spartan (Deprecated) | AirJumpFlight | Explicit reference duplicate of Air Jump |
| Vicnix (Deprecated) | BufferAbuseFlight | Explicit reference duplicate of Buffer Abuse |

## Honest reference limitations

- `WatchdogPredictionFlight` is substantially decompiler-broken/read-only: several listeners only read packet fields, one teleport listener assigns `boosting` to itself, and other methods are empty. Only its observable jump/bobbing/Y+100 behavior is implemented; no invented prediction or success claim.
- `Grim2Flight` increments `pendingTicks` and immediately resets it and its flag each motion tick; its `>=8` fall-flying branch cannot be reached from the shown code. The port preserves that limitation instead of inventing a working flight algorithm.
- `FuncraftFlight.ticks` is initialized but never incremented, so its optional `ticks >125` kick-bypass branch is unreachable in this reference. The setting remains represented; the port does not manufacture a new cadence.
- Matrix Damage registers `None`, `Simple`, `Multiply`, but the implementation switches on `None`, unreachable `Stable`, `Multiply`. `Simple` therefore intentionally does not apply a vertical change. `None` multiplies by 0.039, as the source actually does.
- Watchdog increments its velocity-received boost counter twice per pre-motion call. That short/odd disable behavior is retained. Empty anti-fireball hooks and no-op foreign LongJump checks do not become fabricated cross-module functionality.
- Unregistered `DamageFlight` and `LagFlight` are not registered by the Rise Flight source, and are not additional Fly options.
- Obfuscated player counters are represented locally as air ticks, ground ticks and ticks since a local velocity. These are mode-local observations, not changes to shared entity APIs. Native 1.16 event timing is not bit-for-bit identical to Rise 1.8 PostStrafe; the existing EventMove boundary is used after strafe acceleration and before collision movement.

## Native transport, bounds and cleanup

All generated packets are native 1.16 `IPacket` types and go through the active player's connection/NetworkManager, including Via translation. There are no raw 1.8 packet IDs or borrowed global Via connections. Movement packets capture `withHorizontalCollision`, and queued movement snapshots preserve that captured value during replay. Normal sends use `connection.sendPacket`; source no-event sends and direct-Via fall-flying commands use `sendNoEventPacket`. Relative correction flags are resolved before Matrix applies a position; canceled native corrections still receive a native teleport confirmation.

Each queue is per Fly engine, bounded at 256, and scoped by the exact network/world/player session. Outbound/held queues release early on capacity, rather than silently dropping accepted packets; the short main-thread receive handoff fails open before canceling a packet if full. Transaction holds expire after 25 seconds, MMC Fireball after 30 seconds, and Watchdog's received velocity/transaction hold after 2 seconds if its air-tick trigger never occurs. Same-session disable/mode changes release accepted work once; world/connection changes discard old-world work. Queue and session references, owned timer changes, slot spoof, smoothing and the local dragon are cleaned up. A timer changed to a different value by another owner is preserved.

Only locally relevant velocity, selected-mode corrections, and explicitly held transactions are intercepted. Other entity velocities, chat, keepalives, inventory contents, login/configuration and unrelated game packets are not blanket-blinked. The original MMC PacketQueueComponent can queue essentially every PLAY packet, and Blink's obfuscated channel includes broad global traffic; this port deliberately confines MMC to movement/entity-action/transaction packets and the blink modes to transactions/local velocity, avoiding global unrelated packet suppression. This is a documented safety/integration difference from those global components.

Receive events may originate on Netty: they only claim/enqueue packets and publish the routing gate there. Player/world mutations and native received-packet processing happen in the Minecraft client executor (or its normal update/lifecycle boundary); no raw packet processing runs on Netty. The existing receive event contains no transport-origin field, so the best available ownership is the active captured connection/world/player; no shared network/event API was modified.

A native use-on-block packet has no legacy arbitrary ItemStack field. Bloxd therefore requires/spoofs an actual water-bucket hotbar slot and restores the visible selection; it cannot transmit an invented bucket stack. Native fire-charge use similarly requires the real item. Block uses native held-slot/use-on-block packets instead of fabricating a removed legacy stack payload. Source utility server-specific assumptions remain server-specific.

The optional Smooth Camera uses native smooth-camera state with restoration because Rise's separate global vertical camera component/render hook is absent and shared renderer changes were out of scope. It is not an identical vertical-camera interpolation port. MiniBlox's source leaves timer 0.2 on disable; the port restores its owned prior timer instead to satisfy cleanup. The visual dragon is local-only with a reserved negative ID, removal on world/disable, and click/attack packet protection.

## Validation

`RiseFlyPortCheck` is a standalone headless main, not a server acceptance test. It exercises registry/class counts, explicit aliases, flat migration/roundtrip/precedence/bounds, empty descriptor/event ownership, real movement handlers for representative modes, native normal/no-event damage sends, idle-movement guards, unrelated packet passthrough, bounded FIFO behavior and world-change discard. It uses Unsafe to construct Minecraft fixtures without a window; this produces expected JDK warnings. The existing distribution JAR and local dependency classpath provide the compile baseline because `target/classes` has no complete compiled Minecraft output. This cannot prove a clean full-repository build or current server compatibility. No shared source, Maven/POM, old fly classes, or other module was changed for this port.

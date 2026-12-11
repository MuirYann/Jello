# LiquidBounce Combat port

Upstream: `CCBlueX/LiquidBounce`, revision `7be2a92c2c79b4ce33b9d1dc87e9049940bdf335`, from the local source directory supplied for this task.

This is a semantic Java port into Sigma Rebase's existing Minecraft **1.16.4 / Java 17** runtime. The supplied upstream uses **Minecraft 26.3 / Kotlin / Fabric**. Its Minecraft classes, agent library and Fabric event bus cannot be linked directly to this runtime. Jello's module registration, settings, HUD, native packets and the existing Via connection remain the integration surface.

## Coverage

17 of the 29 registered Combat modules were changed; 16 use matching LiquidBounce behavior, and MitigationDetector remains a local diagnostic.

| Current module | Upstream basis | Result |
| --- | --- | --- |
| KillAura | ModuleKillAura, TargetTracker, raytraceBox, KillAuraAutoBlock | Box reach, scan/wall ranges, stable target lock, tick switching/cycling, point selection, bounded turn smoothing, ray/entity occlusion, click scheduling, cooldown and direct attack helper. |
| AntiKnockBack | ModuleVelocity, VelocityModify/JumpReset/Reduce | Main-thread packet routing, Basic scaling/fallback/filter, bounded Delay, evidence-based Jump Reset and finite Attack Reduce. Historical labels without a valid implementation are inactive compatibility presets. |
| AutoClicker | ModuleAutoClicker, CrosshairAttacker | Tick/input cadence, native click path, no FPS dependence or accumulated catch-up burst. |
| Aimbot | ModuleAimbot, TargetTracker, LinearAngleSmooth | Shared valid targets and reachable points, axes/FOV/click requirements, bounded game-tick turns. |
| BowAimbot | AutoBowAimbotFeature, SituationalProjectileAngleCalculator | 1.16 bow pull, discrete drag/gravity solver, bounded target lead, inherited player motion and trajectory validation. Other entities, including friends, obstruct the shot. |
| Criticals | ModuleCriticals, CriticalsPacket/NoGround/Jump | Actual outgoing attacks dispatch pattern/ground handling; old mode names are compatibility presets. |
| WTap | ModuleSuperKnockback | Packet sprint reset and bounded input sequence; no physical key-state mutation. |
| AntiBot | ModuleAntiBot and its evidence modes | Neutral initial state, selected evidence checks, bounded history and world reset. |
| Teams | ModuleTeams | Explicit scoreboard/name/prefix/dyed-armor matching; absent team/color does not match another absent value. |
| AutoLog | ModuleAutoLeave | Health/nearby-player trigger, disconnect rather than illegal attack packets. |
| FastBow | AutoBowFastChargeFeature | Charge packets only while drawing a bow, gated to supported legacy target protocols. |
| Regen | ModuleOldRegen | Bounded legacy packet behavior and health/food/ground conditions. |
| InteractRange | ModuleReach | Separate, bounded interaction reach with reset. |
| InfiniteAura | ModuleTpAura engagement flow | Bounded main-thread 1.16 pathfinding, endpoint validation, one engagement per scheduled click and exact return in `finally`. |
| HitSounds | ModuleHitFX | Correlates the last attacked entity with nearby vanilla/custom sound packets on the game thread. |
| AutoCrystal | CrystalAuraDamageOptions, SubmoduleCrystalDestroyer | Shared enemy filtering and direct attack helper, box/wall reach, absolute self/friend damage checks, action revalidation and inventory restoration. The existing 1.16 placement/damage estimator remains. |
| MitigationDetector | No direct counterpart | Local observation logic repaired; missing health metadata is not classified as proof of zero damage or anti-cheat mitigation. |

Surround, Blocker, SelfTrap, AutoTrap, Burrow, AutoWeb, AutoHoleFill, AutoPush, PistonCrystal, AutoAnchor, AutoCity and AutoEXP retain their existing implementations.

## Attack and block behavior

`CombatActions.attack` follows upstream `CombatExtensions.kt::attackEntity`: swing before the attack for 1.8, synchronize the carried item, send the attack, reset the cooldown, and swing after the attack for 1.9+. KeepSprint bypasses the local attack slowdown in the same manner as the upstream helper. Native mouse clicks continue through Minecraft's own click path.

The custom `AttackActionOrder`, `PreparedAttackTarget` and `AutoBlockOrderGate` classes and their tests were removed. There are no separate legacy/modern movement-boundary attack reservations. Intave now exposes release/use-item packets to packet listeners while replaying only the cancelled movement packet without an event. Watchdog and Dual Sword send `INTERACT_AT` then `INTERACT` after a successful attack; legacy Dual Sword retains its alternate server slot through the attack/reblock interval, enforces a two-tick attack gap, and restores the user's latest selected slot on cleanup. Other Rise-labelled legacy modes remain compatibility strategies rather than a byte-for-byte port of the decompiled state machine. Step-by-step auto-block uses direct release, attack and reblock with configurable game-tick pauses. Fake block is visual only. Modern real blocking requires a usable shield; native 1.16 swords do not block. The pre-existing optional Prediction mode remains integrated with the new block owner.

KillAura pauses while mounted, dead, spectating, placing with BlockFly or using a screen unless `Ignore Open Inventory` is enabled. Mounted silent rotations need a separate native riding hook and are not simulated with extra attack ordering packets.

Existing module names and most setting keys remain compatible. Old KillAura rotation labels map to the new linear/interpolation logic; they do not run the previous Human/JelloAI code. `Multi` and `Multi2` cycle one target after each successful click, respecting the global click rate. Through-wall hits require both `Through walls` and a nonzero `Wall Range`. `Scan Range` is additional acquisition distance, not extra attack reach.

## Validation

Use JDK 17 and the existing Maven dependencies:

```powershell
mvn -o -DskipTests test-compile
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.killaura.CombatTimingCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.killaura.RiseKillauraPacketOrderCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.support.CombatMathCheck
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.antikb.AntiKnockbackPolicyTest
java -cp "target/test-classes;target/classes" com.mentalfrostbyte.jello.module.impl.combat.CombatSupportAlgorithmsTest
```

The standalone checks run production math/state without launching Minecraft or OpenGL. See `src/test/README.md` for runtime dependency classpaths and Via movement checks.

A live game/server check is still necessary for actual damage, combined settings, shield activation/animation, Via target behavior, teleport acceptance and server-side bow inaccuracy. Bow trajectory prediction currently models air; it rejects sampled water intersections. Prediction lead is capped at 20 ticks and does not simulate future collisions of moving targets. Teleport pathfinding uses the existing 1.16 pathfinder, not LiquidBounce's external 26.3 agent library.

## Attribution

Adapted source files retain upstream authorship and GPL-3.0-or-later identifiers. The upstream GPL text is preserved in `third-party/LiquidBounce-GPL-3.0.txt`. The root project's existing license was not overwritten.

# SigmaCN

> A Minecraft 1.16.5 client rebased on Sigma 5 (Jello), maintained as the CN branch.

Current version: `5.1.0b26pre4`

SigmaCN is not another client written from scratch. It takes Sigma 5's Jello interface and module system, rebases them onto a tree of 1.16.5 sources that actually compiles, and then rebuilds combat, movement, inventory and the render pipeline on top of it. The goal is three things: **it compiles, it runs, and it behaves predictably.**

---

## Modules

Modules follow the Jello categories:

| Category | Contents |
|---|---|
| Combat | KillAura (box reach, separate scan and through-wall reach, protocol-aware auto-block), AntiKnockBack (JumpReset / AttackReduce; Prediction stays as a disabled legacy preset), AutoClicker, the Aimbot family, Crystal / Anchor |
| Movement | Fly, Speed (rebuilt around Rise 6.9.5's pattern registry), BlockFly (unified Normal / Expand scaffold), ToGo (bounded pathfinding split into walk / bridge / fly segments), InvMove, Strafe, TargetStrafe, ClickTP |
| Render | TargetHUD (Normal / Simple Jello, up to six targets), InventoryHUD, Tab list, HandOutline, Rain Effects, region blur for the HUD |
| Player | InvManager, ChestStealer, AutoTotem, AutoArmor, Blip / Blink and friends |
| World | Maps, waypoints, the Disabler family |
| GUI | ClickGUI, Client (Chat / Config / Scripts / Recording), Keybind Manager, Maps, ToGo, Alt Manager, main menu, HUD editor |

Everything draws through Jello's animation, scissor and opacity inheritance. DPI supports 100% / 150% / 175% / 200%, and layout, mouse hit-testing and framebuffer coordinates share one scale.

---

## Requirements

- **JDK 17** (`maven.compiler.release=17`; a newer JDK also works, but the build validates against 17)
- **Maven 3.9+**
- **IntelliJ IDEA** (recommended; the repository ships a run configuration)
- **Minecraft 1.16.4 / 1.16.5 assets** (textures, sounds, language files)

---

## Build

```bash
mvn -Dmaven.test.skip=true package
```

The output is `target/sigma-jello-<version>.jar`, a **thin jar** containing only this project's compiled classes, no dependencies.

While iterating, compile only:

```bash
mvn -Dmaven.test.skip=true compile
```

Use `-Dmaven.test.skip=true` rather than `-DskipTests`: the latter skips test execution but still resolves the Surefire plugin, which fails outright in offline environments or when the local repository is incomplete.

---

## Running in IntelliJ

1. Open the repository as a Maven project and let dependency resolution and indexing finish.
2. Select the bundled **Sigma Rebase** run configuration.
3. Start it.

The entry point `Start` lives in the **test** sources (`src/test/java/Start.java`) and the working directory is `run/`, so test sources must be compiled or the run configuration cannot find the main class.

If IntelliJ reports `java: cannot find symbol` while Maven builds fine, incremental compilation is usually writing to a different output directory than `target/classes`: run `Build → Rebuild Project`, and if that does not help, press **Reload All Maven Projects** in the Maven panel once.

---

## Packaging a release

```powershell
pwsh tools/package-release.ps1
```

The script:

1. runs `mvn -B -Dmaven.test.skip=true package` for the thin jar (it automatically uses `target/mirror-settings.xml` as a Maven mirror when present, otherwise connects directly);
2. resolves the runtime classpath and merges the thin jar with every dependency into one fat jar, skipping signature files, `module-info.class`, duplicate entries and specific temporary files while keeping the `.mcassetsroot` resource-root markers;
3. writes `Main-Class: com.mentalfrostbyte.launcher.SigmaVerifier`;
4. generates a SHA-256 and packs `Sigma 5.jar` plus `Sigma 5.json` into a launcher-ready zip;
5. copies that zip to the stable asset name `Sigma5.zip`.

During the merge, the JelloPrelauncher splash classes under `release/bootstrap-classes/` (`info.sigmaclient.jelloprelauncher.**`) and `logo.png` are injected into the fat jar. `SigmaVerifier` depends on them to draw the bootstrap progress window; without them startup throws `ClassNotFoundException` and skips the splash.

Parameters:

| Parameter | Effect |
|---|---|
| `-SkipBuild` | Skip Maven and merge the existing thin jar |
| `-Version 5.1.0b26pre4` | Override the version read from `pom.xml` |
| `-OutputDir <dir>` | Change the output directory, default `dist/` |
| `-Settings <file>` | Point at a specific Maven settings file, default `target/mirror-settings.xml` |

Output in `dist/`:

```
dist/Sigma 5-<version>.jar      fat jar
dist/Sigma 5-<version>.sha256   checksum
dist/Sigma 5-<version>.zip      launcher package (jar + json)
dist/Sigma5.zip                 stable alias for releases/latest/download
```

`release/Sigma 5.json` is the version manifest template and is copied verbatim into the zip. Change launch arguments, libraries or the asset index there.

### Publishing

Attach `Sigma5.zip` to the GitHub release. The website's download button points at
`https://github.com/Tenyze/Sigma-CN/releases/latest/download/Sigma5.zip`, so that exact
file name must exist on the latest release or the link 404s. The versioned zip, the fat jar
and the `.sha256` are optional extras for archival.

`ffmpeg.exe` is **not** bundled in the zip. Hardware recording needs it at `sigma5/tools/ffmpeg.exe` in the game directory (or on `PATH`, or via `SIGMA_FFMPEG`); without it recording falls back to JPEG capture.

---

## Assets

Assets resolve in this order at startup:

1. the `assetDirectory` set explicitly in the config;
2. `assets/` inside the current working directory (normally `run/assets/`);
3. `.minecraft/assets` in the user home (on Windows, `%APPDATA%/.minecraft/assets` is checked first).

The chosen directory must contain `indexes/1.16.json`. The easy path: install 1.16.4 with the official launcher, start it once so the assets download, then point at that directory or copy it to `run/assets/`.

The client still starts without the index — just with no textures, sounds or language files.

---

## Protocol compatibility

The client stays on 1.16.5 and reaches newer servers through the Via stack:

| Component | Version |
|---|---|
| ViaVersion | 5.12.3 |
| ViaBackwards | 5.12.3 |
| ViaRewind | 4.2.0 |
| ViaAprilFools | 4.2.4 |
| ViaLegacy | 3.1.0 |

Each connection locks its target protocol independently, and real input, horizontal collision flags and the tick-end packet all line up with the vanilla tick. For 1.18+ targets the extended-height world handling keeps the extra chunk sections and lighting, and world and render bounds stretch to Y −64 … 319.

---

## Repository layout

```
src/main/java/
  com/mentalfrostbyte/     the client (module / gui / managers / util)
  net/minecraft/           1.16.5 source tree (with a few compatibility patches)
  team/sdhq/eventBus/      event bus
  de/florianmichael/       ViaMCP bridge
src/main/resources/        resources and configuration
src/test/java/             entry point and standalone regression checks
tools/                     packaging script
dist/                      release artifacts (not tracked)
release/                   version manifest template and bootstrap classes
```

---

## Client and online features

Pick **Client** from the **More** list in the Jello ClickGUI to open the content window; **Spotlight** also lives in More and keeps module keybindings. Content Store and Recording share Jello's blue palette, solid panels, sidebar and DPI coordinate frame. The sidebar leads to **Content / Chat / Scripts / Recording**.

- **Config**: browse and load local profiles, save the current one or save as, refresh the GitHub catalogue and download. Downloads must be loaded manually, and a same-named download never overwrites the local file.
- **Chat**: World / Party channels and private messages on an IRC server you provide, with contact groups, unread counts and per-conversation drafts. Set host, port, TLS, nick and channels under Connection, then connect manually; no server address is built in and nothing connects automatically. IRC contacts are separate from combat friends, and history lives in memory only.
- **Scripts**: not enabled; scripts are neither downloaded nor executed.
- **Recording**: record, preview, trim, change speed and export locally, keeping two video tracks — one without HUD, one with HUD and GUI.

**Settings** in the top-right of the recording library choose the capture resolution and frame rate: 720p / 1080p / 1440p / 4K (up to 3840×2160) at up to 200 FPS, defaulting to 1080p / 60 FPS. Auto quality and a custom 1–200000 Kbps bitrate (1 Kbps increments; 1000 Kbps = 1 Mbps) per track are supported, along with in-game Start / Stop hotkeys, a custom save directory, restoring the default, and opening the current folder. Hotkeys only fire on the first press while the game is focused and no menu is open; Escape cancels binding and Backspace / Delete clears it, and nothing is bound by default. Capture settings and hotkeys save automatically, and a directory only takes effect after **Save folder** validates it. Global settings live in `sigma5/recording.properties` and are never overwritten by module profiles. Switching directories does not move existing recordings — switch back to see them again. Settings cannot change while a recording, save, export, or delete is pending, and capture preserves the game aspect ratio without upscaling small windows. Each recording card has a **Delete** action; it asks for confirmation, removes only that recording and its two source tracks, and leaves completed exports untouched.

**Notifications** exposes independent toggles for **Download Config / Save Config / Delete Config / Start Recording / Stop Recording** and reports explicit success and failure; automatic saves and startup loads stay silent. Stopping a recording first reports that it is saving, and background failures keep reporting errors.

Recording **hardware encoding** needs an executable **FFmpeg** with the matching encoder plus a working GPU driver. Custom bitrates apply to both H.264 tracks; JPEG fallback uses fixed image quality and ignores video bitrate. Put `ffmpeg.exe` in `sigma5/tools/` under the game directory, add it to `PATH`, or select it explicitly with `SIGMA_FFMPEG` or `-Dsigma.ffmpeg=<absolute path>` (an explicitly selected binary is checked before automatically installed copies). In the background the recorder checks available FFmpeg binaries and tries NVIDIA NVENC / AMD AMF / Intel Quick Sync encoders before Software H.264, then JPEG; each hardware candidate is tested with the selected dimensions, frame rate and two simultaneous tracks. The Settings page calls this the **Recording encoder** and shows a concise hardware-probe explanation if software is used. If it reports an NVENC API/driver mismatch, update the GPU driver if your card supports it, or point Sigma at a trusted older FFmpeg build that supports your installed driver; an FFmpeg compiled against a newer NVENC API cannot use a driver that exposes only an older API. Verify the final **Recording encoder** status before recording. The recorder shows dropped frames. New recordings use two H.264 / MKV tracks plus a capture timestamp index; older JPEG recordings stay readable.

Video preview and export try FFmpeg's automatic hardware decoder (`-hwaccel auto`) when the source codec and driver support it; a decode failure retries in software to keep the clip readable. There is no separate decoder toggle. To use a particular FFmpeg build for decoding as well as encoding, select its executable using `SIGMA_FFMPEG` or `-Dsigma.ffmpeg=<absolute path>`. Preview frames are downscaled to at most 1280×720 (thumbnails 320×180) before Java image conversion and texture upload; the source recording is unchanged.

Exports prefer a broadly compatible **H.264 / MP4** and fall back to **MJPEG / AVI** when no video encoder exists. Export supports up to 4K at 200 FPS; raising the export frame rate duplicates existing frames and never invents detail that was not captured. 4K / 200 FPS is a configuration ceiling — the real rate depends on game frame rate, GPU encoder throughput, memory bandwidth and disk. Under load the recorder skips frames and keeps kill markers and clip positions aligned with real timestamps. Audio is not recorded yet; a single recording is capped at 2 GiB and the library at 8 GiB, with AVI limited to 1.9 GB for compatibility. A normal stop publishes the video index atomically; after a crash the video parts and timestamp journal remain for manual recovery.

Each module profile is stored separately as `sigma5/Config/<name>.json` in the game directory; `sigma5/Scripts/` is reserved for scripts. On first use, legacy `sigma5/profiles/*.profile` files are copied over and left in place; afterwards only the new directory is read and written. `sigma5/config.json` keeps UI, keybindings and other global state.

The online source is the `Config/` directory of this repository's `client-config` branch. The catalogue is currently empty; the publishing format and steps are in [Config/README.md](Config/README.md).

---

## Recording pipeline

Recording never blocks the game thread. Each captured frame costs the render thread a handful of asynchronous GL commands and nothing else:

1. `glBlitFramebuffer` copies the game framebuffer into an RGBA8 FBO, flipping Y and downscaling on the GPU, so the output is already top-down BGRA.
2. `glReadPixels` moves it into a pixel-pack buffer, then `glFenceSync` and `glFlush` submit the work without waiting.

There is **no `glGet*` query, no buffer mapping, no pixel copy and no synchronous wait** on the render thread. Because the game framebuffer is bound for both reads and draws at the two capture hooks and the read-buffer selection is per-framebuffer state, rebinding the source restores Minecraft exactly without querying the driver.

A dedicated capture thread owns a **shared OpenGL context** created against the game window. It waits on the fences with `glClientWaitSync`, reads the finished buffer with `glGetBufferSubData` into a direct buffer (mapping a PBO that another shared context just filled with `glReadPixels` raises `GL_INVALID_OPERATION` on some drivers), and copies the pixels into pooled arrays before handing them to the bounded encoder queue.

Everything is bounded, and overload drops recording frames instead of stalling the game: a 3-slot PBO ring (2 above 1080p), a frame pool of 8 arrays (4 above 1080p), and an encoder queue of 6 clean/HUD pairs (2 above 1080p). Encoding runs in FFmpeg child processes on their own thread, and H.264 is written to both tracks in parallel.

Frame pacing keeps the original capture clock: `RecordingService` schedules captures against a nanosecond accumulator so a slow frame does not shift later timestamps, and the two tracks always share one timestamp.

---

## Regression checks

`src/test/java` holds standalone checks (`main` plus assertions, not JUnit) covering combat timing, inventory policy, BlockFly packet order, DPI scaling, HUD blur and the Via bridge. Usage and coverage are documented in [`src/test/README.md`](src/test/README.md). They do not run under `mvn test` and must be started explicitly.

`GpuCaptureGlCheck` runs against a real GPU in a hidden window and verifies the capture path end to end: linear scaling, Y flip, BGRA channel order, paired timestamps, ring and pool backpressure, consumer failure propagation, GPU resource cleanup, sRGB sources and default-framebuffer capture. Pass `--no-gl` to run only the CPU-side assertions.

---

## Contributors

- [DataModel](https://github.com/DataM0del/)
- [Mark](https://github.com/MarkGG8181)
- [Away](https://github.com/AwayXD)
- [Gato](https://github.com/gatov2)
- [lamzvam](https://github.com/lamzvam)
- [Graph](https://github.com/ccfeeX)
- [StormingMoon](https://github.com/StormingMoon)
- [Richy](https://github.com/richylotl)

---

## License and disclaimer

The code is licensed under [LICENSE](LICENSE): personal, non-commercial use, running and modification only.

This project is not affiliated with, endorsed or sponsored by Mojang Studios or Microsoft. Minecraft is a trademark of its respective owners. Use a copy of the game you legally own.

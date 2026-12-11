package com.mentalfrostbyte.jello.gui.impl.jello.mainmenu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Change;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.mainmenu.changelog.ChangelogParser;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.system.math.SmoothInterpolator;
import org.apache.commons.io.IOUtils;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.HttpClients;
import org.newdawn.slick.TrueTypeFont;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class ChangelogScreen extends CustomGuiScreen {
    public Animation animation = new Animation(380, 200, Animation.Direction.BACKWARDS);
    public ScrollableContentPanel scrollPanel;
    private static JsonArray cachedChangelog;

    public ChangelogScreen(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6) {
        super(var1, var2, var3, var4, var5, var6);
        this.setListening(false);
        this.scrollPanel = new ScrollableContentPanel(this, "scroll", 100, 200, var5 - 200, var6 - 200);
        this.scrollPanel.setScrollable(true);
        this.showAlert(this.scrollPanel);
        new Thread(() -> this.method13490(this.fetchChangelogJson())).start();
    }

    public void method13490(JsonArray var1) {
        if (var1 != null) {
            this.getParent().runThisOnDimensionUpdate(new ChangelogParser(this, var1));
        }
    }

    @Override
    public void updatePanelDimensions(int newHeight, int newWidth) {
        super.updatePanelDimensions(newHeight, newWidth);
        if (this.scrollPanel != null) {
            if (this.isHovered() && this.isSelfVisible()) {
                for (CustomGuiScreen var9 : this.scrollPanel.getButtonList().getChildren()) {
                    Change var10 = (Change) var9;
                    var10.animation2.changeDirection(Animation.Direction.FORWARDS);
                    if ((double) var10.animation2.calcPercent() < 0.5) {
                        break;
                    }
                }
            } else {
                for (CustomGuiScreen var6 : this.scrollPanel.getButtonList().getChildren()) {
                    Change var7 = (Change) var6;
                    var7.animation2.changeDirection(Animation.Direction.BACKWARDS);
                }
            }
        }
    }

    @Override
    public void draw(float partialTicks) {
        this.animation.changeDirection(!this.isHovered() ? Animation.Direction.BACKWARDS : Animation.Direction.FORWARDS);
        partialTicks *= this.animation.calcPercent();

        float fadeFactor = SmoothInterpolator.interpolate(this.animation.calcPercent(), 0.17f, 1.0f, 0.51f, 1.0f);

        if (this.animation.getDirection() == Animation.Direction.BACKWARDS) {
            fadeFactor = 1.0f;
        }

        this.drawBackground((int) (150.0f * (1.0f - fadeFactor)));
        this.method13225();
        RenderUtil.drawString(ResourceRegistry.JelloLightFont36, 100.0F, 100.0F, "Changelog", RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), partialTicks));
        TrueTypeFont jelloLightFont25 = ResourceRegistry.JelloLightFont25;
        String versionText = "You're currently using Sigma " + Client.FULL_VERSION;
        RenderUtil.drawString(
                jelloLightFont25,
                100.0f, 150.0f,
                versionText,
                RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6f * partialTicks)
        );
        super.draw(partialTicks);
    }

    public JsonArray fetchChangelogJson() {
        if (cachedChangelog != null) {
            return cachedChangelog;
        }

        JsonArray remote = null;
        String url = "https://jelloconnect.sigmaclient.cloud/changelog.php?v=" + Client.FULL_VERSION;

        try {
            HttpEntity entity = HttpClients.createDefault()
                    .execute(new HttpGet(url))
                    .getEntity();

            if (entity != null) {
                try (InputStream content = entity.getContent()) {
                    remote = JsonParser.parseString(IOUtils.toString(content, StandardCharsets.UTF_8)).getAsJsonArray();
                }
            }
        } catch (Exception ignored) {

        }

        JsonArray combined = new JsonArray();
        combined.add(this.buildLocalChangelog());
        combined.add(this.buildB25Pre8Changelog());
        combined.add(this.buildB25Pre6Changelog());
        combined.add(this.buildB25Pre2Changelog());
        combined.add(this.buildB25Pre1Changelog());
        combined.add(this.buildB23Changelog());
        if (remote != null) {
            for (int index = 0; index < remote.size(); index++) {
                combined.add(remote.get(index));
            }
        }

        cachedChangelog = combined;
        return cachedChangelog;
    }

    private JsonObject buildLocalChangelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase " + Client.FULL_VERSION);
        JsonArray changes = new JsonArray();
        changes.add("Combat: integrated Southside AntiFireball, AutoRod, AutoKnockBack, BackTrack, SuperKnockBack, TimerRange and TriggerBot; added Switch and Stuck Criticals modes with attack-scoped item restoration");
        changes.add("Combat: added Southside's break-only AutoCrystal alongside the existing Crystal Aura, with legacy profile routing; removed AutoLog, AutoCity and Burrow from registration");
        changes.add("Combat: improved modern shield autoblock ownership, hand selection and defensive timing; NoSlow keeps an independent Shields switch, and automation yields while AutoGapple owns the hands");

        changes.add("Movement: rebuilt BlockFly around Southside Scaffold Telly / Snap / Normal, retaining Sigma's block counter, inventory transactions and towers; added placement prediction, movement correction and main-hand spoofing, with legacy profile migration and the Blink Fly toggle");
        changes.add("Movement: added Heypixel to NoSlow, InvMove and NoFall, plus NoPush, FastWeb, GhostHand, AntiWeb, Stuck and KeyPearl; updated Strafe movement handling");
        changes.add("Movement: Blink uses bounded tick-group buffering, slow release and threat-based release; incoming replay/freeze ownership is bound to one session with correction, timeout and world-change cleanup");
        changes.add("Movement: restored SigmaRemap InvMove's AACP and Hypixel switches, text-input protection and session cleanup; Full Silent keeps its chest container active");

        changes.add("Inventory: updated shared item selection, resource limits and hotbar decisions; AutoTools selects usable ToolItem stacks, and ChestStealer retains Instant and its existing Jello interface");
        changes.add("Inventory: added AutoTotem's Health mode with absorption and fall-risk checks; AutoGapple uses a bounded offhand double-swap/use cycle, and inventory actions respect hand and replay ownership");

        changes.add("Rendering: added MotionBlur at the world/HUD boundary with elapsed-time blending, history invalidation and resource cleanup");
        changes.add("Rendering: repaired ESP projection, target filtering, multi-entity rendering and state restoration; restored vanilla/OptiFine chunk scheduling");
        changes.add("Rendering: fixed the HUD/screen depth boundary so HUD item models cannot obscure later GUI layers");

        changes.add("Client: added HackDetector with bounded evidence, notifications and optional status in existing NameTags");
        changes.add("Client: fixed official account skin loading/caching, slim models and legacy skins, plus preview orientation, pointer tracking and render-state restoration");
        changes.add("GUI: fixed waypoint drag ordering/trash targeting, scrollbars and checkbox interactions; restored the mode selector's preblurred background and improved Client window transitions");

        changes.add("Recording: improved capture pacing and concurrent clean/HUD frame writes while preserving synchronized timestamps");
        changes.add("Recording: added 1 Kbps bitrate increments, broader FFmpeg compatibility and hardware-probe diagnostics; Windows x64 can install missing FFmpeg asynchronously from a pinned SHA-256-verified package");
        changes.add("Recording: hardware-assisted preview decoding retries in software and bounds image sizes; deleting a recording removes its source tracks while retaining completed exports");

        changes.add("Build: release packaging works under Windows PowerShell 5.1; clarified offline Maven dependencies");
        changes.add("Build: added regression checks for Southside integration, replay, inventory cooperation, account skins, motion blur, GUI interactions and recording compatibility");
        changes.add("Build: version bumped to " + Client.FULL_VERSION);
        entry.add("changes", changes);
        return entry;
    }

    private JsonObject buildB25Pre8Changelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase 5.1.0b25pre8");
        JsonArray changes = new JsonArray();
        changes.add("GUI: added Client and Spotlight launcher modules in More, with saved keybinds and responsive light Jello windows for Content, Chat and Recording");
        changes.add("GUI: Content Store combines local and online configs with search, filters, sorting, details, install tracking and optional visual-setting imports; Scripts remains unavailable");
        changes.add("GUI: music titles and scroll fades now use a header component; startup logo phases use cubic ease-in-out");
        changes.add("GUI: export settings keep Continue editing reachable when scrolling very small windows");

        changes.add("Configs: migrate legacy profiles to sigma5/Config/*.json without deleting originals; keep global UI, keybind, chat and recording settings separate");
        changes.add("Configs: refresh and download the GitHub client-config catalogue asynchronously, validate entries and avoid overwriting existing local configs; the initial online catalogue is empty");
        changes.add("Configs: save, load and delete through shared storage, with explicit operation notifications and quiet automatic saves");
        changes.add("Configs: fixed argument classification so textual config command actions are recognized instead of being rejected as numbers");

        changes.add("Chat: added opt-in IRC World, Party and direct messages, grouped contacts, unread counts, per-conversation drafts and connection settings; no server is built in and connections require an explicit action");
        changes.add("Chat: TLS verifies certificates and hostnames; settings and contacts are saved separately from configs while message history stays in memory");
        changes.add("Chat: separate HUD views for Vanilla, World, Party, Friends and Client messages; IRC sending is available in the Client chat window");

        changes.add("Recording: capture clean-world and HUD/GUI tracks with shared timestamps, GPU scaling, asynchronous PBO readback and bounded reusable frame queues");
        changes.add("Recording: added a local library, preview, trimming, playback speed, kill markers and exports; prefer H.264/MP4 with hardware, software and legacy JPEG/MJPEG fallbacks");
        changes.add("Recording: persistent resolution/FPS, bitrate, Start/Stop hotkeys and library-folder settings; configuration supports up to 4K/200 FPS, subject to actual capture and encoder throughput");
        changes.add("Recording: preserve real timestamps when frames drop and atomically publish completed video indexes; audio capture is not available");
        changes.add("Notifications: separate Download/Save/Delete Config and Start/Stop Recording controls report explicit successes, failures and background save errors");

        changes.add("Rendering: TargetHUD cards slide and fade reversibly, keep bounded outgoing visuals and stable slots, and select nearby fallbacks in one pass retaining only the nearest required distinct targets");
        changes.add("Rendering: chunk updates and uploads share the frame deadline, prioritize nearby edits and bound queued work; cancelled or stale-world tasks cannot upload into reused sections");
        changes.add("Rendering: upload complete chunk sections before committing metadata; preserve forward progress when a frame is late");
        changes.add("Rendering: ESP uses per-entity buffers and restores submission state; GUI Blur gates the HUD blur pipeline and invalidates cached coverage when blur settings change");
        changes.add("Rendering: Slick texture uploads isolate packed buffers from inherited unpack offsets, row alignment and PBO bindings, then restore the caller's upload state");

        changes.add("Combat: KillAura separates CPS-based legacy click modes from explicit modern weapon-cooldown modes, with legacy-setting migration and timing resets");
        changes.add("Combat: added No Hit Delay to remove the client missed-click penalty while preserving screen, focus, item-use and click-event guards");
        changes.add("GUI: restored the mode selector's preblurred background and removed the Sigma PROD copyright shadow");
        changes.add("Combat: modern shield autoblock keeps a defensive window after warmup, uses the correct hand and retains server-facing aim; NoSlow has an independent Shields switch");
        changes.add("Inventory: AutoTools requires a ToolItem in the hotbar and only selects usable tools");
        changes.add("Movement: restored SigmaRemap InvMove with AACP and Hypixel switches, text-input protection and session cleanup; Full Silent keeps its chest container active");

        changes.add("Build: release jars retain .mcassetsroot markers and include JelloPrelauncher bootstrap classes and artwork");
        changes.add("Build: added standalone checks for Client UI, configs, IRC chat, recording, notifications, TargetHUD motion and chunk scheduling");
        changes.add("Build: version bumped to 5.1.0b25pre8");
        entry.add("changes", changes);
        return entry;
    }

    private JsonObject buildB25Pre6Changelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase 5.1.0b25pre6");
        JsonArray changes = new JsonArray();
        changes.add("GUI: persistent 100%, 150%, 175% and 200% DPI scaling, shared layout/input coordinates and compact options for small windows");
        changes.add("GUI: unified component transforms, clipping and opacity so animated dialogs, Keybind Manager, Maps and ToGo draw and accept clicks in the same coordinate space");
        changes.add("GUI: animations share a monotonic frame clock and reverse smoothly without jumping");
        changes.add("GUI: shared Unicode text layout and font fallback; text fields align caret, selection and mouse hits and edit at code-point boundaries");
        changes.add("GUI: one-shot animated Sigma Production startup logo with clipping and scaling for narrow windows");
        changes.add("GUI: fixed Classic checkbox animation to use the actual two-frame sprite sheet");

        changes.add("Rendering: corrected regional HUD blur coverage, clipping and inter-pass sampling margins; invalidate old coverage and restore caller render state");
        changes.add("Rendering: TargetHUD has Normal and Simple Jello styles, an optional six-target grid, independent health/animation state, combat progress and saved chat-drag positioning; Normal single-target cards retain FollowTarget");
        changes.add("Rendering: InventoryHUD separates slot backgrounds, item models and count/durability overlays so depth and lighting cannot hide icons or labels");
        changes.add("Rendering: Tab player list animates open and closed, with transformed blur covering header, list and footer");
        changes.add("Rendering: HandOutline captures only submitted hand geometry into private colour/depth buffers, avoiding world silhouettes and duplicate animation callbacks; trails reset on world changes and fade by elapsed time");
        changes.add("Rendering: added Rain Effects with rain streaks, wet-ground reflections, puddles, rain/player ripples, HUD droplets and held-item wetness; wet surfaces refresh after block edits");

        changes.add("Combat: rebuilt KillAura with box-based reach, separate scan/wall ranges, stable targets, tick-based switching, bounded aiming and protocol-aware autoblock");
        changes.add("Combat: AntiKnockBack adds JumpReset/AttackReduce, client-thread velocity handling and correction pauses; removed Legit, and unsupported historical modes including Prediction are inactive presets retaining saved settings");
        changes.add("Combat: game-tick AutoClicker and configurable aim assistance; BowAimbot accounts for bow charge, arrow physics, moving targets and intervening entities");
        changes.add("Combat: AntiBot requires explicit evidence; Teams supports scoreboard, name-colour, prefix and dyed-armour matching without matching missing colours");
        changes.add("Combat: stricter crystal/anchor damage and reach checks, difficulty-aware explosion estimates and block-state confirmation; staged AutoPush/PistonCrystal plans with bounded retries and restored item selection");

        changes.add("Inventory: rebuilt InvManager around a shared useful-item policy, custom hotbar layouts and resource limits, replanning after each action");
        changes.add("Inventory: rebuilt ChestStealer with owned-equipment-aware loot ranking, per-move replanning, start/click/close delays and bounded instant looting with optional inventory management");
        changes.add("Inventory: safer equipment selection and swap restoration, single-transaction AutoTotem offhand swaps, useful splash-potion selection and corrected mushroom-stew refilling");

        changes.add("Movement: Fly and Speed use Rise 6.9.5 mode registries with per-mode controls, legacy profile migration and packet/movement cleanup on mode or session changes");
        changes.add("Movement: rebuilt BlockFly as a unified Normal/Expand scaffold with predicted placement, movement correction, intelligent block selection, hotbar spoofing and Motion/Pulldown towers; migrate compatible legacy settings");
        changes.add("Movement: InvMove has six profiles, window/session-aware click buffering and movement input that yields to text fields and recipe search");
        changes.add("Movement: ToGo uses bounded walk/bridge/flight searches, ordered waypoint tracking, live collision/footing checks and replanning after terrain changes or stalls");
        changes.add("Movement: configurable ground/air Strafe strength, speed-bounded TargetStrafe planning and collision-checked ClickTP paths with an exact final destination");

        changes.add("Protocol compatibility: ViaVersion/ViaBackwards 5.12.3, ViaRewind 4.2.0, ViaAprilFools 4.2.4 and ViaLegacy 3.1.0");
        changes.add("Protocol compatibility: lock the target protocol per connection and synchronize input, horizontal-collision flags and tick-end packets; fix movement initialization, repeated-look ground state, legacy heartbeats and session resets");
        changes.add("Protocol compatibility: target-version movement physics for legacy collision shapes, water currents and soul sand, plus modern input, residual motion, sprint and step-up handling");
        changes.add("Protocol compatibility: extended-height handling for supported 1.18+ targets, retaining extra chunk sections and lighting and extending world/chunk/render bounds to Y -64 through 319");

        changes.add("Client: Classic and Jello keep separate keybinds and profile selections, migrate legacy settings and save the outgoing mode before disabling its modules and listeners");
        changes.add("Client: switching modes cancels music playback, streams, cover processing and lyric workers so stale work cannot restart playback or update artwork");
        changes.add("Build: version bumped to 5.1.0b25pre6");
        entry.add("changes", changes);
        return entry;
    }

    private JsonObject buildB25Pre2Changelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase 5.1.0b25pre2");
        JsonArray changes = new JsonArray();
        changes.add("Rendering: rebuilt the blur pipeline; every element blurs its own rectangle before sampling, so several blurred HUD elements can be visible at once");
        changes.add("Rendering: blur samples a HUD-free snapshot from the end of the 3D pass instead of the composited frame, removing ghost text");
        changes.add("Rendering: blur clears the scissor stack before computing its region; TargetHUD / InventoryHUD blur no longer disappears while a Notification is visible");
        changes.add("Rendering: InventoryHUD and ChestStealer HUD share RenderUtil.drawSampledBlur");
        changes.add("Rendering: NameTags moved to the 2D HUD pass, projected once per frame, blurred with drawSampledBlur and drawn with SigmaFont");
        changes.add("Rendering: Tab player list draws a blurred backdrop when global blur is enabled");
        changes.add("Rendering: TabGUI blur reverted to the stock BlurEngine.endBlur() path");
        changes.add("Rendering: item icons restored to SigmaRebase Clear renderItem (flat GUI lighting, GL_ALWAYS depth compare, z-scale 0)");
        changes.add("Rendering: TargetHUD animation slowed ~45%, with larger / longer-lived particles and adjusted auto-anchor offsets");
        changes.add("Rendering: Waypoints nameplate labels draw below the HUD at HighestPriority with a lighter background");
        changes.add("Rendering: HandShader re-enabled after the hand overlay rewrite; original hand buffer is flushed before the pass, GL_ALWAYS depth, Fill / Outline / Both available");

        changes.add("GUI: new More category holding Maps, Bird, ToGo and Snake; classic mode folds them into Others");
        changes.add("GUI: Keybind Manager mouse buttons have their own section with M3 / M4 / M5, bound as -100 - button");
        changes.add("GUI: Add Key popover anchors to the clicked key and flips above it instead of being clipped");
        changes.add("GUI: removed the non-functional Keybind row from module settings");
        changes.add("GUI: colour picker gained an alpha slider");

        changes.add("Removed: InputFix and ImeGuard; the IME approach never produced typed CJK characters in 1.16");
        changes.add("Removed: HotbarHUD, replaced by InventoryHUD");

        changes.add("Fixed: NoClassDefFoundError: UnderwaterAmbientSounds$UnderWaterSound crash while ticking a player underwater; ambient sound path is guarded");
        changes.add("Fixed: F2 screenshot crash with OptiFine high-resolution screenshots; screenshots use the single-pass capture path");
        changes.add("Fixed: crash on start-up after enabling a module before the module manager exists");

        changes.add("Client: Account Manager supports offline, Microsoft web, Cookie header, Minecraft access token and Microsoft refresh token accounts");
        changes.add("Client: Jello Add Alt has separate Cookie and Token inputs; offline account is Email + empty Password, no separate offline button");
        changes.add("Client: Account identity is matched by UUID first, authType is persisted in alts.json and inferred for older accounts");
        changes.add("Client: added Prediction anti-knockback; queues only the player velocity and matching transaction, releases on yaw / landing / timeout");

        changes.add("Build: .run/Sigma Rebase.run.xml is tracked, so a fresh clone can run Start from IDEA");
        changes.add("Build: Start resolves assets from assetDirectory, run/assets, %APPDATA%\\.minecraft\\assets or ~/.minecraft/assets");
        changes.add("Build: version bumped to 5.1.0b25pre2");
        entry.add("changes", changes);
        return entry;
    }

    private JsonObject buildB25Pre1Changelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase 5.1.0b25pre1");
        JsonArray changes = new JsonArray();
        changes.add("ToGo: 3x3 landing search stops AutoWalk oscillation at the destination");
        changes.add("ToGo: walk turns before collision, mines only reachable blocks and falls back to a local sidestep");
        changes.add("ToGo: Walk/Elytra travel settings moved into the normal module settings layer");
        changes.add("ToGo: normal ElytraFly mode, vanilla/legit fireworks mode and silent camera rotation option");
        changes.add("ToGo: middle/4/5 mouse cancel is polled directly so it works even when the mouse event is swallowed");
        changes.add("Maps: smooth eased recentering, far-distance-only loading spinner and a live player marker");
        changes.add("Maps: large waypoint pins, no oversized waypoint text label, right-click a sidebar waypoint to edit name/colour");
        changes.add("Maps/ToGo: right-clicking the map opens Add Waypoint; travel starts only from Walk to target");
        changes.add("ToGo sidebar: removed the overlapping edit button and route preview block; text rows are aligned");
        entry.add("changes", changes);
        return entry;
    }

    private JsonObject buildB23Changelog() {
        JsonObject entry = new JsonObject();
        entry.addProperty("title", "Sigma Rebase 5.1.0b23");
        JsonArray changes = new JsonArray();
        changes.add("Server menu restored to the vanilla MultiplayerScreen layout (removed the broken Jello header)");
        changes.add("Added Maps / Bird / Snake launcher modules for the Jello screens");
        changes.add("Removed ItemGlow: hand-held item glow experiment reverted");
        changes.add("Added TargetHUD, PotionHUD and a flat Jello scoreboard with blur / hide options");
        changes.add("ChestStealer now shows a Jello chest HUD that follows the chest in the world");
        changes.add("TargetHUD now uses the notification card style with avatar, HP bar, attack particles and drag-to-move from chat");
        changes.add("PotionHUD is now pure right-aligned text like InfoHUD");
        changes.add("ChestStealer HUD rewritten as a pure 2D item list with names, highlight, blur and distance scaling; Full Silent now hides the chest page but keeps looting and auto-closing");
        changes.add("Waypoints now render 2D screen points, MiniMap dots and colored names on the Compass");
        changes.add("Full Silent keeps the chest screen active, so vanilla movement blocking (and InvMove) still works");
        changes.add("Bird minigame now has pipe spawning, collision, scoring, game-over and restart logic");
        changes.add("Classic mode now clears Jello notifications and stops the music player when switching modes");
        changes.add("Scoreboard restored to the vanilla layout and font, with only background blur / Hide Title / Hide Number added");
        changes.add("Removed Edit HUD; TargetHUD position can be dragged while the chat screen is open");
        changes.add("Vanilla screens now enable the Windows IME, so Chinese/Japanese/Korean input works again");
        changes.add("Removed the DarkMode module");
        changes.add("Notifications: real Chat-style blur for every toast and Toggle Modules alerts");
        changes.add("InvManager: added Sort (Type / Name) for the main inventory");
        changes.add("AutoBlock: Full mode keeps the sword in use through every hit without leaking");
        changes.add("NoFall: fixed detection that never triggered because of fall distance resets");
        changes.add("Fixed team packet exception spam and rebuilt all inline client classes");
        entry.add("changes", changes);
        return entry;
    }
}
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
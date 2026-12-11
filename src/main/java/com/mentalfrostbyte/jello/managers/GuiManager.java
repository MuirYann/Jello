package com.mentalfrostbyte.jello.managers;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte
        .Client;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.*;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.classic.mainmenu.ClassicMainScreen;
import com.mentalfrostbyte.jello.gui.impl.classic.clickgui.ClassicClickGui;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.*;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.CreditsHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.ClickGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientChatScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ContentStoreScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.buttons.JelloOptionsButton;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.JelloOptions;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.CreditsScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.mainmenu.MainMenuScreen;
import com.mentalfrostbyte.jello.gui.combined.holders.NoAddonHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.viamcp.JelloPortalScreen;
import com.mentalfrostbyte.jello.gui.combined.impl.SwitchScreen;
import com.mentalfrostbyte.jello.module.impl.gui.classic.TabGUI;
import com.mentalfrostbyte.jello.util.client.render.DpiScale;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.screen.IngameMenuScreen;
import net.minecraft.client.gui.screen.MainMenuHolder;
import net.minecraft.client.gui.screen.MultiplayerScreen;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.EventBus;

import java.awt.Color;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.Map.Entry;

public class GuiManager {
    public static final Map<Class<? extends net.minecraft.client.gui.screen.Screen>, String> screenToScreenName = new HashMap<Class<? extends net.minecraft.client.gui.screen.Screen>, String>();
    private static final Map<Class<? extends net.minecraft.client.gui.screen.Screen>, Class<? extends Screen>> replacementScreens = new HashMap<Class<? extends net.minecraft.client.gui.screen.Screen>, Class<? extends Screen>>();
    public static long arrowCursor;
    public static long pointingHandCursor;
    public static long iBeamCursor;
    /** Native framebuffer pixels per window coordinate; HUD rendering keeps this scale. */
    public static float scaleFactor = 1.0F;
    private static float renderDpiMultiplier = 1.0F;
    private static boolean hidpiCocoa = true;

    static {
        replacementScreens.put(MainMenuHolder.class, MainMenuScreen.class);
        replacementScreens.put(ClickGuiHolder.class, ClickGuiScreen.class);
        replacementScreens.put(ClientHolder.class, ContentStoreScreen.class);
        replacementScreens.put(RecordingHolder.class, com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording.RecordingScreen.class);
        replacementScreens.put(ChatHolder.class, ClientChatScreen.class);
        replacementScreens.put(KeyboardHolder.class, KeyboardScreen.class);
        replacementScreens.put(MapsHolder.class, MapsScreen.class);
        replacementScreens.put(SnakeHolder.class, SnakeGameScreen.class);
        replacementScreens.put(BirdHolder.class, BirdGameScreen.class);
        replacementScreens.put(SpotlightHolder.class, SpotlightScreen.class);
        replacementScreens.put(JelloOptionsHolder.class, JelloOptions.class);
        replacementScreens.put(CreditsHolder.class, CreditsScreen.class);
        screenToScreenName.put(ClickGuiHolder.class, "Click GUI");
        screenToScreenName.put(ClientHolder.class, "Client");
        screenToScreenName.put(RecordingHolder.class, "Recording");
        screenToScreenName.put(ChatHolder.class, "Chat");
        screenToScreenName.put(KeyboardHolder.class, "Keybind Manager");
        screenToScreenName.put(MapsHolder.class, "Jello Maps");
        screenToScreenName.put(SnakeHolder.class, "Snake");
        screenToScreenName.put(BirdHolder.class, "Bird");
        screenToScreenName.put(SpotlightHolder.class, "Spotlight");
    }

    public double field41347;
    public int[] field41354 = new int[2];
    public boolean field41357;
    private final List<Integer> keysPressed = new ArrayList<>();
    private final List<Integer> modifiersPressed = new ArrayList<>();
    private final List<Integer> mouseButtonsPressed = new ArrayList<>();
    private final List<Integer> mouseButtonsReleased = new ArrayList<>();
    private final List<Integer> charsTyped = new ArrayList<>();
    private boolean guiBlur = true;
    private boolean hqIngameBlur = true;
    private int dpiScale = 100;
    private boolean screenResizePending;
    private Screen screen;

    public GuiManager() {


        arrowCursor = GLFW.glfwCreateStandardCursor(GLFW.GLFW_ARROW_CURSOR);
        pointingHandCursor = GLFW.glfwCreateStandardCursor(GLFW.GLFW_POINTING_HAND_CURSOR);
        iBeamCursor = GLFW.glfwCreateStandardCursor(GLFW.GLFW_IBEAM_CURSOR);
        GLFW.glfwSetCursor(Minecraft.getInstance().getMainWindow().getHandle(), arrowCursor);
        this.dpiScale = readDpiScale(Client.getInstance().config);
        this.updateFramebufferScale();
    }

    public int getDpiScale() {
        return this.dpiScale;
    }

    public void setDpiScale(int percent) {
        percent = DpiScale.normalize(percent);
        if (this.dpiScale == percent) {
            return;
        }

        Client client = Client.getInstance();
        this.getUIConfig(client.config);
        this.dpiScale = percent;
        client.config.addProperty("dpiScale", this.dpiScale);
        // Rebuild after dispatching the current mouse event, not inside its child iterator.
        this.screenResizePending = true;
        client.saveClientData();
    }

    private static int readDpiScale(JsonObject config) {
        if (config == null || !config.has("dpiScale")) {
            return 100;
        }
        try {
            double value = config.get("dpiScale").getAsDouble();
            return value == 150.0 || value == 175.0 || value == 200.0 ? (int) value : 100;
        } catch (RuntimeException ignored) {
            return 100;
        }
    }

    public static float getDpiMultiplier() {
        Client client = Client.getInstance();
        return client.clientMode == ClientMode.JELLO && client.guiManager != null
                ? DpiScale.multiplier(client.guiManager.dpiScale) : 1.0F;
    }

    public static int getScreenWidth() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getWidth(), getDpiMultiplier());
    }

    public static int getScreenHeight() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getHeight(), getDpiMultiplier());
    }

    /** Logical window dimensions for HUD rendering and edge-anchored placement. */
    public static int getHudWidth() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getWidth(), getDpiMultiplier());
    }

    public static int getHudHeight() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getHeight(), getDpiMultiplier());
    }

    /** Logical vanilla GUI dimensions for HUDs rendered using the GUI scale matrix. */
    public static int getHudScaledWidth() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getScaledWidth(), getDpiMultiplier());
    }

    public static int getHudScaledHeight() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getScaledHeight(), getDpiMultiplier());
    }

    /** Scale used by pixel operations while a custom GUI is being drawn. */
    public static float getRenderScaleFactor() {
        return scaleFactor * getDpiMultiplier();
    }

    public static int getRenderWidth() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getWidth(), getDpiMultiplier());
    }

    public static int getRenderHeight() {
        return DpiScale.logicalSize(Minecraft.getInstance().getMainWindow().getHeight(), getDpiMultiplier());
    }

    public static int getHudMouseX() {
        Minecraft minecraft = Minecraft.getInstance();
        return DpiScale.logicalMouse(minecraft.mouseHelper.getMouseX(), minecraft.getMainWindow().getWidth(), getDpiMultiplier());
    }

    public static int getHudMouseY() {
        Minecraft minecraft = Minecraft.getInstance();
        return DpiScale.logicalMouse(minecraft.mouseHelper.getMouseY(), minecraft.getMainWindow().getHeight(), getDpiMultiplier());
    }

    private void updateFramebufferScale() {
        net.minecraft.client.MainWindow window = Minecraft.getInstance().getMainWindow();
        if (window.getWidth() > 0 && window.getHeight() > 0) {
            scaleFactor = Math.max(1.0F, Math.max(
                    window.getFramebufferWidth() / (float) window.getWidth(),
                    window.getFramebufferHeight() / (float) window.getHeight()));
        }
    }

    private void updateMouseCoordinates() {
        Minecraft mc = Minecraft.getInstance();
        float multiplier = getDpiMultiplier();
        this.field41354[0] = DpiScale.logicalMouse(mc.mouseHelper.getMouseX(), mc.getMainWindow().getWidth(), multiplier);
        this.field41354[1] = DpiScale.logicalMouse(mc.mouseHelper.getMouseY(), mc.getMainWindow().getHeight(), multiplier);
    }

    public static boolean method33457(net.minecraft.client.gui.screen.Screen screen) {
        if (screen instanceof MultiplayerScreen && !(screen instanceof JelloPortalScreen)) {
            Minecraft.getInstance().currentScreen = null;
            Minecraft.getInstance().displayGuiScreen(new JelloPortalScreen(((MultiplayerScreen) screen).parentScreen));
            return true;
        } else if (screen instanceof IngameMenuScreen && !(screen instanceof JelloOptionsButton)) {
            Minecraft.getInstance().currentScreen = null;
            Minecraft.getInstance().displayGuiScreen(new JelloOptionsButton());
            return true;
        } else if (Client.getInstance().clientMode == ClientMode.NOADDONS && screen instanceof MainMenuHolder && !(screen instanceof NoAddonHolder)) {
            Minecraft.getInstance().currentScreen = null;
            Minecraft.getInstance().displayGuiScreen(new NoAddonHolder());
            return true;
        } else {
            return false;
        }
    }
    public Screen getScreen() {
        return this.screen;
    }


    public static Screen handleScreen(net.minecraft.client.gui.screen.Screen screen) {
        if (screen == null) {
            return null;
        } else if (Client.getInstance().clientMode == ClientMode.INDETERMINATE) {
            return new SwitchScreen();
        } else if (method33457(screen)) {
            return null;
        } else if (!replacementScreens.containsKey(screen.getClass())) {
            return null;
        } else {
            try {
                return replacementScreens.get(screen.getClass()).getConstructor().newInstance();
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException |
					 NoSuchMethodException e) {
                Client.logger.error("Error creating replacement screen", e);
            }

			return null;
        }
    }

    public void useClassic() {
        replacementScreens.clear();
        replacementScreens.put(MainMenuHolder.class, ClassicMainScreen.class);
        replacementScreens.put(ClickGuiHolder.class, ClassicClickGui.class);
    }

    public void useJello() {
        replacementScreens.clear();
        replacementScreens.put(MainMenuHolder.class, MainMenuScreen.class);
        replacementScreens.put(ClickGuiHolder.class, ClickGuiScreen.class);
        replacementScreens.put(ClientHolder.class, ContentStoreScreen.class);
        replacementScreens.put(RecordingHolder.class, com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording.RecordingScreen.class);
        replacementScreens.put(ChatHolder.class, ClientChatScreen.class);
        replacementScreens.put(KeyboardHolder.class, KeyboardScreen.class);
        replacementScreens.put(MapsHolder.class, MapsScreen.class);
        replacementScreens.put(SnakeHolder.class, SnakeGameScreen.class);
        replacementScreens.put(BirdHolder.class, BirdGameScreen.class);
        replacementScreens.put(SpotlightHolder.class, SpotlightScreen.class);
        replacementScreens.put(JelloOptionsHolder.class, JelloOptions.class);
        replacementScreens.put(CreditsHolder.class, CreditsScreen.class);
        screenToScreenName.put(ClickGuiHolder.class, "Click GUI");
        screenToScreenName.put(ClientHolder.class, "Client");
        screenToScreenName.put(RecordingHolder.class, "Recording");
        screenToScreenName.put(ChatHolder.class, "Chat");
        screenToScreenName.put(KeyboardHolder.class, "Keybind Manager");
        screenToScreenName.put(MapsHolder.class, "Jello Maps");
        screenToScreenName.put(SnakeHolder.class, "Snake");
        screenToScreenName.put(BirdHolder.class, "Bird");
        screenToScreenName.put(SpotlightHolder.class, "Spotlight");
    }




    public void handleKeyEvent(int key, int action) {
        if (action == 1 || action == 2) {
            this.keysPressed.add(key);
        } else if (action == 0) {
            this.modifiersPressed.add(key);
        }
    }

    public void addTypedChar(int codePoint, int modifiers) {
        this.charsTyped.add(codePoint);
    }

    public void method33455(double var1, double var3) {
        this.field41347 += var3;
    }

    public void onMouseButtonCallback(int button, int action) {
        if (action != 1) {
            if (action == 0) {
                this.mouseButtonsReleased.add(button);
            }
        } else {
            this.mouseButtonsPressed.add(button);
        }
    }

    public void endTick() {
        if (this.screenResizePending) {
            this.onResize();
        }
        if (this.screen != null) {
            this.updateMouseCoordinates();

            for (int key : this.keysPressed) {
                this.onKeyPressed(key);
            }

            for (int modifierPresed : this.modifiersPressed) {
                this.onModifierPressed(modifierPresed);
            }

            for (int var10 : this.mouseButtonsPressed) {
                this.onMouseClick(this.field41354[0], this.field41354[1], var10);
            }

            for (int var11 : this.mouseButtonsReleased) {
                this.onMouseClick2(this.field41354[0], this.field41354[1], var11);
            }

            for (int chr : this.charsTyped) {
                if (this.screen != null) this.screen.charTypedCodePoint(chr);
            }

            this.keysPressed.clear();
            this.modifiersPressed.clear();
            this.mouseButtonsPressed.clear();
            this.mouseButtonsReleased.clear();
            this.charsTyped.clear();
            if (this.field41347 == 0.0) {
                this.field41357 = false;
            } else {
                this.method33465((float) this.field41347);
                this.field41347 = 0.0;
                this.field41357 = true;
            }

            if (this.screenResizePending) {
                this.onResize();
                this.updateMouseCoordinates();
            }
            if (this.screen != null) {
                Screen active = this.screen;
                active.updatePanelDimensions(this.field41354[0], this.field41354[1]);
                if (this.screen == active) active.onFrame();
            }
        }
        // Input received while no custom screen was open must never replay into a later screen.
        this.keysPressed.clear();
        this.modifiersPressed.clear();
        this.mouseButtonsPressed.clear();
        this.mouseButtonsReleased.clear();
        this.charsTyped.clear();
        this.field41347 = 0;
    }

    public void onModifierPressed(int modifier) {
        if (this.screen != null) {
            this.screen.modifierPressed(modifier);
        }
    }

    public void onCharTyped(char chr) {
        if (this.screen != null) {
            this.screen.charTyped(chr);
        }
    }

    public void onKeyPressed(int key) {
        if (this.screen != null) {
            this.screen.keyPressed(key);
        }
    }

    public void renderWatermark() {
        this.endTick();
        if (Minecraft.getInstance().world != null) {
            float previousDpiMultiplier = renderDpiMultiplier;
            renderDpiMultiplier = getDpiMultiplier();
            GL11.glPushMatrix();
            try {
                GL11.glScalef(renderDpiMultiplier, renderDpiMultiplier, 1.0F);
                GL11.glDisable(GL11.GL_LIGHTING);
                int var3 = 0;
                int var4 = 0;
                int var5 = 170;

                if (Minecraft.getInstance().gameSettings.showDebugInfo) {
                    var3 = getHudWidth() / 2 - var5 / 2;
                }

                if (Client.getInstance().clientMode != ClientMode.JELLO) {
                    float var7 = 0.5F + TabGUI.animationProgress.calcPercent() * 0.5F;
                    GL11.glAlphaFunc(516, 0.1F);
                    RenderUtil.drawRoundedRect2(4.0F, 2.0F, 106.0F, 28.0F, RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.6F * var7));
                    RenderUtil.drawString(Resources.bold22, 9.0F, 2.0F, "Sigma", RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.5F * var7));
                    RenderUtil.drawString(
                            Resources.bold22, 8.0F, 1.0F, "Sigma", RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), Math.min(1.0F, var7 * 1.2F))
                    );
                    int var8 = Color.getHSBColor((float) (System.currentTimeMillis() % 4000L) / 4000.0F, 1.0F, 1.0F).getRGB();
                    RenderUtil.drawString(Resources.bold14, 73.0F, 2.0F, Client.FULL_VERSION, RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.5F));
                    RenderUtil.drawString(Resources.bold14, 72.0F, 1.0F, Client.FULL_VERSION, RenderUtil2.applyAlpha(var8, Math.min(1.0F, var7 * 1.4F)));
                } else {
                    if (!(getRenderScaleFactor() > 1.0F)) {
                        Minecraft.getInstance().getTextureManager().bindTexture(new ResourceLocation("com/mentalfrostbyte/gui/resources/sigma/jello_watermark.png"));
                    } else {
                        Minecraft.getInstance().getTextureManager().bindTexture(new ResourceLocation("com/mentalfrostbyte/gui/resources/sigma/jello_watermark@2x.png"));
                    }

                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
                    AbstractGui.blit(new MatrixStack(), var3, var4, 0, 0, (int) 170.0F, (int) 104.0F, (int) 170.0F, (int) 104.0F);

                    RenderSystem.disableBlend();
                }

                EventBus.call(new EventRender2DOffset());
            } finally {
                GL11.glPopMatrix();
                renderDpiMultiplier = previousDpiMultiplier;
                // Item and player models need depth within the HUD, but that depth
                // must not occlude the custom or vanilla screens drawn afterward.
                clearHudDepth();
            }
        }

        com.mentalfrostbyte.jello.util.client.recording.RecordingService.get().beforeCurrentScreen(this.screen);
        if (this.screen != null && Minecraft.getInstance().loadingGui == null) {
            float previousDpiMultiplier = renderDpiMultiplier;
            renderDpiMultiplier = getDpiMultiplier();
            GL11.glPushMatrix();
            try {
                GL11.glScalef(renderDpiMultiplier, renderDpiMultiplier, 1.0F);
                try (UiDrawContext context = UiDrawContext.begin(
                        Minecraft.getInstance().getMainWindow().getFramebufferWidth(),
                        Minecraft.getInstance().getMainWindow().getFramebufferHeight(), getRenderScaleFactor())) {
                    this.screen.render(context, 1.0F);
                }
            } finally {
                GL11.glPopMatrix();
                renderDpiMultiplier = previousDpiMultiplier;
            }
        }
    }

    /** Discard HUD model depth before drawing a screen, without changing color or GL caches. */
    static void clearHudDepth() {
        // Use raw GL only inside the attribute scope so Minecraft's cached state
        // still describes the restored driver state, even after a clipped HUD pass.
        GL11.glPushAttrib(GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_SCISSOR_BIT);
        try {
            GL11.glDepthMask(true);
            GL11.glClearDepth(1.0D);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glPopAttrib();
        }
    }

    public void method33465(float var1) {
        if (this.screen != null && Minecraft.getInstance().loadingGui == null) {
            this.screen.onScroll(var1);
        }
    }

    public void onMouseClick(int mouseX, int mouseY, int mouseButton) {
        if (this.screen != null && Minecraft.getInstance().loadingGui == null) {
            this.screen.onClick(mouseX, mouseY, mouseButton);
        }
    }

    public void onMouseClick2(int mouseX, int mouseY, int mouseButton) {
        if (this.screen != null && Minecraft.getInstance().loadingGui == null) {
            this.screen.onClick2(mouseX, mouseY, mouseButton);
        }
    }

    public void getUIConfig(JsonObject uiConfig) {
        if (this.screen != null) {
            JsonObject var4 = this.screen.toConfigWithExtra(new JsonObject());
            if (var4.size() != 0) {
                uiConfig.add(this.screen.getName(), var4);
            }
        }

        uiConfig.addProperty("guiBlur", this.guiBlur);
        uiConfig.addProperty("hqIngameBlur", this.hqIngameBlur);
        uiConfig.addProperty("hidpicocoa", hidpiCocoa);
        uiConfig.addProperty("dpiScale", this.dpiScale);
    }

    public void setGuiBlur(boolean to) {
        if (this.guiBlur == to) return;
        this.guiBlur = to;
        this.onBlurSettingsChanged();
    }

    public boolean getGuiBlur() {
        return this.guiBlur;
    }

    public void setHqIngameBlur(boolean to) {
        if (this.hqIngameBlur == to) return;
        this.hqIngameBlur = to;
        this.onBlurSettingsChanged();
    }

    /** Effective GPU blur state; GUI Blur is the master switch for every blur path. */
    public boolean getHqIngameBlur() {
        return this.guiBlur && this.hqIngameBlur;
    }

    /** Keep the GPU preference when the master switch is temporarily disabled. */
    public boolean isHqIngameBlurConfigured() {
        return this.hqIngameBlur;
    }

    private void onBlurSettingsChanged() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.getFramebuffer() != null) BlurEngine.invalidateScene();
        if (this.screen != null) this.screen.onFrame();
    }

    public void setHidpiCocoa(boolean var1) {
        hidpiCocoa = var1;
    }

    public boolean getHidpiCocoa() {
        return hidpiCocoa;
    }

    public void loadUIConfig(JsonObject uiConfig) {
        int configuredDpiScale = readDpiScale(uiConfig);
        if (this.dpiScale != configuredDpiScale) {
            this.dpiScale = configuredDpiScale;
            this.screenResizePending = this.screen != null;
        }
        if (this.screen != null) {
            JsonObject var4 = null;

            try {
                var4 = uiConfig.getAsJsonObject(this.screen.getName());
            } catch (Exception var9) {
                var4 = new JsonObject();
            } finally {
                this.screen.loadConfig(var4);
            }
        }

        if (uiConfig.has("guiBlur")) {
            this.setGuiBlur(uiConfig.get("guiBlur").getAsBoolean());
        }

        if (uiConfig.has("hqIngameBlur")) {
            this.setHqIngameBlur(uiConfig.get("hqIngameBlur").getAsBoolean());
        }
    }

    public Class<? extends net.minecraft.client.gui.screen.Screen> method33477(String var1) {
        for (Entry var5 : screenToScreenName.entrySet()) {
            if (var1.equals(var5.getValue())) {
                return (Class<? extends net.minecraft.client.gui.screen.Screen>) var5.getKey();
            }
        }

        return null;
    }

    public String getNameForTarget(Class<? extends net.minecraft.client.gui.screen.Screen> screen) {
        if (screen == null) {
            return "";
        } else {
            for (Entry var5 : screenToScreenName.entrySet()) {
                if (screen == var5.getKey()) {
                    return (String) var5.getValue();
                }
            }

            return "";
        }
    }

    public void onResize() throws JsonParseException {
        if (Minecraft.getInstance().getMainWindow().getWidth() <= 0 || Minecraft.getInstance().getMainWindow().getHeight() <= 0) {
            return;
        }
        this.updateFramebufferScale();
        this.screenResizePending = false;
        if (this.screen instanceof com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording.RecordingScreen recording) {
            recording.resizeViewport();
            return;
        }
        if (this.screen != null) {
            Screen previous = this.screen;
            this.getUIConfig(Client.getInstance().config);
            previous.onRemoved();
            this.screen = null;
            Screen rebuilt;
            try {
                rebuilt = previous.getClass().getConstructor().newInstance();
            } catch (ReflectiveOperationException exc) {
                Client.logger.warn("Unable to rebuild GUI after resize", exc);
                rebuilt = previous;
            }
            this.activateScreen(rebuilt);
        }
    }

    public Screen getCurrentScreen() {
        return this.screen;
    }

    public void handleCurrentScreen() throws JsonParseException {
        this.handleScreen(handleScreen(Minecraft.getInstance().currentScreen));
    }

    public void handleScreen(Screen screen) {
        if (this.screen == screen) return;
        if (this.screen != null) {
            this.getUIConfig(Client.getInstance().config);
            this.screen.onRemoved();
        }
        this.activateScreen(screen);
    }

    private void activateScreen(Screen screen) {
        this.screen = screen;
        try {
            this.loadUIConfig(Client.getInstance().config);
            if (screen != null) {
                screen.onShown();
                this.updateMouseCoordinates();
                screen.updatePanelDimensions(this.field41354[0], this.field41354[1]);
            }
        } catch (RuntimeException | Error failure) {
            if (screen != null) {
                try {
                    screen.onRemoved();
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            this.screen = null;
            throw failure;
        }
    }

    public boolean hasReplacement(net.minecraft.client.gui.screen.Screen screen) {
        return replacementScreens.containsKey(screen.getClass());
    }
}

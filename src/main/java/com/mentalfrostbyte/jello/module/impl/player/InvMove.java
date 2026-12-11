package com.mentalfrostbyte.jello.module.impl.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.KeyboardHolder;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.IGuiEventListener;
import net.minecraft.client.gui.INestedGuiEventHandler;
import net.minecraft.client.gui.recipebook.IRecipeShownListener;
import net.minecraft.client.gui.recipebook.RecipeBookGui;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.inventory.AnvilScreen;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.client.gui.screen.inventory.ContainerScreen;
import net.minecraft.client.gui.screen.inventory.CreativeScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.glfw.GLFW;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Set;

/** Sigma inventory movement, adapted to the native input and sprint-state ownership. */
public class InvMove extends Module {
    private final BooleanSetting aacp = new BooleanSetting("AACP", "Bypass for AACP", true);
    private final BooleanSetting hypixel = new BooleanSetting("Hypixel", "Bypass for Hypixel", false);
    private final Set<KeyBinding> ownedKeys = Collections.newSetFromMap(new IdentityHashMap<>());
    private ClientPlayNetHandler connection;
    private ClientWorld world;
    private ClientPlayerEntity player;
    private boolean sprintSuppressed;
    private boolean sendingSprint;

    public InvMove() {
        super(ModuleCategory.PLAYER, "InvMove", "Move freely in the inventory");
        registerSetting(aacp, hypixel);
        aacp.addObserver(setting -> {
            if (isEnabled() && sameSession()) updateSprintState();
        });
    }

    @Override
    public synchronized void onEnable() {
        discardSession();
    }

    @Override
    public synchronized void onDisable() {
        try {
            restoreSprint();
        } finally {
            releaseKeys(mc.currentScreen == null && canPollMovementKeys());
            discardSession();
        }
    }

    @EventTarget
    public synchronized void onWorldLoad(EventLoadWorld event) {
        // Do not send old sprint state into a replacement world or connection.
        discardSession();
    }

    @Override
    public synchronized JsonObject initialize(JsonObject config) {
        onDisable();
        aacp.resetToDefault();
        hypixel.resetToDefault();
        JsonObject adapted = config.deepCopy();
        if (adapted.has("options") && adapted.get("options").isJsonArray()) {
            JsonArray options = adapted.getAsJsonArray("options");
            boolean hasAacp = false;
            boolean hasHypixel = false;
            String oldMode = null;
            for (JsonElement element : options) {
                if (!element.isJsonObject()) continue;
                JsonObject option = element.getAsJsonObject();
                if (!option.has("name")) continue;
                String name = option.get("name").getAsString();
                hasAacp |= "AACP".equals(name);
                hasHypixel |= "Hypixel".equals(name);
                if ("Mode".equals(name) && option.has("value")) oldMode = option.get("value").getAsString();
            }
            if (oldMode != null) {
                if (!hasAacp) options.add(booleanOption("AACP", "Grim".equals(oldMode) || "Grim 2".equals(oldMode)));
                if (!hasHypixel) options.add(booleanOption("Hypixel", "Watchdog".equals(oldMode)));
            }
        }
        super.initialize(adapted);
        return config;
    }

    @EventTarget
    public synchronized void onKeyPress(EventKeyPress event) {
        if (event.cancelled || event.isPressed() || !prepare() || mc.gameSettings == null) return;
        KeyBinding inventory = mc.gameSettings.keyBindInventory;
        if (inventory != null && inventory.keyCode.getType() == InputMappings.Type.KEYSYM
                && event.getKey() == inventory.keyCode.getKeyCode() && player.isSprinting()) {
            // The key event runs before Minecraft opens the inventory screen.
            sendSprint(false);
        }
    }

    @EventTarget
    public synchronized void onUpdate(EventUpdate event) {
        if (!prepare()) return;
        updateSprintState();
        if (!canPollMovementKeys() || !shouldPollScreen() || !acceptsScreen(mc.currentScreen)) {
            releaseKeys(mc.currentScreen == null && canPollMovementKeys());
            return;
        }
        for (Iterator<KeyBinding> iterator = ownedKeys.iterator(); iterator.hasNext();) {
            KeyBinding key = iterator.next();
            if (!pollableBinding(key)) {
                key.pressed = false;
                iterator.remove();
            }
        }
        for (KeyBinding key : mc.gameSettings.keyBindings) {
            if (!pollableBinding(key)) continue;
            // Sigma writes held state directly. setPressed would toggle sprint every tick
            // when the vanilla Toggle Sprint accessibility option is enabled.
            key.pressed = physicalKeyDown(key);
            ownedKeys.add(key);
        }
    }

    @EventTarget
    @LowestPriority
    public synchronized void onSendPacket(EventSendPacket event) {
        if (event.cancelled || sendingSprint || !prepare()) return;
        if (blocksServerSprint() && event.packet instanceof CEntityActionPacket action
                && action.getAction() == CEntityActionPacket.Action.START_SPRINTING) {
            sprintSuppressed = true;
            event.cancelled = true;
        }
    }

    @EventTarget
    public synchronized void onMove(EventMove event) {
        if (!event.cancelled && prepare() && hypixel.getCurrentValue() && mc.currentScreen instanceof ContainerScreen) {
            // Scale the requested horizontal displacement before native collision resolution.
            // Keep Y and the entity's original velocity vector intact.
            event.setVector(new Vector3d(event.getX() * 0.7, event.getY(), event.getZ() * 0.7));
        }
    }

    private boolean blocksServerSprint() {
        // The reference's negated OR is always true; the intended boundary is either GUI.
        return aacp.getCurrentValue()
                && (mc.currentScreen instanceof InventoryScreen || mc.currentScreen instanceof ChestScreen);
    }

    private void updateSprintState() {
        boolean suppress = blocksServerSprint();
        if (suppress && !sprintSuppressed) {
            sprintSuppressed = true;
            if (player.isSprinting() || player.serverSprintState) sendSprint(false);
        } else if (!suppress) {
            restoreSprint();
        }
    }

    private void restoreSprint() {
        if (!sprintSuppressed) return;
        sprintSuppressed = false;
        // Native sendSprintingPacket remembers even a cancelled START packet as sent.
        // Explicitly synchronize on exit rather than trusting that cached flag.
        if (sameSession() && player.isSprinting()) sendSprint(true);
    }

    private void sendSprint(boolean sprinting) {
        sendingSprint = true;
        try {
            connection.sendPacket(new CEntityActionPacket(player, sprinting
                    ? CEntityActionPacket.Action.START_SPRINTING : CEntityActionPacket.Action.STOP_SPRINTING));
            player.serverSprintState = sprinting;
        } finally {
            sendingSprint = false;
        }
    }

    private boolean sameSession() {
        return player != null && world != null && connection != null && mc.player == player && mc.world == world
                && mc.getConnection() == connection && connection.getNetworkManager() != null
                && connection.getNetworkManager().isChannelOpen();
    }

    private boolean prepare() {
        if (!isEnabled()) return false;
        if (!sameSession()) {
            discardSession();
            player = mc.player;
            world = mc.world;
            connection = mc.getConnection();
        }
        return sameSession();
    }

    private boolean shouldPollScreen() {
        Client client = Client.getInstance();
        return mc.currentScreen instanceof ContainerScreen
                || client != null && client.playerTracker != null && client.playerTracker.focusGameTicks() <= 1;
    }

    private boolean pollableBinding(KeyBinding key) {
        if (key == null || key.keyCode.getType() != InputMappings.Type.KEYSYM) return false;
        int code = key.keyCode.getKeyCode();
        return code > 4 && code <= GLFW.GLFW_KEY_LAST
                && !key.keyCode.equals(mc.gameSettings.keyBindSneak.keyCode);
    }

    private void releaseKeys(boolean restorePhysical) {
        for (KeyBinding key : ownedKeys) key.pressed = restorePhysical && pollableBinding(key) && physicalKeyDown(key);
        ownedKeys.clear();
    }

    private void discardSession() {
        releaseKeys(false);
        sprintSuppressed = false;
        connection = null;
        world = null;
        player = null;
    }

    protected boolean canPollMovementKeys() {
        return mc.gameSettings != null && mc.gameSettings.keyBindings != null
                && mc.getMainWindow() != null && mc.isGameFocused();
    }

    protected boolean physicalKeyDown(KeyBinding key) {
        return GLFW.glfwGetKey(mc.getMainWindow().getHandle(), key.keyCode.getKeyCode()) == GLFW.GLFW_PRESS;
    }

    static boolean acceptsScreen(Screen screen) {
        if (screen instanceof ChatScreen || screen instanceof AnvilScreen || screen instanceof KeyboardHolder
                || screen instanceof CreativeScreen creative && creative.getSelectedTabIndex() == 5) return false;
        if (hasFocusedText(screen)) return false;
        if (screen instanceof IRecipeShownListener recipes) {
            RecipeBookGui book = recipes.getRecipeGui();
            if (book != null && screen.getEventListeners().contains(book) && book.isVisible()) return false;
        }
        Client client = Client.getInstance();
        return client == null || client.guiManager == null || client.guiManager.getCurrentScreen() == null
                || !client.guiManager.getCurrentScreen().method13227();
    }

    private static boolean hasFocusedText(IGuiEventListener listener) {
        if (listener instanceof TextFieldWidget text) return text.isFocused() && text.getVisible();
        if (listener instanceof INestedGuiEventHandler nested) {
            for (IGuiEventListener child : nested.getEventListeners()) if (hasFocusedText(child)) return true;
        }
        return false;
    }

    private static JsonObject booleanOption(String name, boolean value) {
        JsonObject option = new JsonObject();
        option.addProperty("name", name);
        option.addProperty("value", value);
        return option;
    }
}

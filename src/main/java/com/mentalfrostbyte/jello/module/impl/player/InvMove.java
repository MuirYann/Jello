package com.mentalfrostbyte.jello.module.impl.player;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventSprint;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveButton;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import io.netty.buffer.Unpooled;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.IGuiEventListener;
import net.minecraft.client.gui.INestedGuiEventHandler;
import net.minecraft.client.gui.recipebook.IRecipeShownListener;
import net.minecraft.client.gui.recipebook.RecipeBookGui;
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
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.Container;
import net.minecraft.network.IPacket;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SCloseWindowPacket;
import net.minecraft.network.play.server.SOpenHorseWindowPacket;
import net.minecraft.network.play.server.SOpenWindowPacket;
import net.minecraft.potion.Effects;
import org.lwjgl.glfw.GLFW;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Rise-style inventory movement, with native click transactions kept intact. */
public class InvMove extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", "Inventory movement mode", 0,
            "Normal", "Buffer Abuse", "Cancel", "Grim", "Grim 2", "Watchdog");
    private final Set<KeyBinding> ownedKeys = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ArrayDeque<CClickWindowPacket> clicks = new ArrayDeque<>();
    private ClientPlayNetHandler connection;
    private ClientWorld world;
    private ClientPlayerEntity player;
    private Container container;
    private String activeMode = "Normal";
    private int passedClicks;
    private int bufferUpdates = -1;
    private int bufferWindow = -1;
    private int lastUpdateTick = Integer.MIN_VALUE;
    private int sprintUntilTick = Integer.MIN_VALUE;
    private int clickTick = Integer.MIN_VALUE;
    private int clicksThisTick;
    private boolean inventoryClicking;
    private long inputBlockedUntil;
    private Container measuredChest;
    private int chestOpenedTick;
    private int openRequestTick = Integer.MIN_VALUE;
    private int openLatencyTicks;
    private boolean chestOpenConfirmed;

    /** Legacy status field; packet cancellation never depends on it. */
    @Deprecated
    public boolean field23757;

    public InvMove() {
        super(ModuleCategory.PLAYER, "InvMove", "Move freely in the inventory");
        registerSetting(mode);
        registerSetting(new NumberSetting<>("Clicks", "Buffer Abuse: passed clicks before a short buffer", 3, 2, 10, 1));
        registerSetting(new NumberSetting<>("Manager Extra Sprint Ticks", "Grim: stop sprinting after inventory clicks", 9, 0, 20, 1));
        registerSetting(new BooleanSetting("Prediction Mode", "Watchdog: block jumping and movement in air or with Speed", false));
        registerSetting(new NumberSetting<>("Ticks", "Watchdog: chest latency allowance in ticks", 1, 1, 20, 1));
        registerSetting(new BooleanSetting("Measure Chest Open", "Watchdog: measure interaction to chest GUI latency", true));
        mode.addObserver(setting -> changeMode());
    }

    @Override
    public synchronized void onEnable() {
        discardSession();
        activeMode = selectedMode();
    }

    @Override
    public synchronized void onDisable() {
        try {
            flushClicks();
        } finally {
            releaseKeys(mc.currentScreen == null && canPollMovementKeys());
            discardSession();
        }
    }

    @EventTarget
    public synchronized void onWorldLoad(EventLoadWorld event) {
        // A packet from an old world must never enter the next connection/window.
        discardSession();
    }

    @Override
    public synchronized JsonObject initialize(JsonObject config) {
        flushClicks();
        discardSession();
        boolean hasMode = false;
        boolean legacyGrim = false;
        boolean legacyWatchdog = false;
        if (config.has("options") && config.get("options").isJsonArray()) {
            for (JsonElement element : config.getAsJsonArray("options")) {
                if (!element.isJsonObject()) continue;
                JsonObject option = element.getAsJsonObject();
                if (!option.has("name")) continue;
                String name = option.get("name").getAsString();
                hasMode |= "Mode".equals(name);
                if (option.has("value") && "AACP".equals(name)) legacyGrim = option.get("value").getAsBoolean();
                if (option.has("value") && "Hypixel".equals(name)) legacyWatchdog = option.get("value").getAsBoolean();
            }
        }
        JsonObject result = super.initialize(config);
        if (!hasMode) mode.setCurrentValue(legacyWatchdog ? "Watchdog" : legacyGrim ? "Grim" : "Normal");
        changeMode();
        return result;
    }

    public boolean isGrimBypass() {
        return "Grim".equals(selectedMode());
    }

    public int getExtraSprintTicks() {
        return integerSetting("Manager Extra Sprint Ticks", 0, 20);
    }

    private String selectedMode() {
        String selected = mode.getCurrentValue();
        return mode.getAvailableModes().contains(selected) ? selected : "Normal";
    }

    private synchronized void changeMode() {
        if (selectedMode().equals(activeMode)) return;
        flushClicks();
        releaseKeys(false);
        resetModeState();
        activeMode = selectedMode();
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
            if (!sameSession()) return false;
        }
        changeMode();
        if (container != player.openContainer) {
            flushClicks();
            resetBuffer();
            inventoryClicking = false;
            inputBlockedUntil = 0L;
            container = player.openContainer;
        }
        updateChestState();
        return true;
    }

    @EventTarget
    public synchronized void onUpdate(EventUpdate event) {
        if (!prepare()) return;
        if (lastUpdateTick != player.ticksExisted) {
            lastUpdateTick = player.ticksExisted;
            if (bufferUpdates >= 0 && ++bufferUpdates >= 2) flushClicks();
        }
        if (acceptsScreen(mc.currentScreen) && canPollMovementKeys()) {
            for (KeyBinding key : movementKeys()) {
                if (key == null) continue;
                key.setPressed(physicalKeyDown(key));
                ownedKeys.add(key);
            }
        } else {
            releaseKeys(mc.currentScreen == null && canPollMovementKeys());
        }
        field23757 = suppressSprint();
        if (field23757) player.setSprinting(false);
    }

    @EventTarget
    @LowestPriority
    public synchronized void onSendPacket(EventSendPacket event) {
        if (!prepare()) return;
        IPacket<?> packet = event.packet;
        if (packet instanceof CCloseWindowPacket || packet instanceof CClientStatusPacket status
                && status.getStatus() == CClientStatusPacket.State.OPEN_INVENTORY
                || packet instanceof CEntityActionPacket action && action.getAction() == CEntityActionPacket.Action.OPEN_INVENTORY) {
            flushClicks();
            resetBuffer();
        }
        if (event.cancelled) return;
        if ("Cancel".equals(activeMode)) {
            if (packet instanceof CClientStatusPacket status && status.getStatus() == CClientStatusPacket.State.OPEN_INVENTORY
                    || packet instanceof CEntityActionPacket action && action.getAction() == CEntityActionPacket.Action.OPEN_INVENTORY
                    || packet instanceof CCloseWindowPacket close && playerWindowClose(close)) event.cancelled = true;
            return;
        }
        if (packet instanceof CClickWindowPacket click) {
            if ("Grim".equals(activeMode)) {
                int tick = player.ticksExisted;
                clicksThisTick = clickTick == tick ? clicksThisTick + 1 : 1;
                clickTick = tick;
                sprintUntilTick = Math.max(sprintUntilTick, tick + clicksThisTick + getExtraSprintTicks());
                player.setSprinting(false);
                // Let the vanilla sender update serverSprintState; never cancel START_SPRINTING.
                player.sendSprintingPacket();
            }
            if ("Watchdog".equals(activeMode) && mc.currentScreen instanceof InventoryScreen
                    && acceptsScreen(mc.currentScreen) && click.getClickType() == ClickType.PICKUP
                    && !click.getClickedItem().isEmpty()) {
                if (!inventoryClicking) inputBlockedUntil = nowNanos() + 60_000_000L;
                inventoryClicking = true;
                player.setSprinting(false);
                player.sendSprintingPacket();
            }
            if ("Buffer Abuse".equals(activeMode) && container != null && click.getWindowId() == container.windowId) {
                if (bufferWindow != click.getWindowId()) {
                    flushClicks();
                    resetBuffer();
                    bufferWindow = click.getWindowId();
                }
                if (bufferUpdates >= 0) {
                    // Keep the exact action number, stack and click mode produced by slotClick.
                    clicks.addLast(click);
                    event.cancelled = true;
                } else if (++passedClicks >= integerSetting("Clicks", 2, 10)) {
                    passedClicks = 0;
                    bufferUpdates = 0;
                }
            } else if (!clicks.isEmpty()) {
                flushClicks();
            }
        } else if ("Watchdog".equals(activeMode) && !(mc.currentScreen instanceof ChestScreen)
                && (packet instanceof CPlayerTryUseItemOnBlockPacket
                || packet instanceof CUseEntityPacket use && use.getAction() != CUseEntityPacket.Action.ATTACK)) {
            openRequestTick = player.ticksExisted;
        }
    }

    @EventTarget
    public synchronized void onReceivePacket(EventReceivePacket event) {
        if (!isEnabled() || event.cancelled) return;
        if (event.packet instanceof SCloseWindowPacket) {
            // The server has already invalidated this window; replaying queued clicks is stale.
            clicks.clear();
            resetBuffer();
            inventoryClicking = false;
            inputBlockedUntil = 0L;
            measuredChest = null;
            chestOpenConfirmed = false;
            releaseKeys(false);
            return;
        }
        if (!prepare()) return;
        if (event.packet instanceof SOpenWindowPacket || event.packet instanceof SOpenHorseWindowPacket) {
            flushClicks();
            resetBuffer();
            inventoryClicking = false;
            inputBlockedUntil = 0L;
            measuredChest = null;
            chestOpenConfirmed = false;
        }
    }

    @EventTarget
    @LowestPriority
    public synchronized void onSprint(EventSprint event) {
        if (!prepare()) return;
        field23757 = suppressSprint();
        if (field23757) {
            event.cancelled = true;
            player.setSprinting(false);
        }
    }

    @EventTarget
    @LowestPriority
    public synchronized void onMoveButton(EventMoveButton event) {
        if (!prepare()) return;
        if (blocksMovementInput()) {
            event.forward = event.back = event.left = event.right = event.jump = false;
        } else if (watchdogActive() && getBooleanValueFromSettingName("Prediction Mode")) {
            event.jump = false;
        }
    }

    @EventTarget
    @LowestPriority
    public synchronized void onMoveInput(EventMoveInput event) {
        if (!prepare()) return;
        if (blocksMovementInput()) {
            event.forward = event.strafe = 0.0F;
            event.jumping = false;
        } else if (watchdogActive() && getBooleanValueFromSettingName("Prediction Mode")) {
            event.jumping = false;
        }
    }

    @EventTarget
    @LowestPriority
    public synchronized void onJump(EventJump event) {
        if (prepare() && (bufferUpdates >= 0 || watchdogActive() && getBooleanValueFromSettingName("Prediction Mode"))) {
            event.cancelled = true;
        }
    }

    /** Compatibility hook: movement, gravity and step collision belong to the native physics path. */
    public synchronized void onMove(EventMove event) {
        // Input is restricted before acceleration. Editing the displacement here retains the old
        // velocity and disagrees with the movement/buttons sent to modern servers, especially on steps.
    }

    private boolean blocksMovementInput() {
        return bufferUpdates >= 0 || watchdogBlocksInput()
                || watchdogActive() && !getBooleanValueFromSettingName("Prediction Mode")
                    && (!player.isOnGround() || mc.gameSettings.keyBindJump.isKeyDown());
    }

    private boolean suppressSprint() {
        return (("Grim".equals(activeMode) || "Grim 2".equals(activeMode))
                && (mc.currentScreen instanceof InventoryScreen || mc.currentScreen instanceof ChestScreen))
                || "Grim".equals(activeMode) && player.ticksExisted < sprintUntilTick
                || watchdogActive() || bufferUpdates >= 0;
    }

    private boolean watchdogActive() {
        return "Watchdog".equals(activeMode) && acceptsScreen(mc.currentScreen)
                && (mc.currentScreen instanceof ChestScreen || inventoryClicking);
    }

    private boolean watchdogBlocksInput() {
        if (!watchdogActive()) return false;
        if (mc.currentScreen instanceof ChestScreen && chestOpenConfirmed && player.ticksExisted % 5 != 0) return true;
        if (inventoryClicking && nowNanos() < inputBlockedUntil) return true;
        return getBooleanValueFromSettingName("Prediction Mode") && (!player.isOnGround() || player.isPotionActive(Effects.SPEED));
    }

    private void updateChestState() {
        if (!(mc.currentScreen instanceof InventoryScreen)) {
            inventoryClicking = false;
            inputBlockedUntil = 0L;
        }
        if (!(mc.currentScreen instanceof ChestScreen) || container == null) {
            measuredChest = null;
            chestOpenConfirmed = false;
            return;
        }
        if (measuredChest != container) {
            measuredChest = container;
            chestOpenedTick = player.ticksExisted;
            long elapsed = (long) player.ticksExisted - openRequestTick;
            openLatencyTicks = elapsed >= 0 && elapsed <= 40 ? (int) elapsed : 0;
            openRequestTick = Integer.MIN_VALUE;
        }
        chestOpenConfirmed = !getBooleanValueFromSettingName("Measure Chest Open")
                || player.ticksExisted - chestOpenedTick >= Math.max(0, openLatencyTicks - integerSetting("Ticks", 1, 20));
    }

    private void flushClicks() {
        if (!sameSession()) clicks.clear();
        else {
            while (!clicks.isEmpty()) {
                connection.getNetworkManager().sendNoEventPacket(clicks.peekFirst());
                clicks.removeFirst();
            }
        }
        bufferUpdates = -1;
    }

    private void resetBuffer() {
        passedClicks = 0;
        bufferUpdates = -1;
        bufferWindow = -1;
    }

    private void resetModeState() {
        resetBuffer();
        lastUpdateTick = clickTick = sprintUntilTick = Integer.MIN_VALUE;
        clicksThisTick = 0;
        inventoryClicking = chestOpenConfirmed = field23757 = false;
        inputBlockedUntil = 0L;
        measuredChest = null;
        openRequestTick = Integer.MIN_VALUE;
        openLatencyTicks = 0;
    }

    private void discardSession() {
        clicks.clear();
        releaseKeys(false);
        resetModeState();
        connection = null;
        world = null;
        player = null;
        container = null;
    }

    private KeyBinding[] movementKeys() {
        return new KeyBinding[]{mc.gameSettings.keyBindForward, mc.gameSettings.keyBindBack,
                mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindRight, mc.gameSettings.keyBindJump};
    }

    private void releaseKeys(boolean restorePhysical) {
        for (KeyBinding key : ownedKeys) key.setPressed(restorePhysical && physicalKeyDown(key));
        ownedKeys.clear();
    }

    protected boolean canPollMovementKeys() {
        return mc.gameSettings != null && mc.getMainWindow() != null && mc.isGameFocused();
    }

    protected boolean physicalKeyDown(KeyBinding key) {
        int code = key.keyCode.getKeyCode();
        long handle = mc.getMainWindow().getHandle();
        if (key.keyCode.getType() == InputMappings.Type.KEYSYM && code >= GLFW.GLFW_KEY_SPACE && code <= GLFW.GLFW_KEY_LAST) {
            return GLFW.glfwGetKey(handle, code) == GLFW.GLFW_PRESS;
        }
        if (key.keyCode.getType() == InputMappings.Type.MOUSE && code >= 0 && code <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
            return GLFW.glfwGetMouseButton(handle, code) == GLFW.GLFW_PRESS;
        }
        return false;
    }

    protected long nowNanos() {
        return System.nanoTime();
    }

    static boolean acceptsScreen(Screen screen) {
        // Restrict takeover to containers; chat, signs/books and both ClickGUIs retain all input.
        if (!(screen instanceof ContainerScreen || screen instanceof InventoryScreen) || screen instanceof AnvilScreen
                || screen instanceof CreativeScreen creative && creative.getSelectedTabIndex() == 5) return false;
        if (hasFocusedText(screen)) return false;
        if (screen instanceof IRecipeShownListener recipes) {
            RecipeBookGui book = recipes.getRecipeGui();
            // Its search field is private, so conservatively yield while the recipe book is visible.
            if (book != null && screen.getEventListeners().contains(book) && book.isVisible()) return false;
        }
        Client client = Client.getInstance();
        return client == null || client.guiManager == null || client.guiManager.getScreen() == null;
    }

    private static boolean hasFocusedText(IGuiEventListener listener) {
        if (listener instanceof TextFieldWidget text) return text.isFocused() && text.getVisible();
        if (listener instanceof INestedGuiEventHandler nested) {
            for (IGuiEventListener child : nested.getEventListeners()) if (hasFocusedText(child)) return true;
        }
        return false;
    }

    private static boolean playerWindowClose(CCloseWindowPacket packet) {
        // MCP exposes no window-id accessor on this packet. Decode its single-byte wire field.
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer(1));
        try {
            packet.writePacketData(buffer);
            return buffer.readUnsignedByte() == 0;
        } catch (IOException exception) {
            return false;
        } finally {
            buffer.release();
        }
    }

    private int integerSetting(String name, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, Math.round(getNumberValueBySettingName(name))));
    }
}

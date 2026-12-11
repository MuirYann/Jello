package com.mentalfrostbyte.jello.module.impl.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.KeyboardHolder;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.game.player.tracker.PlayerStateTracker;
import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.recipebook.RecipeBookGui;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.inventory.AnvilScreen;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.client.gui.screen.inventory.ContainerScreen;
import net.minecraft.client.gui.screen.inventory.CreativeScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.settings.ToggleableKeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.profiler.EmptyProfiler;
import net.minecraft.profiler.IProfiler;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Runs the production Sigma InvMove handlers without a native window, game or server. */
public final class InvMoveCheck {
    private static int checks;

    public static void main(String[] args) {
        int exit = 0;
        try {
            net.minecraft.util.SharedConstants.useDatafixers = false;
            check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
            net.minecraft.tags.TagRegistryManager.checkHelperRegistrations();
            net.minecraft.tags.TagRegistryManager.fetchTags();
            Fixture f = new Fixture();
            settingsCompatibility(f);
            keyboardOwnership(f);
            screenBoundaries(f);
            sprintPackets(f);
            nativeTransactions(f);
            hypixelMovement(f);
            sessionBoundaries(f);
            fractionalCollisionReplay(f);
            System.out.println("InvMoveCheck: " + checks + " assertions passed");
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void settingsCompatibility(Fixture f) {
        f.start();
        check(f.module.getSettingMap().keySet().equals(Set.of("AACP", "Hypixel"))
                && flag(f.module, "AACP") && !flag(f.module, "Hypixel"), "reference settings and defaults are exact");
        flag(f.module, "AACP", false);
        flag(f.module, "Hypixel", true);
        JsonObject saved = f.module.buildUpModuleData(new JsonObject());
        TestInvMove copy = new TestInvMove();
        copy.initialize(saved);
        check(!flag(copy, "AACP") && flag(copy, "Hypixel")
                && saved.getAsJsonArray("options").size() == 2, "two independent Boolean settings round-trip");
        for (String oldMode : List.of("Normal", "Buffer Abuse", "Cancel", "Grim", "Grim 2", "Watchdog")) {
            JsonObject config = profile();
            config.getAsJsonArray("options").add(option("Mode", oldMode));
            String before = config.toString();
            check(f.module.initialize(config) == config && before.equals(config.toString()), "migration leaves the caller's profile unchanged");
            check(flag(f.module, "AACP") == oldMode.startsWith("Grim")
                    && flag(f.module, "Hypixel") == oldMode.equals("Watchdog"), "compatible flags migrate from " + oldMode);
        }
        JsonObject explicit = profile();
        explicit.getAsJsonArray("options").add(option("Mode", "Watchdog"));
        explicit.getAsJsonArray("options").add(option("AACP", true));
        explicit.getAsJsonArray("options").add(option("Hypixel", false));
        f.module.initialize(explicit);
        check(flag(f.module, "AACP") && !flag(f.module, "Hypixel"), "explicit reference flags override retired modes");
        f.module.initialize(profile());
        check(flag(f.module, "AACP") && !flag(f.module, "Hypixel"), "missing flags reset to reference defaults instead of previous profile values");
    }

    private static void keyboardOwnership(Fixture f) {
        f.start();
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.module.down.addAll(List.of(f.settings.keyBindings));
        f.settings.keyBindSneak.pressed = true;
        f.settings.keyBindAttack.pressed = true;
        f.tick();
        check(f.settings.keyBindForward.pressed && f.settings.keyBindBack.pressed && f.settings.keyBindLeft.pressed
                && f.settings.keyBindRight.pressed && f.settings.keyBindJump.pressed, "container polling restores movement bindings");
        check(f.settings.keyBindSprint.pressed && f.settings.keyBindInventory.pressed && f.extra.pressed,
                "reference polling includes sprint, inventory and other keyboard bindings");
        check(f.settings.keyBindSneak.pressed && f.settings.keyBindAttack.pressed && !f.settings.keyBindUseItem.pressed,
                "sneak and mouse bindings remain untouched");
        check(!f.sameAsSneak.pressed && !f.invalid.pressed && !f.mouseFourth.pressed && !f.scancode.pressed,
                "same-sneak keycode, invalid, mouse and scancode bindings are never polled");
        f.tick();
        check(f.settings.keyBindSprint.pressed, "held toggle-sprint uses direct state without oscillating each tick");
        f.module.down.remove(f.settings.keyBindForward);
        f.tick();
        check(!f.settings.keyBindForward.pressed, "released physical key updates immediately");
        f.module.poll = false;
        f.tick();
        check(!f.settings.keyBindSprint.pressed && !f.extra.pressed && f.settings.keyBindAttack.pressed
                && f.settings.keyBindSneak.pressed, "focus loss releases only owned keyboard states");
        f.module.poll = true;
        f.tick();
        f.module.onDisable();
        check(!f.settings.keyBindJump.pressed && !f.extra.pressed, "disable in GUI releases owned keys");
        f.module.onEnable();
        f.tick();
        f.minecraft.currentScreen = null;
        f.module.onDisable();
        check(f.settings.keyBindBack.pressed && f.extra.pressed && !f.settings.keyBindForward.pressed,
                "disable after GUI close retains physically held keys for native input");
    }

    private static void screenBoundaries(Fixture f) throws Exception {
        f.start();
        set(PlayerStateTracker.class, Client.getInstance().playerTracker, "focusGameTicks", 0);
        f.module.down.add(f.settings.keyBindForward);
        f.minecraft.currentScreen = new ClickGuiHolder(new StringTextComponent("ClickGUI"));
        f.tick();
        check(f.settings.keyBindForward.pressed, "reference focus grace permits ClickGUI movement while not typing");
        f.minecraft.currentScreen = (ChatScreen) unsafe().allocateInstance(ChatScreen.class);
        f.tick();
        check(!f.settings.keyBindForward.pressed, "chat releases owned input");
        check(!InvMove.acceptsScreen(new AnvilScreen(null, f.player.inventory, new StringTextComponent("Anvil")))
                && !InvMove.acceptsScreen(new KeyboardHolder(new StringTextComponent("Keyboard"))), "anvil and keybind manager are excluded");
        check(!InvMove.acceptsScreen(new TextContainer(f.player)), "focused native text widget excludes a container");
        CreativeScreen creative = (CreativeScreen) unsafe().allocateInstance(CreativeScreen.class);
        set(CreativeScreen.class, null, "selectedTabIndex", 5);
        check(!InvMove.acceptsScreen(creative), "creative search tab is excluded");
        set(CreativeScreen.class, null, "selectedTabIndex", 0);
        RecipeInventory recipes = new RecipeInventory(f.player);
        check(!InvMove.acceptsScreen(recipes), "visible recipe search retains input ownership");
        GuiManager manager = (GuiManager) unsafe().allocateInstance(GuiManager.class);
        TypingScreen text = (TypingScreen) unsafe().allocateInstance(TypingScreen.class);
        text.typing = true;
        set(GuiManager.class, manager, "screen", text);
        Client.getInstance().guiManager = manager;
        check(!InvMove.acceptsScreen(null), "custom focused text prevents polling");
        text.typing = false;
        check(InvMove.acceptsScreen(null), "custom GUI without focused text retains reference movement behavior");
        Client.getInstance().guiManager = null;
        f.minecraft.currentScreen = new ClickGuiHolder(new StringTextComponent("ClickGUI"));
        set(PlayerStateTracker.class, Client.getInstance().playerTracker, "focusGameTicks", 2);
        f.tick();
        check(!f.settings.keyBindForward.pressed, "non-container grace ends after one focused-game tick");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.tick();
        check(f.settings.keyBindForward.pressed, "actual containers ignore the focus grace counter");
    }

    private static void sprintPackets(Fixture f) {
        f.start();
        f.player.sprinting = f.player.serverSprintState = true;
        f.tick();
        check(f.sent().isEmpty(), "AACP has no outside-GUI sprint suppression");
        f.module.onKeyPress(new EventKeyPress(69, false, null));
        check(f.sent().size() == 1 && action(f.sent().get(0), false) && f.player.sprinting && !f.player.serverSprintState,
                "inventory key sends STOP before opening without clearing local sprint");
        f.module.onKeyPress(new EventKeyPress(69, true, null));
        f.module.onKeyPress(new EventKeyPress(70, false, null));
        check(f.sent().size() == 1, "repeat and unrelated keys cannot duplicate the inventory-key STOP");
        f.sent().clear();
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.tick();
        check(f.sent().size() == 1 && action(f.sent().get(0), false), "entering inventory AACP sends a STOP transition");
        f.tick();
        check(f.sent().size() == 1, "stable inventory state does not spam STOP packets");
        f.player.sendSprintingPacket();
        check(f.sent().size() == 1 && f.player.serverSprintState, "native sender's cancelled START updates its cache as in production");
        f.minecraft.currentScreen = null;
        f.tick();
        check(f.sent().size() == 2 && action(f.sent().get(1), true) && f.player.serverSprintState,
                "GUI exit explicitly restores START despite native sender's cancelled-packet cache");
        f.send(new CEntityActionPacket(f.player, CEntityActionPacket.Action.START_SPRINTING));
        check(f.sent().size() == 3, "AACP permits START outside inventory and chest");
        f.chest();
        f.tick();
        check(action(f.sent().get(3), false), "chest transition has the same AACP boundary");
        flag(f.module, "AACP", false);
        check(action(f.sent().get(4), true), "turning AACP off restores held sprint immediately");
        f.send(new CEntityActionPacket(f.player, CEntityActionPacket.Action.START_SPRINTING));
        check(f.sent().size() == 6, "AACP=false permits inventory START packets");
        flag(f.module, "AACP", true);
        f.module.onDisable();
        check(action(f.sent().get(f.sent().size() - 1), true), "disable restores server sprint while enabled hooks are still registered");
        f.start();
        flag(f.module, "AACP", false);
        f.player.sprinting = true;
        f.module.onKeyPress(new EventKeyPress(69, false, null));
        check(f.sent().size() == 1 && action(f.sent().get(0), false), "reference inventory-key STOP is independent of AACP");
    }

    private static void nativeTransactions(Fixture f) {
        f.start();
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        CClickWindowPacket click = new CClickWindowPacket(0, 9, 0, ClickType.PICKUP,
                new ItemStack(Items.STONE), (short) 17);
        CClientStatusPacket open = new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY);
        CCloseWindowPacket close = new CCloseWindowPacket(0);
        for (IPacket<?> packet : List.of(click, open, close)) f.send(packet);
        check(f.sent().equals(List.of(click, open, close)), "native click and open/close packets pass once with exact object and order");
        EventSendPacket cancelled = new EventSendPacket(click);
        cancelled.cancelled = true;
        f.module.onSendPacket(cancelled);
        f.tick(); f.tick();
        check(cancelled.cancelled && f.sent().size() == 3, "retired buffers never resurrect another module's cancelled click");
    }

    private static void hypixelMovement(Fixture f) {
        f.start();
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        Vector3d velocity = new Vector3d(0.3, -0.2, 0.4);
        EventMove event = new EventMove(velocity);
        f.module.onMove(event);
        check(event.vector == velocity, "Hypixel=false leaves native displacement untouched");
        flag(f.module, "Hypixel", true);
        f.module.onMove(event);
        check(close(event.getX(), 0.21) && event.getY() == -0.2 && close(event.getZ(), 0.28), "Hypixel scales X/Z by reference factor 0.7 and preserves Y");
        check(velocity.x == 0.3 && velocity.z == 0.4, "event adaptation does not overwrite the player's original velocity object");
        f.minecraft.currentScreen = new AnvilScreen(null, f.player.inventory, new StringTextComponent("Anvil"));
        event = new EventMove(new Vector3d(1, 0.42, -1));
        f.module.onMove(event);
        check(event.getX() == 0.7 && event.getY() == 0.42 && event.getZ() == -0.7, "reference Hypixel slowdown applies to anvil even though its keyboard input is excluded");
        f.minecraft.currentScreen = null;
        event = new EventMove(new Vector3d(1, 2, 3));
        f.module.onMove(event);
        check(event.getX() == 1 && event.getZ() == 3, "Hypixel leaves movement outside containers unchanged");
        f.chest();
        event.cancelled = true;
        f.module.onMove(event);
        check(event.getX() == 1 && event.getZ() == 3, "cancelled movement retains its owner's values");
    }

    private static void sessionBoundaries(Fixture f) throws Exception {
        f.start();
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.module.down.add(f.settings.keyBindForward);
        f.player.sprinting = f.player.serverSprintState = true;
        f.tick();
        f.module.onWorldLoad(new EventLoadWorld());
        check(!f.settings.keyBindForward.pressed && f.sent().size() == 1, "world event releases keys and discards sprint ownership without packets");
        f.tick();
        f.minecraft.world = (ClientWorld) unsafe().allocateInstance(ClientWorld.class);
        f.minecraft.currentScreen = null;
        f.tick();
        check(f.sent().stream().noneMatch(packet -> action(packet, true)), "implicit world replacement cannot restore old sprint state");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.tick();
        RecordingConnection old = f.connection;
        f.connection = f.newConnection();
        f.connection.module = f.module;
        set(ClientPlayerEntity.class, f.player, "connection", f.connection);
        f.minecraft.currentScreen = null;
        f.tick();
        check(f.sent().isEmpty(), "replacement connection receives no previous session's sprint restore");
        check(old.network.packets.stream().noneMatch(packet -> action(packet, true)), "replacement also sends no restore to the old connection");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.tick();
        f.connection.network.open = false;
        f.module.onDisable();
        check(!f.settings.keyBindForward.pressed && f.sent().size() == 1, "disconnect cleanup releases keys without queueing sprint restoration");
    }

    private static void fractionalCollisionReplay(Fixture f) throws Exception {
        PhysicsWorld world = (PhysicsWorld) unsafe().allocateInstance(PhysicsWorld.class);
        world.blocks = new HashMap<>();
        world.border = new WorldBorder();
        world.blocks.put(new BlockPos(0, 64, 0), Blocks.STONE_SLAB.getDefaultState());
        world.blocks.put(new BlockPos(1, 64, 0), Blocks.OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.EAST));
        world.blocks.put(new BlockPos(2, 64, 0), Blocks.STONE.getDefaultState());
        for (int x = -2; x <= 6; x++) world.blocks.put(new BlockPos(x, 63, 0), Blocks.STONE.getDefaultState());
        f.minecraft.world = world;
        f.player.world = world;
        set(ClientPlayerEntity.class, f.player, "mc", f.minecraft);
        set(Entity.class, f.player, "motionMultiplier", Vector3d.ZERO);
        set(Entity.class, f.player, "positionVec", new Vector3d(0.5, 64.5, 0.5));
        set(Entity.class, f.player, "position", new BlockPos(0, 64, 0));
        set(Entity.class, f.player, "eyeHeight", 1.62F);
        f.player.stepHeight = 0.6F;
        f.player.rotationYaw = -90F;
        for (boolean hypixel : new boolean[]{false, true}) {
            List<PhysicsFrame> expected = physicsTrace(f, hypixel, false);
            List<PhysicsFrame> actual = physicsTrace(f, hypixel, true);
            check(expected.equals(actual), "Hypixel=" + hypixel + " preserves native collision, ground and fractional Y for its scaled displacement");
            check(actual.stream().anyMatch(frame -> frame.y > 64.5 && frame.y <= 65.0)
                    && actual.stream().anyMatch(frame -> frame.y == 65.0 && frame.ground), "replay crosses the slab/stair height boundary");
        }
    }

    private static List<PhysicsFrame> physicsTrace(Fixture f, boolean hypixel, boolean handler) throws Exception {
        f.start();
        flag(f.module, "AACP", false);
        flag(f.module, "Hypixel", hypixel);
        f.player.setBoundingBox(new AxisAlignedBB(0.2, 64.5, 0.2, 0.8, 66.3, 0.8));
        f.player.resetPositionToBB();
        f.player.setMotion(0.14, -0.0784, 0.0);
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        List<PhysicsFrame> frames = new ArrayList<>();
        if (handler) EventBus.register(f.module);
        try {
            for (int tick = 0; tick < 40; tick++) {
                f.player.moveRelative(0.05F, new Vector3d(0, 0, 1));
                Vector3d motion = f.player.getMotion();
                Vector3d movement = !handler && hypixel ? new Vector3d(motion.x * 0.7, motion.y, motion.z * 0.7) : motion;
                f.player.move(MoverType.SELF, movement);
                frames.add(new PhysicsFrame(f.player.getPosX(), f.player.getPosY(), f.player.getPosZ(),
                        f.player.getMotion().x, f.player.getMotion().y, f.player.isOnGround(), f.player.collidedHorizontally));
                motion = f.player.getMotion();
                f.player.setMotion(motion.x * 0.91, (motion.y - 0.08) * 0.98, motion.z * 0.91);
            }
        } finally {
            if (handler) EventBus.unregister(f.module);
        }
        return frames;
    }

    private record PhysicsFrame(double x, double y, double z, double vx, double vy, boolean ground, boolean collision) { }

    private static final class PhysicsWorld extends ClientWorld {
        Map<BlockPos, BlockState> blocks;
        WorldBorder border;
        private PhysicsWorld() { super(null, null, null, null, 0, null, null, false, 0); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public IBlockReader getBlockReader(int x, int z) { return this; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public IProfiler getProfiler() { return EmptyProfiler.INSTANCE; }
        @Override public Stream<VoxelShape> getCollisionShapes(Entity entity, AxisAlignedBB query) {
            return blocks.entrySet().stream().map(entry -> entry.getValue().getCollisionShape(this, entry.getKey())
                    .withOffset(entry.getKey().getX(), entry.getKey().getY(), entry.getKey().getZ()));
        }
        @Override public Stream<VoxelShape> func_230318_c_(Entity entity, AxisAlignedBB box, Predicate<Entity> predicate) { return Stream.empty(); }
        @Override public Stream<BlockState> getStatesInArea(AxisAlignedBB box) { return Stream.empty(); }
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final GameSettings settings;
        final KeyBinding extra, sameAsSneak, invalid, mouseFourth, scancode;
        RecordingConnection connection;
        TestInvMove module;

        Fixture() throws Exception {
            minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe().allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            minecraft.player = player;
            minecraft.world = (ClientWorld) unsafe().allocateInstance(ClientWorld.class);
            settings = (GameSettings) unsafe().allocateInstance(GameSettings.class);
            String[] names = {"Forward", "Back", "Left", "Right", "Jump", "Sneak", "Inventory"};
            int[] codes = {87, 83, 65, 68, 32, 340, 69};
            List<KeyBinding> bindings = new ArrayList<>();
            for (int index = 0; index < names.length; index++) {
                KeyBinding key = new KeyBinding("check." + names[index], codes[index], "key.categories.movement");
                set(GameSettings.class, settings, "keyBind" + names[index], key);
                bindings.add(key);
            }
            KeyBinding sprint = new ToggleableKeyBinding("check.Sprint", 341, "key.categories.movement", () -> true);
            set(GameSettings.class, settings, "keyBindSprint", sprint);
            bindings.add(sprint);
            set(GameSettings.class, settings, "keyBindAttack", new KeyBinding("check.Attack", InputMappings.Type.MOUSE, 0, "key.categories.gameplay"));
            set(GameSettings.class, settings, "keyBindUseItem", new KeyBinding("check.Use", InputMappings.Type.MOUSE, 1, "key.categories.gameplay"));
            extra = new KeyBinding("check.Extra", 70, "key.categories.misc");
            sameAsSneak = new KeyBinding("check.SameSneak", 340, "key.categories.misc");
            invalid = new KeyBinding("check.Invalid", -1, "key.categories.misc");
            mouseFourth = new KeyBinding("check.Mouse", InputMappings.Type.MOUSE, 4, "key.categories.misc");
            scancode = new KeyBinding("check.Scancode", InputMappings.Type.SCANCODE, 30, "key.categories.misc");
            bindings.addAll(List.of(extra, sameAsSneak, invalid, mouseFourth, scancode, settings.keyBindAttack, settings.keyBindUseItem));
            settings.keyBindings = bindings.toArray(KeyBinding[]::new);
            set(Minecraft.class, minecraft, "gameSettings", settings);
            connection = newConnection();
            set(ClientPlayerEntity.class, player, "connection", connection);
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().guiManager = null;
            Client.getInstance().playerTracker = new PlayerStateTracker();
        }

        RecordingConnection newConnection() throws Exception {
            RecordingConnection value = (RecordingConnection) unsafe().allocateInstance(RecordingConnection.class);
            value.network = new RecordingNetwork();
            return value;
        }

        void start() {
            if (module != null) module.onDisable();
            connection.network.packets.clear();
            connection.network.open = true;
            player.openContainer = player.container;
            player.sprinting = player.serverSprintState = false;
            minecraft.currentScreen = null;
            for (KeyBinding key : settings.keyBindings) key.pressed = false;
            module = new TestInvMove();
            module.enabled = true;
            connection.module = module;
            module.onEnable();
        }

        void chest() {
            ChestContainer chest = ChestContainer.createGeneric9X3(7, player.inventory, new Inventory(27));
            player.openContainer = chest;
            minecraft.currentScreen = new ChestScreen(chest, player.inventory, new StringTextComponent("Chest"));
        }
        void tick() { player.ticksExisted++; module.onUpdate(new EventUpdate()); }
        void send(IPacket<?> packet) { connection.sendPacket(packet); }
        List<IPacket<?>> sent() { return connection.network.packets; }
    }

    private static final class TestInvMove extends InvMove {
        final Set<KeyBinding> down = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean poll = true;
        @Override protected boolean canPollMovementKeys() { return poll; }
        @Override protected boolean physicalKeyDown(KeyBinding key) { return down.contains(key); }
        // EventBus discovers declared methods only; expose the production displacement handler.
        @Override @team.sdhq.eventBus.annotations.EventTarget
        public void onMove(EventMove event) { super.onMove(event); }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        boolean sprinting;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isSprinting() { return sprinting; }
        @Override public void setSprinting(boolean value) { sprinting = value; }
        @Override public boolean isDescending() { return false; }
        @Override public boolean isSteppingCarefully() { return true; }
        @Override public boolean isInWaterRainOrBubbleColumn() { return false; }
        @Override protected Vector3d maybeBackOffFromEdge(Vector3d movement, MoverType mover) { return movement; }
        @Override protected void updateFallState(double y, boolean ground, BlockState state, BlockPos pos) { }
        @Override protected void doBlockCollisions() { }
        @Override protected boolean canTriggerWalking() { return false; }
        @Override public float getSpeedFactor() { return 1F; }
        @Override protected int getFireImmuneTicks() { return 1; }
    }

    private static final class RecordingNetwork extends NetworkManager {
        final List<IPacket<?>> packets = new ArrayList<>();
        boolean open = true;
        RecordingNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public boolean isChannelOpen() { return open; }
    }

    private static final class RecordingConnection extends ClientPlayNetHandler {
        RecordingNetwork network;
        TestInvMove module;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public NetworkManager getNetworkManager() { return network; }
        @Override public void sendPacket(IPacket<?> packet) {
            EventSendPacket event = new EventSendPacket(packet);
            if (module != null) module.onSendPacket(event);
            if (!event.cancelled) network.packets.add(packet);
        }
    }

    private static final class TextContainer extends ContainerScreen<PlayerContainer> {
        TextContainer(TestPlayer player) {
            super(player.container, player.inventory, new StringTextComponent("Text input"));
            TextFieldWidget text = new TextFieldWidget(null, 0, 0, 50, 15, new StringTextComponent("Search"));
            text.setFocused2(true);
            children.add(text);
        }
        @Override protected void drawGuiContainerBackgroundLayer(MatrixStack matrix, float partial, int x, int y) { }
    }

    private static final class RecipeInventory extends InventoryScreen {
        private final RecipeBookGui visible = new RecipeBookGui() { @Override public boolean isVisible() { return true; } };
        RecipeInventory(TestPlayer player) { super(player); children.add(visible); }
        @Override public RecipeBookGui getRecipeGui() { return visible; }
    }

    private static final class TypingScreen extends Screen {
        boolean typing;
        private TypingScreen() { super("Typing"); }
        @Override public boolean method13227() { return typing; }
    }

    private static boolean action(IPacket<?> packet, boolean sprinting) {
        return packet instanceof CEntityActionPacket action && action.getAction()
                == (sprinting ? CEntityActionPacket.Action.START_SPRINTING : CEntityActionPacket.Action.STOP_SPRINTING);
    }
    private static boolean flag(Module module, String name) { return module.getBooleanValueFromSettingName(name); }
    private static void flag(Module module, String name, boolean value) { ((BooleanSetting) module.getSettingMap().get(name)).setCurrentValue(value); }
    private static boolean close(double first, double second) { return Math.abs(first - second) < 1.0E-9; }
    private static JsonObject profile() {
        JsonObject config = new JsonObject(); config.addProperty("enabled", false); config.addProperty("allowed", true);
        config.add("options", new JsonArray()); return config;
    }
    private static JsonObject option(String name, Object value) {
        JsonObject option = new JsonObject(); option.addProperty("name", name);
        if (value instanceof Boolean flag) option.addProperty("value", flag); else option.addProperty("value", value.toString());
        return option;
    }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null);
    }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

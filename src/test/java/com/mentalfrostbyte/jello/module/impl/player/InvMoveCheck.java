package com.mentalfrostbyte.jello.module.impl.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventSprint;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.KeyboardHolder;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveButton;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.profiler.IProfiler;
import net.minecraft.profiler.EmptyProfiler;
import net.minecraft.util.MovementInputFromOptions;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.network.play.client.CPlayerPacket;
import team.sdhq.eventBus.EventBus;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
import com.mojang.blaze3d.matrix.MatrixStack;
import io.netty.buffer.Unpooled;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.inventory.AnvilScreen;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.client.gui.screen.inventory.ContainerScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.ContainerType;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.server.SCloseWindowPacket;
import net.minecraft.network.play.server.SOpenWindowPacket;
import net.minecraft.potion.Effect;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.Effects;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.StringTextComponent;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Exercises production InvMove handlers with real packets/containers and a simulated keyboard/clock. */
public final class InvMoveCheck {
    private static int checks;

    public static void main(String[] args) {
        int exit = 0;
        try {
            runChecks();
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            // Minecraft's static services outlive main in a standalone headless check.
            System.exit(exit);
        }
    }

    private static void runChecks() throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
        // Unsafe-created connections skip the join-game tag reset. Bind the helper tags before
        // Entity.move queries FENCES/WALLS; this stone/slab/stair fixture has neither.
        net.minecraft.tags.TagRegistryManager.checkHelperRegistrations();
        net.minecraft.tags.TagRegistryManager.fetchTags();
        Fixture f = new Fixture();
        keyboardOwnership(f);
        realClickBuffer(f);
        bufferBoundaries(f);
        sessionReplacement(f);
        cancelWindowOwnership(f);
        sprintState(f);
        watchdogInputAndSpeed(f);
        watchdogChestTiming(f);
        legacyProfiles(f);
        fractionalCollisionReplay(f);
        System.out.println("InvMoveCheck: " + checks + " assertions passed");
    }

    private static void keyboardOwnership(Fixture f) throws Exception {
        f.start("Normal");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        check(InvMove.acceptsScreen(f.minecraft.currentScreen), "the actual player inventory screen is explicitly accepted");
        f.module.down.addAll(List.of(f.movementKeys()));
        f.settings.keyBindSprint.setPressed(true);
        f.settings.keyBindSneak.setPressed(true);
        f.settings.keyBindAttack.setPressed(true);
        f.settings.keyBindUseItem.setPressed(true);
        f.tick();
        check(allPressed(f.movementKeys()), "Normal synchronizes exactly the five movement bindings");
        check(f.settings.keyBindSprint.isKeyDown() && f.settings.keyBindSneak.isKeyDown()
                && f.settings.keyBindAttack.isKeyDown() && f.settings.keyBindUseItem.isKeyDown(), "sprint/sneak/attack/use are untouched");
        f.minecraft.currentScreen = (ChatScreen) unsafe().allocateInstance(ChatScreen.class);
        f.tick();
        check(nonePressed(f.movementKeys()), "entering chat releases owned movement state");
        check(!InvMove.acceptsScreen(new KeyboardHolder(new StringTextComponent("Keyboard")))
                && !InvMove.acceptsScreen(new ClickGuiHolder(new StringTextComponent("ClickGUI")))
                && !InvMove.acceptsScreen(new AnvilScreen(null, f.player.inventory, new StringTextComponent("Anvil"))),
                "text and ClickGUI screens retain their keyboard input");
        TextContainer text = new TextContainer(f.player);
        check(!InvMove.acceptsScreen(text), "a focused text widget inside a container blocks takeover");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.tick();
        f.module.poll = false;
        f.tick();
        check(nonePressed(f.movementKeys()), "focus loss releases owned bindings without polling native input");
        f.module.poll = true;
        f.tick();
        f.module.onDisable();
        check(nonePressed(f.movementKeys()) && f.settings.keyBindAttack.isKeyDown(), "disable releases only the bindings owned by InvMove");
        f.module.onEnable();
        f.tick();
        f.module.onWorldLoad(new EventLoadWorld());
        check(nonePressed(f.movementKeys()), "world transition releases every owned binding");
        f.tick();
        f.minecraft.currentScreen = null;
        f.module.onDisable();
        check(allPressed(f.movementKeys()), "disable after returning to the game restores physically held movement keys");
    }

    private static void realClickBuffer(Fixture f) throws Exception {
        f.start("Buffer Abuse");
        number(f.module, "Clicks", 2);
        CClickWindowPacket first = f.click(41);
        CClickWindowPacket second = f.click(42);
        CClickWindowPacket third = f.click(43);
        CClickWindowPacket fourth = f.click(44);
        f.send(first); f.send(second); f.send(third); f.send(fourth);
        check(f.sent().equals(List.of(first, second)), "the Nth real click passes and only later clicks are buffered");
        EventMoveInput input = input();
        f.module.onMoveInput(input);
        check(input.forward == 0 && input.strafe == 0 && !input.jumping && input.sneaking, "buffer blocks movement/jump without changing sneak");
        EventJump jump = new EventJump(new Vector3d(0.0, 0.42, 0.0), 0);
        f.module.onJump(jump);
        check(jump.cancelled, "buffer cancels jump execution");
        EventMove move = movement(0.2, 0.5, 0.3);
        f.module.onMove(move);
        check(move.getX() == 0.2 && move.getZ() == 0.3 && move.getY() == 0.5,
                "buffer restricts input without overwriting displacement or vertical physics");
        f.tick();
        f.module.onUpdate(new EventUpdate());
        check(f.sent().size() == 2, "first update and duplicate same-tick callback do not prematurely flush");
        f.tick();
        check(f.sent().equals(List.of(first, second, third, fourth)), "second update flushes real clicks once in FIFO order");
        check(f.sent().get(2) == third && third.getActionNumber() == 43 && third.getClickedItem().getDisplayName().getString().equals("transaction 43"),
                "replay retains the original transaction object, action id and stack");
        for (IPacket<?> packet : f.sent()) {
            PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
            try { packet.writePacketData(wire); check(wire.readableBytes() > 0, "every emitted click serializes with an explicit mode"); }
            finally { wire.release(); }
        }
        CClickWindowPacket fifth = f.click(45);
        f.send(fifth);
        check(f.sent().get(4) == fifth, "a drained buffer permits the next real click");
    }

    private static void bufferBoundaries(Fixture f) {
        f.bufferOne();
        CClickWindowPacket pending = f.pending;
        CCloseWindowPacket close = new CCloseWindowPacket(0);
        f.send(close);
        check(f.sent().get(2) == pending && f.sent().get(3) == close, "outgoing close flushes clicks before the boundary");
        f.bufferOne();
        pending = f.pending;
        CClientStatusPacket open = new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY);
        f.send(open);
        check(f.sent().get(2) == pending && f.sent().get(3) == open, "outgoing open cannot overtake pending clicks");
        f.bufferOne();
        pending = f.pending;
        f.module.onReceivePacket(new EventReceivePacket(new SOpenWindowPacket(7, ContainerType.GENERIC_9X3, new StringTextComponent("Chest"))));
        check(f.sent().get(2) == pending, "incoming open drains the old-window clicks before handler execution");
        f.bufferOne();
        f.module.onReceivePacket(new EventReceivePacket(new SCloseWindowPacket(0)));
        f.tick(); f.tick();
        check(f.sent().size() == 2, "incoming server close discards queued clicks for the invalidated window");
        f.bufferOne();
        pending = f.pending;
        f.module.setSetting("Mode", "Normal");
        check(f.sent().get(2) == pending, "setting observer flushes the old mode immediately");
        f.tick(); f.tick();
        check(f.sent().size() == 3, "mode change does not replay a previously drained click");
        f.bufferOne();
        pending = f.pending;
        f.module.onDisable();
        check(f.sent().get(2) == pending, "disable flushes a live owned session");
        f.bufferOne();
        pending = f.pending;
        f.player.openContainer = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        CClickWindowPacket nextWindow = new CClickWindowPacket(7, 0, 0, ClickType.PICKUP, ItemStack.EMPTY, (short) 1);
        f.send(nextWindow);
        check(f.sent().get(2) == pending && f.sent().get(3) == nextWindow, "implicit container replacement drains the previous FIFO before a new click");
        f.bufferOne();
        EventSendPacket cancelled = new EventSendPacket(f.click(70));
        cancelled.cancelled = true;
        f.module.onSendPacket(cancelled);
        f.tick(); f.tick();
        check(f.sent().size() == 3, "a click already cancelled by another module is never resurrected");
    }

    private static void sessionReplacement(Fixture f) throws Exception {
        f.bufferOne();
        f.module.onWorldLoad(new EventLoadWorld());
        f.tick(); f.tick();
        check(f.sent().size() == 2, "world event discards stale transactions rather than replaying them");
        f.bufferOne();
        f.minecraft.world = (ClientWorld) unsafe().allocateInstance(ClientWorld.class);
        f.tick(); f.tick();
        check(f.sent().size() == 2, "world identity replacement is detected even without an explicit event");
        f.bufferOne();
        RecordingConnection old = f.connection;
        RecordingConnection replacement = f.newConnection();
        set(ClientPlayerEntity.class, f.player, "connection", replacement);
        f.connection = replacement;
        replacement.module = f.module;
        f.tick(); f.tick();
        check(old.network.packets.size() == 2 && replacement.network.packets.isEmpty(), "connection replacement sends no old clicks to either connection");
        f.bufferOne();
        f.connection.network.open = false;
        f.module.onDisable();
        check(f.sent().size() == 2, "disable on a disconnected channel does not queue old clicks for later reuse");
    }

    private static void cancelWindowOwnership(Fixture f) {
        f.start("Cancel");
        f.send(new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY));
        f.send(new CEntityActionPacket(f.player, CEntityActionPacket.Action.OPEN_INVENTORY));
        f.send(new CCloseWindowPacket(0));
        check(f.sent().isEmpty(), "Cancel hides player inventory open and player-window close");
        CCloseWindowPacket chestClose = new CCloseWindowPacket(7);
        f.send(chestClose);
        f.send(new CClientStatusPacket(CClientStatusPacket.State.REQUEST_STATS));
        f.send(new CEntityActionPacket(f.player, CEntityActionPacket.Action.START_SPRINTING));
        check(f.sent().size() == 3 && f.sent().get(0) == chestClose, "Cancel preserves foreign closes, other client status and sprint actions");
    }

    private static void sprintState(Fixture f) {
        f.start("Grim");
        number(f.module, "Manager Extra Sprint Ticks", 2);
        f.player.sprinting = true;
        EventSprint outside = new EventSprint();
        f.module.onSprint(outside);
        check(!outside.cancelled && f.player.sprinting, "Grim never reproduces legacy AACP's inverted outside-inventory suppression");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        EventSprint gui = new EventSprint();
        f.module.onSprint(gui);
        check(gui.cancelled && !f.player.sprinting, "Grim cancels the sprint decision and stops the local flag");
        f.minecraft.currentScreen = null;
        f.player.sprinting = f.player.serverSprintState = true;
        CClickWindowPacket autoClick = f.click(80);
        f.send(autoClick);
        check(f.sent().size() == 2 && f.sent().get(0) instanceof CEntityActionPacket stop
                && stop.getAction() == CEntityActionPacket.Action.STOP_SPRINTING && f.sent().get(1) == autoClick,
                "automated clicks stop server sprint before the real inventory transaction");
        check(!f.player.serverSprintState, "vanilla sprint sender keeps its remembered server flag synchronized");
        f.tick();
        EventSprint first = new EventSprint(); f.module.onSprint(first);
        f.tick();
        EventSprint second = new EventSprint(); f.module.onSprint(second);
        f.tick();
        EventSprint done = new EventSprint(); f.module.onSprint(done);
        check(first.cancelled && second.cancelled && !done.cancelled, "Grim's extra sprint ticks expire at the configured boundary");
        EventSendPacket start = new EventSendPacket(new CEntityActionPacket(f.player, CEntityActionPacket.Action.START_SPRINTING));
        f.module.onSendPacket(start);
        check(!start.cancelled, "START_SPRINTING packets are never cancelled to fake server state");
        f.start("Grim 2");
        f.send(f.click(81));
        EventSprint grim2Outside = new EventSprint(); f.module.onSprint(grim2Outside);
        check(!grim2Outside.cancelled, "Grim 2 retains its distinct no-extra-manager-delay behavior");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        EventSprint grim2Gui = new EventSprint(); f.module.onSprint(grim2Gui);
        check(grim2Gui.cancelled, "Grim 2 suppresses sprint while the inventory is open");
    }

    private static void watchdogInputAndSpeed(Fixture f) {
        f.start("Watchdog");
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        f.module.onMoveInput(input());
        EventSprint idle = new EventSprint(); f.module.onSprint(idle);
        check(!idle.cancelled, "Watchdog leaves an idle player inventory alone until clicking starts");
        f.send(f.click(90));
        EventMoveInput blocked = input(); f.module.onMoveInput(blocked);
        check(blocked.forward == 0 && blocked.strafe == 0, "Watchdog starts its inventory click input delay");
        f.module.clock = 59_999_999L;
        blocked = input(); f.module.onMoveInput(blocked);
        check(blocked.forward == 0, "input delay remains active just before 60 ms");
        f.module.clock = 60_000_000L;
        EventMoveInput released = input(); f.module.onMoveInput(released);
        check(released.forward == 1 && released.strafe == 1, "input delay releases exactly at 60 ms");
        EventMove movement = movement(0.3, 0.5, 0.4); f.module.onMove(movement);
        check(close(Math.hypot(movement.getX(), movement.getZ()), 0.5) && movement.getY() == 0.5,
                "non-prediction leaves native displacement and step movement unchanged");
        f.player.speed = new EffectInstance(Effects.SPEED, 100, 0);
        movement = movement(0.3, 0, 0.4); f.module.onMove(movement);
        check(close(Math.hypot(movement.getX(), movement.getZ()), 0.5), "Speed I is handled by native travel physics");
        f.player.speed = new EffectInstance(Effects.SPEED, 100, 1);
        movement = movement(0.3, 0, 0.4); f.module.onMove(movement);
        check(close(Math.hypot(movement.getX(), movement.getZ()), 0.5), "higher Speed levels are not replaced by arbitrary packet-speed caps");
        flag(f.module, "Prediction Mode", true);
        blocked = input(); f.module.onMoveInput(blocked);
        check(blocked.forward == 0 && !blocked.jumping, "prediction blocks Speed input and jumping");
        f.player.speed = null;
        released = input(); f.module.onMoveInput(released);
        check(released.forward == 1 && !released.jumping, "prediction permits grounded movement without jumping");
        f.player.setOnGround(false);
        blocked = input(); f.module.onMoveInput(blocked);
        check(blocked.forward == 0, "prediction blocks airborne inventory input");
        flag(f.module, "Prediction Mode", false);
        blocked = input(); f.module.onMoveInput(blocked);
        check(blocked.forward == 0 && blocked.strafe == 0 && !blocked.jumping,
                "non-prediction prevents airborne acceleration at the input stage");
        movement = movement(0.3, -0.2, 0.4); f.module.onMove(movement);
        check(movement.getX() == 0.3 && movement.getZ() == 0.4 && movement.getY() == -0.2,
                "airborne inertia and gravity remain native even while input is blocked");
        f.minecraft.currentScreen = null;
        EventSprint finished = new EventSprint(); f.module.onSprint(finished);
        check(!finished.cancelled, "leaving the inventory resets Watchdog clicking/sprint state");
    }

    private static void watchdogChestTiming(Fixture f) {
        f.start("Watchdog");
        f.send(new CPlayerTryUseItemOnBlockPacket(Hand.MAIN_HAND,
                new BlockRayTraceResult(Vector3d.ZERO, Direction.UP, BlockPos.ZERO, false)));
        f.player.ticksExisted = 105;
        ChestContainer chest = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        f.player.openContainer = chest;
        f.minecraft.currentScreen = new ChestScreen(chest, f.player.inventory, new StringTextComponent("Chest"));
        f.module.onUpdate(new EventUpdate());
        f.player.ticksExisted = 106;
        EventMoveInput before = input(); f.module.onMoveInput(before);
        check(before.forward == 1, "measured chest latency preserves input before the confirmation threshold");
        number(f.module, "Ticks", 5);
        EventMoveInput confirmed = input(); f.module.onMoveInput(confirmed);
        check(confirmed.forward == 0, "Ticks allowance advances confirmation and applies the five-tick cadence");
        f.player.ticksExisted = 110;
        EventMoveInput cadence = input(); f.module.onMoveInput(cadence);
        check(cadence.forward == 1, "confirmed chest permits movement on the fifth tick");
        EventSprint sprint = new EventSprint(); f.module.onSprint(sprint);
        check(sprint.cancelled, "Watchdog chest movement suppresses sprint independently of input cadence");
    }

    private static void legacyProfiles(Fixture f) {
        f.start("Normal");
        JsonObject config = profile();
        config.getAsJsonArray("options").add(option("AACP", true));
        String original = config.toString();
        f.module.initialize(config);
        check("Grim".equals(f.module.getStringSettingValueByName("Mode")) && original.equals(config.toString()),
                "legacy AACP migrates to Grim without mutating the caller's profile");
        config = profile();
        config.getAsJsonArray("options").add(option("Hypixel", true));
        f.module.initialize(config);
        check("Watchdog".equals(f.module.getStringSettingValueByName("Mode")), "legacy Hypixel migrates to Watchdog");
        config.getAsJsonArray("options").add(option("Mode", "Normal"));
        f.module.initialize(config);
        check("Normal".equals(f.module.getStringSettingValueByName("Mode")), "an explicit new mode takes priority over legacy booleans");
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
        for (ProtocolVersion version : new ProtocolVersion[]{ProtocolVersion.v1_16_4, ProtocolVersion.v1_21_5}) {
            f.connection.network.target = version;
            for (String mode : new String[]{"Normal", "Buffer Abuse", "Watchdog"}) {
                List<PhysicsFrame> baseline = physicsTrace(f, mode, false);
                List<PhysicsFrame> inventory = physicsTrace(f, mode, true);
                check(baseline.equals(inventory), version + ": " + mode
                        + " keeps native fractional-Y position, collision, ground and inertia for the accepted inputs");
                check(inventory.stream().anyMatch(frame -> frame.y > 64.5 && frame.y <= 65.0),
                        mode + ": replay actually climbs from a slab onto the stair");
                check(inventory.stream().anyMatch(frame -> frame.y == 65.0 && frame.ground),
                        mode + ": native collision lands on the stair's upper surface");
            }
        }
    }

    private static List<PhysicsFrame> physicsTrace(Fixture f, String mode, boolean inventory) throws Exception {
        f.start(mode);
        f.player.setBoundingBox(new AxisAlignedBB(0.2, 64.5, 0.2, 0.8, 66.3, 0.8));
        f.player.resetPositionToBB();
        f.player.setMotion(0.14, -0.0784, 0.0);
        MovementInputFromOptions input = new MovementInputFromOptions(f.settings);
        f.player.movementInput = input;
        f.minecraft.currentScreen = new InventoryScreen(f.player);
        if ("Buffer Abuse".equals(mode)) {
            number(f.module, "Clicks", 2);
            f.send(f.click(201)); f.send(f.click(202));
        }
        if ("Watchdog".equals(mode)) {
            f.send(new CClickWindowPacket(0, 9, 0, ClickType.PICKUP, new ItemStack(Items.STONE), (short) 203));
            f.module.clock = 60_000_000L;
        }
        // Both traces use the same module policy; only the inventory trace installs its actual
        // input/event handlers. The baseline applies those already-accepted buttons as real keys.
        List<PhysicsFrame> frames = new ArrayList<>();
        if (inventory) EventBus.register(f.module);
        try {
            for (int tick = 0; tick < 28; tick++) {
                f.player.ticksExisted++;
                if (tick == 2 && "Buffer Abuse".equals(mode)) {
                    f.module.onUpdate(new EventUpdate());
                    f.player.ticksExisted++;
                    f.module.onUpdate(new EventUpdate());
                }
                f.settings.keyBindForward.setPressed(true);
                EventMoveButton expected = new EventMoveButton(true, false, false, false, false, false);
                f.module.onMoveButton(expected);
                if (!inventory) f.settings.keyBindForward.setPressed(expected.forward);
                input.tickMovement(false);
                check(input.forwardKeyDown == expected.forward && (input.moveForward != 0) == expected.forward,
                        "raw buttons and accepted acceleration agree for modern input packets");
                f.player.moveRelative(0.05F, new Vector3d(input.moveStrafe, 0.0, input.moveForward));
                f.player.move(MoverType.SELF, f.player.getMotion());
                CPlayerPacket packet = new CPlayerPacket.PositionPacket(f.player.getPosX(), f.player.getPosY(),
                        f.player.getPosZ(), f.player.isOnGround()).withHorizontalCollision(f.player.collidedHorizontally);
                f.send(packet);
                check(packet.isOnGround() == f.player.isOnGround() && packet.getY(0) == f.player.getBoundingBox().minY,
                        "inventory packet listeners preserve collision ground and exact fractional feet Y");
                frames.add(new PhysicsFrame(f.player.getPosX(), f.player.getPosY(), f.player.getPosZ(),
                        f.player.getMotion().x, f.player.getMotion().y, f.player.isOnGround(), f.player.collidedHorizontally));
                Vector3d motion = f.player.getMotion();
                f.player.setMotion(motion.x * 0.91, (motion.y - 0.08) * 0.98, motion.z * 0.91);
                f.module.clock += 50_000_000L;
            }
        } finally {
            if (inventory) EventBus.unregister(f.module);
        }
        return frames;
    }

    private record PhysicsFrame(double x, double y, double z, double velocityX, double velocityY,
                                boolean ground, boolean horizontalCollision) { }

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
        @Override public Stream<VoxelShape> func_230318_c_(Entity entity, AxisAlignedBB box, Predicate<Entity> predicate) {
            return Stream.empty();
        }
        @Override public Stream<BlockState> getStatesInArea(AxisAlignedBB box) { return Stream.empty(); }
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final GameSettings settings;
        RecordingConnection connection;
        TestInvMove module;
        CClickWindowPacket pending;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            minecraft.player = player;
            minecraft.world = (ClientWorld) unsafe.allocateInstance(ClientWorld.class);
            settings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
            for (String name : List.of("Forward", "Back", "Left", "Right", "Jump", "Sprint", "Sneak", "Attack", "UseItem")) {
                set(GameSettings.class, settings, "keyBind" + name, new KeyBinding("check." + name, 32, "key.categories.movement"));
            }
            set(Minecraft.class, minecraft, "gameSettings", settings);
            connection = newConnection();
            set(ClientPlayerEntity.class, player, "connection", connection);
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().guiManager = null;
        }

        RecordingConnection newConnection() throws Exception {
            RecordingConnection value = (RecordingConnection) unsafe().allocateInstance(RecordingConnection.class);
            value.network = new RecordingNetwork();
            return value;
        }

        void start(String mode) {
            if (module != null) module.onDisable();
            connection.network.packets.clear();
            connection.network.open = true;
            player.openContainer = player.container;
            player.ticksExisted = 100;
            player.setOnGround(true);
            player.sprinting = player.serverSprintState = false;
            player.speed = null;
            minecraft.currentScreen = null;
            for (KeyBinding key : movementKeys()) key.setPressed(false);
            settings.keyBindJump.setPressed(false);
            module = new TestInvMove();
            module.enabled = true;
            connection.module = module;
            module.onEnable();
            module.setSetting("Mode", mode);
        }

        void bufferOne() {
            start("Buffer Abuse");
            number(module, "Clicks", 2);
            send(click(1)); send(click(2));
            pending = click(3);
            send(pending);
        }

        CClickWindowPacket click(int transaction) {
            return new CClickWindowPacket(0, 9, 0, ClickType.PICKUP,
                    new ItemStack(Items.STONE, 3).setDisplayName(new StringTextComponent("transaction " + transaction)), (short) transaction);
        }

        void tick() {
            player.ticksExisted++;
            module.clock += 50_000_000L;
            module.onUpdate(new EventUpdate());
        }

        void send(IPacket<?> packet) { connection.sendPacket(packet); }
        List<IPacket<?>> sent() { return connection.network.packets; }
        KeyBinding[] movementKeys() { return new KeyBinding[]{settings.keyBindForward, settings.keyBindBack, settings.keyBindLeft,
                settings.keyBindRight, settings.keyBindJump}; }
    }

    private static final class TestInvMove extends InvMove {
        final Set<KeyBinding> down = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean poll = true;
        long clock;
        @Override protected boolean canPollMovementKeys() { return poll; }
        @Override protected boolean physicalKeyDown(KeyBinding key) { return down.contains(key); }
        @Override protected long nowNanos() { return clock; }
        // EventBus discovers declared handlers only, so expose the production input handlers.
        @Override @team.sdhq.eventBus.annotations.EventTarget
        public void onMoveButton(EventMoveButton event) { super.onMoveButton(event); }
        @Override @team.sdhq.eventBus.annotations.EventTarget
        public void onMoveInput(EventMoveInput event) { super.onMoveInput(event); }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        boolean sprinting;
        EffectInstance speed;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isSprinting() { return sprinting; }
        @Override public void setSprinting(boolean value) { sprinting = value; }
        @Override public boolean isPotionActive(Effect potion) { return potion == Effects.SPEED && speed != null; }
        @Override public EffectInstance getActivePotionEffect(Effect potion) { return potion == Effects.SPEED ? speed : null; }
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
        ProtocolVersion target = ProtocolVersion.v1_16_4;
        RecordingNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public ProtocolVersion getTargetProtocolVersion() { return target; }
        @Override public boolean isChannelOpen() { return open; }
        @Override public void sendNoEventPacket(IPacket<?> packet) { packets.add(packet); }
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

    private static EventMoveInput input() { return new EventMoveInput(1, 1, true, true, 0.3F); }
    private static EventMove movement(double x, double y, double z) { return new EventMove(new Vector3d(x, y, z)); }
    private static boolean close(double first, double second) { return Math.abs(first - second) < 1.0E-9; }
    private static boolean allPressed(KeyBinding[] keys) { for (KeyBinding key : keys) if (!key.isKeyDown()) return false; return true; }
    private static boolean nonePressed(KeyBinding[] keys) { for (KeyBinding key : keys) if (key.isKeyDown()) return false; return true; }
    private static void number(Module module, String name, float value) { ((NumberSetting<?>) module.getSettingMap().get(name)).setCurrentValue(value); }
    private static void flag(Module module, String name, boolean value) { ((BooleanSetting) module.getSettingMap().get(name)).setCurrentValue(value); }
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

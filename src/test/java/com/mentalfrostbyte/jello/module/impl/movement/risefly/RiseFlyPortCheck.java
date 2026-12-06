package com.mentalfrostbyte.jello.module.impl.movement.risefly;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventBlockCollision;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.movement.Fly;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CConfirmTransactionPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Timer;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Vector3d;
import sun.misc.Unsafe;
import team.sdhq.eventBus.annotations.EventTarget;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Headless checks of real Fly dispatch/config/motion, plus bounded queue ownership. */
public final class RiseFlyPortCheck {
    private static int checks;
    public static void main(String[] args) throws Exception {
        queues(); registry();
        net.minecraft.util.SharedConstants.useDatafixers = false;
        net.minecraft.util.registry.Registry.BLOCK.keySet();
        Fixture f = new Fixture();
        configuration(); dispatch(f); packets(f); cleanup(f);
        System.out.println("RiseFlyPortCheck: " + checks + " checks passed");
    }
    private static void queues() {
        FlightScopedQueue<Integer> queue = new FlightScopedQueue<>(2);
        Object connection = new Object(), world = new Object(); queue.scope(connection, world);
        check(queue.offer(1, 10) && queue.offer(2, 20), "queue accepts its capacity");
        check(!queue.offer(3, 30) && queue.size() == 2, "overflow is observable without overwriting accepted data");
        check(queue.oldestTime() == 10, "queue exposes its age bound");
        queue.scope(connection, world); check(queue.size() == 2, "same session preserves packets");
        check(queue.drain().equals(List.of(1, 2)) && queue.size() == 0, "release preserves FIFO order");
        queue.offer(1, 0); queue.scope(connection, new Object()); check(queue.size() == 0, "world switch discards old packets");
        queue.offer(2, 0); queue.scope(new Object(), world); check(queue.size() == 0, "connection switch discards old packets");
    }
    private static void registry() {
        check(RiseFlightMode.values().length == 35, "all 35 registered labels exist");
        check(new HashSet<>(Arrays.asList(RiseFlightMode.labels())).size() == 35, "labels are unique");
        check(Arrays.stream(RiseFlightMode.values()).map(mode -> mode.referenceClass).distinct().count() == 32, "35 labels correspond to 32 reference classes");
        check(RiseFlightMode.WATCHDOG_PREDICTION_2.behavior() == RiseFlightMode.SLIME_NCP, "reference Slime duplicate is explicit");
        check(RiseFlightMode.SPARTAN_DEPRECATED.behavior() == RiseFlightMode.AIR_JUMP, "reference Air Jump duplicate is explicit");
        check(RiseFlightMode.VICNIX_DEPRECATED.behavior() == RiseFlightMode.BUFFER_ABUSE, "reference Buffer duplicate is explicit");
        for (RiseFlightMode mode : RiseFlightMode.values()) if (mode != RiseFlightMode.VANILLA)
            check(mode.behavior() != RiseFlightMode.VANILLA, mode.label + " is not aliased to Vanilla");
        check(Fly.class.getSuperclass() == ModuleWithModuleSettings.class, "legacy callers can still cast Fly");
        for (Method method : RiseFlightEngine.class.getDeclaredMethods()) check(!method.isAnnotationPresent(EventTarget.class), "engine has no EventBus child handlers");
    }
    private static void configuration() {
        Fly fly = new Fly(); JsonObject config = config();
        config.getAsJsonArray("options").add(option("Type", "Matrix Damage"));
        JsonObject nested = new JsonObject(); JsonArray matrix = new JsonArray();
        matrix.add(option("Speed", .5F)); matrix.add(option("Timer Speed", 90F)); nested.add("Matrix Damage", matrix);
        config.add("sub-options", nested);
        config.getAsJsonArray("options").add(option("Matrix Damage Speed", .11F));
        String original = config.toString(); fly.initialize(config);
        check(fly.selected() == RiseFlightMode.MATRIX_DAMAGE, "legacy Type migrates to canonical Mode");
        check(Math.abs(fly.flightNumber("Speed") - .11) < 1E-6, "flat settings take precedence over nested settings");
        check(fly.flightNumber("Timer Speed") == 90, "nested values migrate to the matching mode");
        check(config.toString().equals(original), "migration does not mutate its input tree");
        JsonObject saved = fly.buildUpModuleData(new JsonObject());
        check(!saved.has("sub-options") && !fly.settingMap.containsKey("Type"), "profiles serialize flat settings without Type");
        Fly roundtrip = new Fly(); roundtrip.initialize(saved);
        check(roundtrip.buildUpModuleData(new JsonObject()).equals(saved), "flat save/load roundtrip is stable");
        fly.setSetting("Type", "Air Jump"); check(fly.selected() == RiseFlightMode.AIR_JUMP, "runtime Type setter stays compatible");
        check("Air Jump".equals(fly.getStringSettingValueByName("Type")), "runtime Type getter stays compatible");
        for (Module child : fly.moduleArray) {
            check(child.getClass() == Module.class && child.settingMap.isEmpty(), "children are eventless, settingless descriptors");
        }
        JsonObject invalid = config(); invalid.getAsJsonArray("options").add(option("Vanilla Speed", 999F));
        fly.initialize(invalid); check(fly.flightNumber("Speed") == 10, "profile numbers are bounded before enabling");
        JsonObject precedence = config(); precedence.getAsJsonArray("options").add(option("Mode", "Verus")); precedence.getAsJsonArray("options").add(option("Type", "Vanilla"));
        fly.initialize(precedence); check(fly.selected() == RiseFlightMode.VERUS, "Mode takes precedence over old Type regardless of order");
    }
    private static void dispatch(Fixture f) throws Exception {
        f.start("Vanilla"); f.minecraft.gameSettings.keyBindJump.setPressed(true);
        f.fly.onMotion(f.pre()); check(f.player.getMotion().y == 1, "Vanilla jump key sets configured vertical speed");
        EventMoveFlying strafe = new EventMoveFlying(0, 0, 1, .02F); f.fly.onStrafe(strafe);
        check(strafe.friction == 1 && !strafe.cancelled, "Vanilla uses native strafe friction");
        EventMoveInput input = new EventMoveInput(1, 0, false, true, .3F); f.fly.onInput(input); check(!input.sneaking, "Vanilla removes sneak slowdown");
        f.start("Vulcan 2"); f.player.ticksExisted = 12; f.fly.onMotion(f.pre()); check(f.player.getMotion().y == -.15, "Vulcan 2 has its three-tick downward pulse");
        f.player.ticksExisted = 13; f.fly.onMotion(f.pre()); check(f.player.getMotion().y == -.09701, "Vulcan 2 retains its other downward phase");
        f.start("Old NCP"); EventMotion old = f.pre(); f.fly.onMotion(old);
        check(old.getY() >= 64 && old.getY() <= 64.00002 && f.player.getMotion().y == 0, "Old NCP jitters reported height independently of actual position");
        f.start("Zone Craft", true); EventMotion zone = new EventMotion(10, 90, 10, 0, 0, false); f.fly.onMotion(zone);
        check(zone.getX() == .5 && zone.getY() == 64 && zone.getZ() == .5 && zone.isOnGround(), "Zone Craft freezes reported coordinates");
        f.start("Air Jump"); EventBlockCollision floor = new EventBlockCollision(new BlockPos(0, 63, 0), VoxelShapes.empty()); f.fly.onCollision(floor);
        check(!floor.getVoxelShape().isEmpty(), "Air Jump provides its air collision platform");
        f.start("Slime NCP"); set(RiseFlightEngine.class, f.engine(), "airTicks", 1); f.player.setMotion(.4, .3, .2);
        EventMove held = new EventMove(new Vector3d(.4, .3, .2)); f.fly.onMove(held); check(held.getX() == 0 && held.getY() == 0, "Slime NCP saves and freezes one phase");
        set(RiseFlightEngine.class, f.engine(), "airTicks", 2); EventMove resumed = new EventMove(new Vector3d(0, 0, 0)); f.fly.onMove(resumed);
        check(resumed.getX() == .4 && resumed.getY() == .3, "Slime NCP restores the saved phase");
        f.start("Buffer Abuse"); f.player.lastReportedPosX = .5; f.player.lastReportedPosY = 64; f.player.lastReportedPosZ = .5;
        EventMotion buffered = f.pre(); f.fly.onMotion(buffered); check(buffered.cancelled && f.player.getMotion().y == -1E-10, "Buffer Abuse suppresses only its below-threshold motion report");
    }
    private static void packets(Fixture f) throws Exception {
        f.start("Damage (Deprecated)");
        check(f.network.normal.size() == 3 && f.network.noEvent.isEmpty(), "damage sequence uses three native normal-event packets");
        for (IPacket<?> packet : f.network.normal) check(packet instanceof CPlayerPacket, "damage packets use the native 1.16 family");
        f.start("Matrix Damage"); f.network.normal.clear(); f.fly.onDisable();
        check(f.network.noEvent.size() == 3, "Matrix Damage disable sequence preserves no-event semantics");
        f.start("Grim 2"); set(RiseFlightEngine.class, f.engine(), "blinking", true);
        EventSendPacket held = new EventSendPacket(new CConfirmTransactionPacket()); f.fly.onSend(held);
        check(held.cancelled, "Grim 2 holds only its transaction packet after velocity");
        EventSendPacket unrelated = new EventSendPacket(new net.minecraft.network.play.client.CChatMessagePacket("test")); f.fly.onSend(unrelated);
        check(!unrelated.cancelled, "outgoing chat is unrelated and never swallowed");
        EventReceivePacket chat = new EventReceivePacket(new SChatPacket()); f.fly.onReceive(chat); check(!chat.cancelled, "incoming chat is unrelated and never swallowed");
        EventReceivePacket otherVelocity = new EventReceivePacket(new SEntityVelocityPacket(99999, new Vector3d(1, 1, 1)));
        f.fly.onReceive(otherVelocity); check(!otherVelocity.cancelled, "another entity's velocity is untouched");
        f.fly.onDisable(); check(f.network.noEvent.size() == 1, "same-session disable releases the held transaction once");
        f.start("CubeCraft"); EventSendPacket idle = new EventSendPacket(new CPlayerPacket(false)); f.fly.onSend(idle); check(idle.cancelled, "CubeCraft suppresses idle movement when Send Flying is false");
        EventSendPacket position = new EventSendPacket(new CPlayerPacket.PositionPacket(0, 64, 0, false)); f.fly.onSend(position); check(!position.cancelled, "CubeCraft retains positional movement packets");
    }
    private static void cleanup(Fixture f) throws Exception {
        f.start("Grim 2"); set(RiseFlightEngine.class, f.engine(), "blinking", true);
        f.fly.onSend(new EventSendPacket(new CConfirmTransactionPacket()));
        f.minecraft.world = (WorldStub) unsafe().allocateInstance(WorldStub.class);
        f.fly.onDisable(); check(f.network.noEvent.isEmpty(), "world mismatch discards rather than replaying old-world transactions");
        f.minecraft.world = f.world;
    }
    private static JsonObject config() { JsonObject o = new JsonObject(); o.addProperty("enabled", false); o.addProperty("allowed", true); o.add("options", new JsonArray()); return o; }
    private static JsonObject option(String name, String value) { JsonObject o = new JsonObject(); o.addProperty("name", name); o.addProperty("value", value); return o; }
    private static JsonObject option(String name, float value) { JsonObject o = new JsonObject(); o.addProperty("name", name); o.addProperty("value", value); return o; }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checks++; }
    private static Unsafe unsafe() throws Exception { Field f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (Unsafe) f.get(null); }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception { Field f = type.getDeclaredField(name); f.setAccessible(true); f.set(object, value); }
    private static Object get(Class<?> type, Object object, String name) throws Exception { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
    private static final class Fixture {
        final Minecraft minecraft; final ClientPlayerEntity player; final WorldStub world; final NetworkStub network; final TestFly fly;
        Fixture() throws Exception {
            Unsafe unsafe = unsafe(); minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class); set(Minecraft.class, null, "instance", minecraft);
            player = (ClientPlayerEntity) unsafe.allocateInstance(ClientPlayerEntity.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(Entity.class, player, "positionVec", new Vector3d(.5, 64, .5)); set(Entity.class, player, "position", new BlockPos(0, 64, 0));
            set(LivingEntity.class, player, "activePotionsMap", new HashMap<>());
            player.setBoundingBox(new AxisAlignedBB(.2, 64, .2, .8, 65.8, .8)); player.setMotion(new Vector3d(0, 0, 0)); player.movementInput = new MovementInput();
            network = new NetworkStub(); ClientPlayNetHandler handler = (ClientPlayNetHandler) unsafe.allocateInstance(ClientPlayNetHandler.class);
            set(ClientPlayNetHandler.class, handler, "netManager", network); set(ClientPlayerEntity.class, player, "connection", handler);
            minecraft.player = player; world = (WorldStub) unsafe.allocateInstance(WorldStub.class); minecraft.world = world; player.world = world;
            GameSettings settings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
            for (String key : new String[]{"Forward", "Back", "Left", "Right", "Jump", "Sneak"}) set(GameSettings.class, settings, "keyBind" + key, new KeyBinding("risefly.test." + key, 0, "key.categories.movement"));
            set(Minecraft.class, minecraft, "gameSettings", settings); set(Minecraft.class, minecraft, "timer", new Timer(20, 0));
            Module.mc = minecraft; Client.getInstance().clientMode = ClientMode.JELLO; Client.getInstance().moduleManager = new ModuleManager(); fly = new TestFly();
        }
        void start(String mode) { start(mode, false); }
        void start(String mode, boolean ground) {
            fly.onDisable(); fly.enabled = false; fly.setSetting("Mode", mode); minecraft.world = world;
            player.onGround = ground; player.setMotion(new Vector3d(0, 0, 0)); player.fallDistance = 0; player.ticksExisted = 100;
            player.movementInput.moveForward = player.moveForward = 1; player.movementInput.moveStrafe = player.moveStrafing = 0;
            minecraft.gameSettings.keyBindJump.setPressed(false); minecraft.gameSettings.keyBindSneak.setPressed(false);
            network.normal.clear(); network.noEvent.clear(); fly.enabled = true; fly.onEnable();
        }
        EventMotion pre() { return new EventMotion(.5, 64, .5, 0, 0, false); }
        RiseFlightEngine engine() throws Exception { return (RiseFlightEngine) get(Fly.class, fly, "flight"); }
    }
    private static final class TestFly extends Fly { @Override public boolean isEnabled() { return enabled; } }
    private static final class NetworkStub extends NetworkManager {
        final List<IPacket<?>> normal = new ArrayList<>(), noEvent = new ArrayList<>();
        NetworkStub() { super(PacketDirection.CLIENTBOUND); }
        @Override public boolean isChannelOpen() { return true; }
        @Override public void sendPacket(IPacket<?> packet) { normal.add(packet); }
        @Override public void sendNoEventPacket(IPacket<?> packet) { noEvent.add(packet); }
    }
    private static final class WorldStub extends ClientWorld {
        private WorldStub() { super(null, null, null, null, 0, null, null, false, 0); }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
    }
}

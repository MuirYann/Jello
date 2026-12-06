package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.ElytraFly;
import com.mentalfrostbyte.jello.module.impl.player.AutoWalk;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.FluidState;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.potion.Effect;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.MovementInput;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Calls production navigation/input/flight/mining boundaries without a window or socket. */
public final class ToGoExecutionCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(), "block registry is initialized");
        Fixture f = new Fixture();
        walkingInputStepsAndVoid(f);
        flightStartsLegally(f);
        silentFlightActuallySteersAndChangesHeight(f);
        flightPlannerAndExecutorKeepCorners(f);
        pauseAndStopReleaseOwnedHelpers(f);
        bridgePlacesBeforeAdvancing(f);
        bridgeUsesOffhandOnlyBlocks(f);
        endRoutesStayBoundToTheirWorld(f);
        classifierStopsAtTheWaypoint(f);
        miningUsesTheRealFaceAndRechecksSafety(f);
        miningCannotWaitForever(f);
        System.out.println("ToGoExecutionCheck: " + checks + " checks passed");
    }

    private static void walkingInputStepsAndVoid(Fixture f) throws Exception {
        f.reset();
        f.player.setOnGround(true);
        f.start(AutoWalk.Mode.WALK, new BlockPos(1, 64, 0));
        f.tick();
        EventMoveInput input = new EventMoveInput(0F, 1F, true, true, 0.3F);
        f.walk.onMoveInput(input);
        check(input.forward > 0F && input.strafe == 0F && !input.jumping && !input.sneaking,
                "ground update supplies the actual forward input event");
        EventMotion motion = new EventMotion(0.5D, 64D, 0.5D, 0F, 0F, true);
        f.walk.onMotion(motion);
        check(Math.abs(motion.getYaw() + 90F) < 0.001F && f.player.rotationYaw == motion.getYaw(),
                "walking physics and submitted rotation aim at the same waypoint");
        f.reset();
        f.player.setOnGround(true);
        f.world.blocks.put(new BlockPos(1, 64, 0), Blocks.STONE.getDefaultState());
        f.start(AutoWalk.Mode.WALK, new BlockPos(1, 65, 0));
        f.tick();
        f.walk.onMoveInput(input);
        check(f.player.jumps == 1 && input.jumping && input.forward > 0F,
                "one-block stair produces jump and forward inputs without mining the step");
        f.reset();
        f.start(AutoWalk.Mode.WALK, new BlockPos(1, 64, 0));
        f.world.blocks.remove(new BlockPos(1, 63, 0));
        f.tick();
        f.walk.onMoveInput(input);
        check(input.forward == 0F && !input.jumping, "a changed void cell pauses real input before crossing the ledge");
    }

    private static void flightStartsLegally(Fixture f) throws Exception {
        for (boolean legit : new boolean[]{false, true}) {
            f.reset();
            AutoWalk.setElytraMode(legit, true);
            f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 66, 0));
            f.player.setOnGround(true);
            f.tick();
            check(f.player.jumps == 1 && f.network.starts == 0, "grounded flight jumps first: legit=" + legit);
            f.player.setOnGround(false);
            f.player.setMotion(0D, 0.2D, 0D);
            f.tick();
            check(f.network.starts == 0, "takeoff waits until falling: legit=" + legit);
            f.player.setMotion(0D, -0.1D, 0D);
            f.tick();
            check(f.player.flying && f.network.starts == 1, "falling starts vanilla fall flight and sends one request: legit=" + legit);
        }
        f.reset();
        f.player.inventory.armorInventory.set(2, ItemStack.EMPTY);
        f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 66, 0));
        f.tick();
        check(!AutoWalk.isWalking() && !f.flight.isEnabled(), "missing elytra stops the owned helper");
    }

    private static void silentFlightActuallySteersAndChangesHeight(Fixture f) throws Exception {
        f.reset();
        f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 68, 0));
        f.player.flying = true;
        f.player.rotationYaw = 90F;
        f.tick();
        EventMove move = new EventMove(Vector3d.ZERO);
        f.flight.onMove(move);
        check(move.getX() > 0.9D && Math.abs(move.getZ()) < 0.001D && move.getY() > 0D,
                "silent route yaw and ascent drive the production ElytraFly move vector");
        check(f.player.rotationYaw == 90F, "silent steering leaves the camera free");
        EventMotion motion = new EventMotion(0.5D, 64D, 0.5D, 90F, 0F, false);
        f.walk.onMotion(motion);
        check(Math.abs(motion.getYaw() + 90F) < 0.001F, "submitted rotation faces the same route as actual movement");
        f.move(0.5D, 70D, 0.5D);
        f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 66, 0));
        f.player.flying = true;
        f.tick();
        f.flight.onMove(move);
        check(move.getY() < 0D, "normal route controls descent as well as ascent");
        check("Control".equals(f.flight.getStringSettingValueByName("Mode")), "route control preserves the user's mode setting");
    }

    private static void flightPlannerAndExecutorKeepCorners(Fixture f) throws Exception {
        f.reset();
        f.world.blocks.put(new BlockPos(0, 64, 1), Blocks.STONE.getDefaultState());
        f.world.blocks.put(new BlockPos(0, 65, 1), Blocks.STONE.getDefaultState());
        BlockPos start = f.player.getPosition();
        BlockPos goal = new BlockPos(1, 64, 2);
        ToGoPath path = ToGoPathfinder.plan(start, goal, ToGoSearch.Travel.FLY);
        check(path.isComplete() && path.size() >= 4, "flight planner routes around the L-corridor obstruction");
        check(ToGoPathfinder.canTraverse(start, path.get(1), false), "first planned L-corridor leg is traversable");
        check(!ToGoPathfinder.canTraverse(start, path.get(path.size() - 1), false),
                "the full route cannot be replaced with a diagonal through the obstacle");

        AutoWalk.startRoute(path, AutoWalk.Mode.ELYTRA);
        f.player.flying = true;
        f.tick();
        ToGoRouteTracker tracker = (ToGoRouteTracker) get(AutoWalk.class, null, "tracker");
        check(tracker.index() == 1 && (int) get(AutoWalk.class, null, "failedReplans") == 0,
                "AutoWalk aims at the first corner instead of rejecting and replanning a skipped diagonal");
        AutoWalk.stopRoute();
    }

    private static void pauseAndStopReleaseOwnedHelpers(Fixture f) throws Exception {
        f.reset();
        f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 68, 0));
        f.player.flying = true;
        f.tick();
        f.minecraft.currentScreen = (net.minecraft.client.gui.screen.inventory.InventoryScreen)
                unsafe().allocateInstance(net.minecraft.client.gui.screen.inventory.InventoryScreen.class);
        f.tick();
        EventMove move = new EventMove(new Vector3d(1D, 1D, 1D));
        f.flight.onMove(move);
        check(move.getX() == 0D && move.getY() == 0D && move.getZ() == 0D, "opening a screen pauses the owned flight vector");
        AutoWalk.stopRoute();
        check(!f.flight.isEnabled() && !(boolean) get(ElytraFly.class, f.flight, "toGoControl"), "stop releases owned flight and route control");
        check(!f.minecraft.gameSettings.keyBindForward.isKeyDown() && !f.minecraft.gameSettings.keyBindJump.isKeyDown(), "stop releases synthesized keys");
        EventMoveInput input = new EventMoveInput(0.2F, 0.3F, true, true, 0.3F);
        f.walk.onMoveInput(input);
        check(input.forward == 0.2F && input.strafe == 0.3F && input.jumping && input.sneaking, "stopped AutoWalk no longer overwrites input events");
        f.reset();
        f.flight.enabled = true;
        f.start(AutoWalk.Mode.ELYTRA, new BlockPos(6, 68, 0));
        f.walk.onWorldLoad(new EventLoadWorld());
        check(f.flight.isEnabled() && !(boolean) get(ElytraFly.class, f.flight, "toGoControl"), "world stop preserves a preexisting helper and releases its route override");
        f.reset();
        f.start(AutoWalk.Mode.BLOCKFLY, new BlockPos(6, 64, 0));
        check(f.bridge.isEnabled(), "BlockFly route acquires its helper");
        f.walk.onDisable();
        check(!f.bridge.isEnabled() && !AutoWalk.isWalking(), "disabling AutoWalk stops owned BlockFly");
    }

    private static void endRoutesStayBoundToTheirWorld(Fixture f) throws Exception {
        f.reset();
        set(World.class, f.world, "dimension", World.THE_END);
        check(ToGoNetherPathfinder.plan(new BlockPos(0, 64, 0), new BlockPos(4, 64, 0)) == null,
                "the Nether native planner is never used in the End");
        for (int x = 2; x <= 4; x++) {
            for (int z = -2; z <= 2; z++) f.world.blocks.remove(new BlockPos(x, 63, z));
        }
        ToGoPath route = ToGoPathfinder.plan(new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), ToGoSearch.Travel.WALK);
        check(!route.isEmpty() && !route.isComplete() && route.getLast().getX() <= 1,
                "End walking stops on the supported island instead of treating void as ground");

        AutoWalk.startRoute(route, AutoWalk.Mode.WALK);
        TestWorld overworld = (TestWorld) unsafe().allocateInstance(TestWorld.class);
        overworld.blocks = new HashMap<>();
        overworld.border = new WorldBorder();
        set(World.class, overworld, "dimension", World.OVERWORLD);
        f.minecraft.world = overworld;
        f.tick();
        check(!AutoWalk.isWalking(), "an End-bound route is stopped when the world/dimension instance changes");
        f.minecraft.world = f.world;
    }

    private static void bridgePlacesBeforeAdvancing(Fixture f) throws Exception {
        f.reset();
        f.world.blocks.remove(new BlockPos(1, 63, 0));
        f.start(AutoWalk.Mode.BRIDGE, new BlockPos(3, 64, 0));
        f.tick();
        EventMoveInput input = new EventMoveInput(1F, 0F, false, false, 0.3F);
        f.walk.onMoveInput(input);
        check(f.bridge.placements == 1 && f.world.blocks.containsKey(new BlockPos(1, 63, 0)),
                "bridge execution places the actual first unsupported footprint cell");
        check(input.forward == 0F, "bridge waits for support before providing forward input");
        f.tick();
        f.walk.onMoveInput(input);
        check(input.forward > 0F, "bridge resumes only after support exists in the world");
        check(!f.bridge.isEnabled(), "ordinary bridge placement does not enable the full scaffold module");
    }

    private static void bridgeUsesOffhandOnlyBlocks(Fixture f) throws Exception {
        f.reset();
        f.world.blocks.remove(new BlockPos(1, 63, 0));
        f.bridge.forceMainHandResource = false;
        f.player.inventory.setInventorySlotContents(40, new ItemStack(Blocks.STONE.asItem(), 8));
        f.start(AutoWalk.Mode.BRIDGE, new BlockPos(3, 64, 0));
        f.tick();
        check(f.bridge.placements == 1 && f.bridge.lastPlacementHand == Hand.OFF_HAND,
                "bridge availability and placement agree when blocks exist only in the offhand");
        check(f.world.blocks.containsKey(new BlockPos(1, 63, 0)), "offhand bridge placement confirms support below the path");
        f.bridge.forceMainHandResource = true;
    }

    private static void classifierStopsAtTheWaypoint(Fixture f) throws Exception {
        f.reset();
        f.move(1.1D, 64D, 0.5D);
        f.world.blocks.put(new BlockPos(2, 64, 0), Blocks.STONE.getDefaultState());
        check(ToGoObstacleClassifier.inspectAhead(new BlockPos(1, 64, 0)).decision == ToGoObstacleClassifier.Decision.CLEAR,
                "a dense corner waypoint does not inspect or mine a wall beyond the waypoint");
        f.move(0.5D, 64D, 0.5D);
        f.world.blocks.put(new BlockPos(1, 64, 0), Blocks.STONE.getDefaultState());
        check(ToGoObstacleClassifier.inspectAhead(new BlockPos(1, 65, 0)).decision == ToGoObstacleClassifier.Decision.CLEAR,
                "a planned one-block step is not mined as a foot obstacle");
    }

    private static void miningUsesTheRealFaceAndRechecksSafety(Fixture f) throws Exception {
        f.reset();
        BlockPos block = new BlockPos(1, 65, 0);
        f.world.blocks.put(block, Blocks.DIRT.getDefaultState());
        check(ToGoBlockController.mine(block) && f.controller.lastFace == Direction.WEST,
                "mining uses the near ray-traced face rather than the vector's far face");
        int attempts = f.controller.attempts;
        f.world.blocks.put(block, Blocks.MAGMA_BLOCK.getDefaultState());
        check(!ToGoBlockController.mine(block) && f.controller.attempts == attempts, "mine independently rejects a changed hazardous block");
        f.world.blocks.put(block, Blocks.BEDROCK.getDefaultState());
        check(!ToGoBlockController.mine(block), "mine independently rejects unbreakable blocks");
        f.world.blocks.put(block, Blocks.DIRT.getDefaultState());
        f.world.blocks.put(new BlockPos(0, 65, 0), Blocks.STONE.getDefaultState());
        check(!ToGoBlockController.mine(block), "mine cannot damage an occluded target");
        check(!ToGoBlockController.mine(new BlockPos(0, 63, 0)), "mine never removes current support");
    }

    private static void miningCannotWaitForever(Fixture f) throws Exception {
        f.reset();
        f.start(AutoWalk.Mode.WALK, new BlockPos(1, 64, 0));
        f.world.blocks.put(new BlockPos(1, 64, 0), Blocks.DIRT.getDefaultState());
        // A controller accepting damage while the world never changes models server-denied/protected mining.
        for (int tick = 0; tick < 201; tick++) f.tick();
        check(f.controller.attempts == 200, "a permanently unchanged mine target is bounded to 200 attempts");
        check(f.controller.resets > 0 && (int) get(AutoWalk.class, null, "failedReplans") > 0,
                "unchanged mining aborts controller damage and enters bounded replanning");
        AutoWalk.stopRoute();
        check(get(AutoWalk.class, null, "miningTarget") == null, "stop clears mining ownership");
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final TestWorld world;
        final TestController controller;
        final TestNetwork network;
        final TestWalk walk;
        final TestFlight flight;
        final TestBridge bridge;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(Entity.class, player, "eyeHeight", 1.62F);
            player.movementInput = new MovementInput();
            network = new TestNetwork();
            ClientPlayNetHandler connection = (ClientPlayNetHandler) unsafe.allocateInstance(ClientPlayNetHandler.class);
            set(ClientPlayNetHandler.class, connection, "netManager", network);
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.player = player;
            controller = (TestController) unsafe.allocateInstance(TestController.class);
            minecraft.playerController = controller;
            GameSettings settings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
            for (String name : new String[]{"Forward", "Back", "Left", "Right", "Jump", "Sneak"}) {
                set(GameSettings.class, settings, "keyBind" + name, new KeyBinding("togo.test." + name, 0, "key.categories.movement"));
            }
            set(Minecraft.class, minecraft, "gameSettings", settings);
            world = (TestWorld) unsafe.allocateInstance(TestWorld.class);
            world.blocks = new HashMap<>();
            world.border = new WorldBorder();
            minecraft.world = world;
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().moduleManager = new ModuleManager();
            walk = new TestWalk();
            flight = new TestFlight();
            bridge = new TestBridge();
            Client.getInstance().moduleManager.getModuleMap().put(AutoWalk.class, walk);
            Client.getInstance().moduleManager.getModuleMap().put(ElytraFly.class, flight);
            Client.getInstance().moduleManager.getModuleMap().put(BlockFly.class, bridge);
            ToGoLog.setEnabled(false);
            reset();
        }

        void reset() throws Exception {
            AutoWalk.stopRoute();
            minecraft.currentScreen = null;
            minecraft.world = world;
            move(0.5D, 64D, 0.5D);
            player.inventory.armorInventory.set(2, new ItemStack(Items.ELYTRA));
            player.rotationYaw = player.rotationPitch = 0F;
            player.setOnGround(false);
            player.flying = false;
            player.jumps = network.starts = controller.attempts = controller.resets = bridge.placements = 0;
            player.setMotion(Vector3d.ZERO);
            flight.enabled = bridge.enabled = false;
            bridge.forceMainHandResource = true;
            bridge.lastPlacementHand = null;
            walk.enabled = true;
            flight.clearToGoControl();
            world.blocks.clear();
            for (int x = -2; x <= 10; x++) for (int z = -2; z <= 2; z++) world.blocks.put(new BlockPos(x, 63, z), Blocks.STONE.getDefaultState());
            AutoWalk.setCancelKey(-1);
            AutoWalk.setAutoMine(true);
            AutoWalk.setElytraMode(false, true);
        }

        void move(double x, double y, double z) throws Exception {
            set(Entity.class, player, "positionVec", new Vector3d(x, y, z));
            set(Entity.class, player, "position", new BlockPos(x, y, z));
            player.setBoundingBox(new AxisAlignedBB(x - 0.3D, y, z - 0.3D, x + 0.3D, y + 1.8D, z + 0.3D));
        }

        void start(AutoWalk.Mode mode, BlockPos goal) {
            ToGoSearch.Travel travel = mode == AutoWalk.Mode.ELYTRA ? ToGoSearch.Travel.FLY
                    : mode == AutoWalk.Mode.WALK ? ToGoSearch.Travel.WALK : ToGoSearch.Travel.BRIDGE;
            AutoWalk.startRoute(new ToGoPath(List.of(player.getPosition(), goal), true).bind(world, goal, travel), mode);
        }

        void tick() { player.ticksExisted++; walk.TickEvent(new EventUpdate()); }
    }

    private static final class TestWalk extends AutoWalk {
        @Override public void setEnabled(boolean enabled) { this.setState(enabled); }
    }
    private static final class TestFlight extends ElytraFly {
        @Override public void setEnabled(boolean enabled) { this.setState(enabled); }
        @Override public void onEnable() { }
    }
    private static final class TestBridge extends BlockFly {
        int placements;
        boolean forceMainHandResource = true;
        Hand lastPlacementHand;
        @Override public void setEnabled(boolean enabled) { this.setState(enabled); }
        @Override public void onEnable() { }
        @Override public void onDisable() { }
        @Override public int getValidItemCount() { return 64; }
        @Override public boolean canPlaceItem(Hand hand) {
            if (hand == Hand.MAIN_HAND && forceMainHandResource) return true;
            return super.canPlaceItem(hand);
        }
        @Override public net.minecraft.util.ActionResultType placeBlockWithSpoof(Hand hand, BlockRayTraceResult trace) {
            placements++;
            lastPlacementHand = hand;
            ((TestWorld) mc.world).blocks.put(trace.getPos().offset(trace.getFace()), Blocks.STONE.getDefaultState());
            return net.minecraft.util.ActionResultType.SUCCESS;
        }
    }
    private static final class TestPlayer extends ClientPlayerEntity {
        boolean flying;
        int jumps;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isElytraFlying() { return flying; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean isPotionActive(Effect effect) { return false; }
        @Override public boolean func_234569_d_(BlockState state) { return true; }
        @Override public void startFallFlying() { flying = true; }
        @Override public void jump() { jumps++; setMotion(0D, 0.42D, 0D); }
        @Override public void swingArm(Hand hand) { }
    }
    private static final class TestController extends PlayerController {
        int attempts, resets;
        Direction lastFace;
        private TestController() { super(null, null); }
        @Override public float getBlockReachDistance() { return 4.5F; }
        @Override public boolean onPlayerDamageBlock(BlockPos pos, Direction face) { attempts++; lastFace = face; return true; }
        @Override public void resetBlockRemoving() { resets++; }
    }
    private static final class TestNetwork extends NetworkManager {
        int starts;
        TestNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public void sendPacket(IPacket<?> packet) { if (packet instanceof CEntityActionPacket) starts++; }
    }
    private static final class TestWorld extends ClientWorld {
        Map<BlockPos, BlockState> blocks;
        WorldBorder border;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0L); }
        @Override public boolean chunkExists(int x, int z) { return true; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public Stream<net.minecraft.util.math.shapes.VoxelShape> getCollisionShapes(Entity entity, AxisAlignedBB box) {
            return blocks.entrySet().stream().filter(entry -> !entry.getValue().getCollisionShape(this, entry.getKey()).isEmpty())
                    .filter(entry -> box.intersects(new AxisAlignedBB(entry.getKey())))
                    .map(entry -> net.minecraft.util.math.shapes.VoxelShapes.create(new AxisAlignedBB(entry.getKey())));
        }
    }
    private static Object get(Class<?> type, Object instance, String name) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(instance);
    }
    private static void set(Class<?> type, Object instance, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(instance, value);
    }
    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null);
    }
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}

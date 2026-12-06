package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.combat.ExplosionDamage;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.attributes.Attribute;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.potion.Effect;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DimensionType;
import net.minecraft.world.GameType;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Drives production mending, placement and burrow packets without a game window or a socket. */
public final class CpvpIntegrationCheck {
    private static int checks;
    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(), "registries initialize");
        Fixture f = new Fixture();
        mendingCycle(f);
        offhandAndBorrowing(f);
        placementAndSlotTransactions(f);
        completeBurrow(f);
        autoPushTimeoutReset(f);
        targetValidityAndDamage(f);
        anchorPhases(f);
        System.out.println("CpvpIntegrationCheck: " + checks + " assertions passed");
    }

    private static void mendingCycle(Fixture f) {
        f.reset();
        AutoEXP exp = f.exp();
        ItemStack helmet = damagedHelmet(85);
        f.player.inventory.armorInventory.set(3, helmet);
        f.player.inventory.setInventorySlotContents(2, new ItemStack(Items.EXPERIENCE_BOTTLE, 10));
        f.player.inventory.currentItem = 5;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 1 && f.controller.throwPitch == 90F, "damaged mending armor starts a downward throw");
        check(f.player.inventory.currentItem == 5 && f.player.rotationPitch == 13F, "throw restores the selected slot and local pitch");
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 1, "duplicate callbacks cannot throw twice in a tick");
        helmet.setDamage(helmet.getMaxDamage() / 2);
        f.player.ticksExisted++;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 2, "repair continues above the start threshold");
        helmet.setDamage(0);
        f.player.ticksExisted++;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 2, "fully repaired equipment stops bottle use");
        exp.onWorldChange(new EventLoadWorld());
        helmet.setDamage(helmet.getMaxDamage() / 2);
        f.player.ticksExisted++;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 2, "a new world discards an unfinished repair cycle");
        f.player.inventory.armorInventory.set(3, ItemStack.EMPTY);
        ItemStack plain = new ItemStack(Items.DIAMOND_HELMET);
        plain.setDamage(plain.getMaxDamage() - 1);
        f.player.inventory.armorInventory.set(3, plain);
        f.player.ticksExisted++;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 2, "unenchanted broken gear cannot waste bottles");
    }

    private static void offhandAndBorrowing(Fixture f) {
        f.reset();
        AutoEXP exp = f.exp();
        exp.getSettingMap().get("OnlyBroken").setCurrentValue(false);
        f.player.inventory.setInventorySlotContents(40, new ItemStack(Items.EXPERIENCE_BOTTLE, 5));
        f.player.inventory.currentItem = 4;
        exp.onUpdate(new EventUpdate());
        check(f.controller.lastHand == Hand.OFF_HAND && f.player.inventory.currentItem == 4, "offhand bottles preserve the held tool");
        f.reset();
        exp = f.exp();
        exp.getSettingMap().get("OnlyBroken").setCurrentValue(false);
        f.player.inventory.currentItem = 4;
        f.player.inventory.setInventorySlotContents(4, new ItemStack(Items.DIAMOND_SWORD));
        f.player.inventory.setInventorySlotContents(10, new ItemStack(Items.EXPERIENCE_BOTTLE, 8));
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 1 && f.player.inventory.getStackInSlot(4).getItem() == Items.DIAMOND_SWORD,
                "inventory borrowing restores the displaced sword");
        check(f.player.inventory.getStackInSlot(10).getItem() == Items.EXPERIENCE_BOTTLE
                && f.player.inventory.getStackInSlot(10).getCount() == 7 && !InventorySwitch.isSwapPending(), "unused bottles return to their source");
        f.controller.failThrow = true;
        f.player.ticksExisted++;
        try { exp.onUpdate(new EventUpdate()); throw new AssertionError("expected recording failure"); }
        catch (IllegalStateException expected) { }
        check(f.player.inventory.getStackInSlot(4).getItem() == Items.DIAMOND_SWORD && !InventorySwitch.isSwapPending()
                && f.player.rotationPitch == 13F, "failed use restores borrowed inventory and rotation in finally");
        f.controller.failThrow = false;
        f.player.openContainer = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        f.player.ticksExisted++;
        exp.onUpdate(new EventUpdate());
        check(f.controller.throwsCount == 1, "mending never swaps player slot numbers into a chest window");
    }

    private static void placementAndSlotTransactions(Fixture f) {
        f.reset();
        InventorySwitch.switchToSlot(3);
        InventorySwitch.switchToSlot(3);
        check(f.connection.count(CHeldItemChangePacket.class) == 1, "selecting an already synchronized slot sends no duplicate packet");
        BlockPos pos = new BlockPos(1, 64, 0);
        f.world.blocks.put(pos.down(), Blocks.CHEST.getDefaultState());
        f.connection.packets.clear();
        check(BlockPlace.tryPlace(pos, false, 5D, false), "container support produces a placement attempt");
        List<IPacket<?>> packets = f.connection.packets;
        check(packets.get(0) instanceof CEntityActionPacket
                && ((CEntityActionPacket) packets.get(0)).getAction() == CEntityActionPacket.Action.PRESS_SHIFT_KEY,
                "container placement presses shift before clicking");
        check(packets.get(1) instanceof CPlayerTryUseItemOnBlockPacket
                && packets.get(2) instanceof CEntityActionPacket && !f.player.sneaking,
                "container placement sends use and releases its temporary shift state");
        check(!BlockPlace.tryPlace(new BlockPos(30, 64, 0), false, 5D, false), "out of reach cells are rejected");
        f.world.loaded = false;
        check(!BlockPlace.canReplace(pos), "unloaded blocks are not treated as air");
        f.world.loaded = true;
        BlockPlace.packetPlace = false;
        f.controller.blockResult = ActionResultType.FAIL;
        check(!BlockPlace.tryPlace(pos, false, 5D, false) && !f.player.sneaking, "failed controller clicks are not counted as placed");
        BlockPlace.packetPlace = true;
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.OBSIDIAN));
        f.player.openContainer = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        InventorySwitch.silentSwap(9, 0);
        check(!InventorySwitch.isSwapPending(), "inventory swap refuses a foreign container");
    }

    private static void completeBurrow(Fixture f) throws Exception {
        f.reset();
        Burrow burrow = new Burrow();
        burrow.enabled = true;
        burrow.getSettingMap().get("Disable").setCurrentValue(false);
        burrow.getSettingMap().get("Down").setCurrentValue(false);
        burrow.getSettingMap().get("Rotate").setCurrentValue(false);
        burrow.onEnable();
        f.player.inventory.currentItem = 3;
        f.player.inventory.setInventorySlotContents(1, new ItemStack(Items.OBSIDIAN, 64));
        f.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
        burrow.onUpdate(new EventUpdate());
        List<CPlayerPacket> movement = new ArrayList<>();
        for (IPacket<?> packet : f.connection.packets) if (packet instanceof CPlayerPacket) movement.add((CPlayerPacket) packet);
        check(movement.size() == 5, "burrow submits four jump positions and a final offset");
        check(Math.abs(movement.get(3).getY(0D) - 65.16610926093821D) < 1E-9D
                && movement.get(4).getY(0D) == 67D, "jump clears the placed cube before the configured final move");
        check(f.connection.count(CPlayerTryUseItemOnBlockPacket.class) == 1 && f.player.inventory.currentItem == 3
                && f.player.isOnGround(), "burrow clicks once and restores local ground and held item");
        int before = f.connection.packets.size();
        burrow.onUpdate(new EventUpdate());
        check(before == f.connection.packets.size(), "unconfirmed burrow is not spammed every tick");
        f.world.blocks.put(new BlockPos(0, 64, 0), Blocks.OBSIDIAN.getDefaultState());
        burrow.onUpdate(new EventUpdate());
        check(((List<?>) get(Burrow.class, burrow, "pending")).isEmpty(), "world block confirmation releases pending burrow state");
        burrow.onWorldChange(new EventLoadWorld());
    }

    private static void autoPushTimeoutReset(Fixture f) throws Exception {
        f.reset();
        AutoPush push = new AutoPush();
        Chronometer retry = (Chronometer) get(AutoPush.class, push, "retryTimer");
        retry.rewind(-2000L);
        check(retry.hasPassed(1200L), "fixture ages the previous piston-extension timeout");
        push.enabled = true;
        push.onEnable();
        check(!retry.hasPassed(1200L), "re-enabled AutoPush starts a fresh extension timeout");
        push.onDisable();
    }

    private static void targetValidityAndDamage(Fixture f) throws Exception {
        f.reset();
        TestPlayer near = f.other(2D), far = f.other(4D);
        f.world.players.add(far);
        f.world.players.add(near);
        check(CombatUtil.getEnemies(6D).get(0) == near, "combat targets sort by actual distance");
        set(Entity.class, near, "lastTickPosX", 1.5D);
        set(Entity.class, near, "lastTickPosY", 63.5D);
        set(Entity.class, near, "lastTickPosZ", 0.5D);
        Vector3d predicted = CombatUtil.getEntityPosVec(near, 2);
        check(Math.abs(predicted.x - 3.0D) < 1.0E-9D && Math.abs(predicted.y - 65.0D) < 1.0E-9D,
                "CPVP target prediction includes both horizontal and vertical movement");
        BlockPos ownedMine = new BlockPos(2, 64, 0);
        check(AutoCity.shouldContinueOwnedMine(ownedMine, ownedMine, true, true),
                "AutoCity keeps its valid active mine even after the candidate list shifts");
        check(!AutoCity.shouldContinueOwnedMine(ownedMine, ownedMine, true, false)
                && !AutoCity.shouldContinueOwnedMine(ownedMine, new BlockPos(3, 64, 0), true, true),
                "AutoCity releases ownership when the mine is invalid or belongs to another cell");
        near.spectator = true;
        check(!CombatUtil.isValid(near, 6D), "spectators are invalid combat targets");
        near.spectator = false;
        near.abilities.isCreativeMode = true;
        check(!CombatUtil.isValid(near, 6D), "creative players are excluded");
        BlockPos source = new BlockPos(3, 64, 0);
        f.world.blocks.clear();
        float emptyDamage = ExplosionDamage.anchor(source, f.player);
        f.world.blocks.put(source, Blocks.RESPAWN_ANCHOR.getDefaultState());
        float existingDamage = ExplosionDamage.anchor(source, f.player);
        check(emptyDamage > 0F && Math.abs(emptyDamage - existingDamage) < 1E-5F, "an anchor never shields players from its own explosion");
        f.world.difficulty = Difficulty.PEACEFUL;
        check(ExplosionDamage.anchor(source, f.player) == 0F, "peaceful explosion damage is zero");
        f.world.difficulty = Difficulty.HARD;
        check(ExplosionDamage.anchor(source, f.player) > existingDamage, "hard difficulty scales damage before armor");
    }

    private static void anchorPhases(Fixture f) throws Exception {
        f.reset();
        AutoAnchor anchor = new AutoAnchor();
        anchor.enabled = true;
        anchor.getSettingMap().get("LatencyComp").setCurrentValue(false);
        anchor.getSettingMap().get("Min").setCurrentValue(0F);
        anchor.getSettingMap().get("MaxSelf").setCurrentValue(36F);
        anchor.getSettingMap().get("NoSuicide").setCurrentValue(false);
        anchor.getSettingMap().get("Rotate").setCurrentValue(false);
        anchor.getSettingMap().get("Instant").setCurrentValue(false);
        BlockPos pos = new BlockPos(3, 64, 0);
        TestPlayer enemy = f.other(4D);
        f.world.players.add(enemy);
        f.player.inventory.setInventorySlotContents(1, new ItemStack(Items.GLOWSTONE, 10));
        f.player.inventory.setInventorySlotContents(2, new ItemStack(Items.RESPAWN_ANCHOR, 10));
        f.world.blocks.put(pos, Blocks.RESPAWN_ANCHOR.getDefaultState());
        set(AutoAnchor.class, anchor, "currentPos", pos);
        anchor.displayTarget = enemy;
        ((Chronometer) get(AutoAnchor.class, anchor, "calcTimer")).reset();
        anchor.onUpdate(new EventUpdate());
        check(f.connection.count(CPlayerTryUseItemOnBlockPacket.class) == 1 && anchor.currentCharge() == 0,
                "anchor charging sends a packet without inventing a charged client block");
        anchor.onUpdate(new EventUpdate());
        check(f.connection.count(CPlayerTryUseItemOnBlockPacket.class) == 1, "anchor waits for charge confirmation");
        f.world.blocks.put(pos, Blocks.RESPAWN_ANCHOR.getDefaultState().with(net.minecraft.block.RespawnAnchorBlock.CHARGES, 1));
        anchor.onUpdate(new EventUpdate());
        check(f.connection.count(CPlayerTryUseItemOnBlockPacket.class) == 2 && f.world.blocks.containsKey(pos),
                "confirmed charge can detonate without clearing the block locally");
        anchor.onUpdate(new EventUpdate());
        check(f.connection.count(CPlayerTryUseItemOnBlockPacket.class) == 2, "unconfirmed detonation is not duplicated");
        anchor.onWorldChange(new EventLoadWorld());
        check(anchor.displayTarget == null && anchor.phase() == 0, "world change clears the anchor target and phase");
    }

    private static ItemStack damagedHelmet(int damagePercent) {
        ItemStack stack = new ItemStack(Items.DIAMOND_HELMET);
        stack.addEnchantment(Enchantments.MENDING, 1);
        stack.setDamage(stack.getMaxDamage() * damagePercent / 100);
        return stack;
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final TestWorld world;
        final RecordingConnection connection;
        final TestController controller;
        Fixture() throws Exception {
            minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            world = (TestWorld) unsafe().allocateInstance(TestWorld.class);
            world.blocks = new HashMap<>(); world.entities = new ArrayList<>(); world.players = new ArrayList<>(); world.border = new WorldBorder();
            player = other(0.5D);
            connection = (RecordingConnection) unsafe().allocateInstance(RecordingConnection.class);
            connection.packets = new ArrayList<>();
            set(ClientPlayerEntity.class, player, "connection", connection);
            controller = (TestController) unsafe().allocateInstance(TestController.class);
            set(PlayerController.class, controller, "mc", minecraft);
            set(PlayerController.class, controller, "connection", connection);
            set(PlayerController.class, controller, "currentGameType", GameType.SURVIVAL);
            minecraft.player = player; minecraft.world = world; minecraft.playerController = controller;
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
        }
        TestPlayer other(double x) throws Exception {
            TestPlayer p = (TestPlayer) unsafe().allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, p, "inventory", new PlayerInventory(p));
            set(PlayerEntity.class, p, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, p, "container", new PlayerContainer(p.inventory, false, p));
            p.openContainer = p.container;
            set(Entity.class, p, "positionVec", new Vector3d(x, 64D, 0.5D));
            set(Entity.class, p, "position", new BlockPos(x, 64D, 0.5D));
            set(Entity.class, p, "eyeHeight", 1.62F);
            p.setBoundingBox(new AxisAlignedBB(x - 0.3D, 64D, 0.2D, x + 0.3D, 65.8D, 0.8D));
            p.world = world; p.setMotion(Vector3d.ZERO);
            return p;
        }
        void reset() {
            player.inventory.clear(); player.inventory.setItemStack(ItemStack.EMPTY); player.inventory.currentItem = 0;
            player.openContainer = player.container; player.ticksExisted = 100; player.rotationPitch = 13F;
            player.active = player.sneaking = player.spectator = false; player.setOnGround(true); player.abilities.isCreativeMode = false;
            world.blocks.clear(); world.entities.clear(); world.players.clear(); world.entities.add(player); world.players.add(player);
            world.loaded = true; world.difficulty = Difficulty.NORMAL;
            connection.packets.clear(); controller.throwsCount = 0; controller.failThrow = false; controller.blockResult = ActionResultType.SUCCESS;
            minecraft.currentScreen = null; BlockPlace.packetPlace = true; BlockPlace.airPlaceMode = false; BlockPlace.visual = false;
            InventorySwitch.swapBack(); controller.setCurrentPlayerItem(0);
        }
        AutoEXP exp() {
            AutoEXP result = new AutoEXP(); result.enabled = true; result.onEnable();
            result.getSettingMap().get("Delay").setCurrentValue(0F); return result;
        }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        boolean active, sneaking, spectator;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public float getHealth() { return 20F; }
        @Override public boolean isSpectator() { return spectator; }
        @Override public boolean isCreative() { return abilities.isCreativeMode; }
        @Override public boolean isHandActive() { return active; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public void setSneaking(boolean value) { sneaking = value; }
        @Override public boolean isPassenger() { return false; }
        @Override public void swingArm(Hand hand) { }
        @Override public int getTotalArmorValue() { return 20; }
        @Override public double getAttributeValue(Attribute attribute) { return 8D; }
        @Override public boolean isPotionActive(Effect effect) { return false; }
        @Override public float getAbsorptionAmount() { return 0F; }
    }
    private static final class TestController extends PlayerController {
        int throwsCount; float throwPitch; Hand lastHand; boolean failThrow; ActionResultType blockResult;
        private TestController() { super(null, null); }
        @Override public ActionResultType processRightClick(PlayerEntity p, net.minecraft.world.World w, Hand hand) {
            if (failThrow) throw new IllegalStateException("recording use failure");
            throwsCount++; throwPitch = p.rotationPitch; lastHand = hand; p.getHeldItem(hand).shrink(1); return ActionResultType.SUCCESS;
        }
        @Override public ActionResultType processRightClickBlock(ClientPlayerEntity p, ClientWorld w, BlockPos pos, Direction side, Vector3d hit, Hand hand) {
            return blockResult;
        }
    }
    private static final class RecordingConnection extends ClientPlayNetHandler {
        List<IPacket<?>> packets;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public void sendPacket(IPacket<?> packet) { packets.add(packet); }
        int count(Class<?> type) { return (int) packets.stream().filter(type::isInstance).count(); }
    }
    private static final class TestWorld extends ClientWorld {
        Map<BlockPos, BlockState> blocks; List<Entity> entities; List<net.minecraft.client.entity.player.AbstractClientPlayerEntity> players; WorldBorder border; boolean loaded; Difficulty difficulty;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0L); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public boolean isBlockLoaded(BlockPos pos) { return loaded; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public List<net.minecraft.client.entity.player.AbstractClientPlayerEntity> getPlayers() { return players; }
        @Override public Difficulty getDifficulty() { return difficulty; }
        @Override public DimensionType getDimensionType() { return DimensionType.OVERWORLD_TYPE; }
        @Override public BlockRayTraceResult rayTraceBlocks(RayTraceContext context) {
            return BlockRayTraceResult.createMiss(context.getEndVec(), Direction.UP, new BlockPos(context.getEndVec()));
        }
        @Override public <T extends Entity> List<T> getEntitiesWithinAABB(Class<? extends T> type, AxisAlignedBB box, Predicate<? super T> predicate) {
            List<T> result = new ArrayList<>();
            for (Entity e : entities) if (type.isInstance(e) && e.getBoundingBox().intersects(box) && (predicate == null || predicate.test(type.cast(e)))) result.add(type.cast(e));
            return result;
        }
        @Override public List<Entity> getEntitiesInAABBexcluding(Entity excluded, AxisAlignedBB box, Predicate<? super Entity> predicate) {
            List<Entity> result = new ArrayList<>();
            for (Entity e : entities) if (e != excluded && e.getBoundingBox().intersects(box) && (predicate == null || predicate.test(e))) result.add(e);
            return result;
        }
        @Override public boolean hasNoCollisions(Entity entity, AxisAlignedBB box) { return true; }
    }
    private static Unsafe unsafe() throws Exception { Field f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (Unsafe) f.get(null); }
    private static void set(Class<?> owner, Object object, String name, Object value) throws Exception { Field f = owner.getDeclaredField(name); f.setAccessible(true); f.set(object, value); }
    private static Object get(Class<?> owner, Object object, String name) throws Exception { Field f = owner.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}

package com.mentalfrostbyte.jello.module.impl.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.world.World;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;

/** Production chest planning and tick execution with real containers, without a window or server. */
public final class ChestStealerCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        timingBoundaries();
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item data initializes");
        Fixture fixture = new Fixture();
        bestItemsAndEquipment(fixture);
        fullInventoryMerges(fixture);
        boundedBurstAndSessionDelays(fixture);
        boostReturnsOwnedItems(fixture);
        screenAndLifecycle(fixture);
        silentScreenLifecycle(fixture);
        profileMigration(fixture);
        System.out.println("ChestStealerCheck: " + checks + " checks passed");
    }

    private static void timingBoundaries() {
        ChestStealState state = new ChestStealState();
        Object first = new Object();
        state.open(first, 1000L);
        check(state.isFor(first) && !state.isFor(new Object()), "sessions use container identity");
        check(!state.ready(1349L, 350L) && state.ready(1350L, 350L), "start delay boundary");
        state.onAction(4, 1350L, 90L);
        check(!state.ready(1439L, 350L) && state.ready(1440L, 350L), "sampled click delay remains stable");
        check(state.remainingBudget(4, 4) == 3, "first action consumes one click");
        state.onAction(4, 1350L, 0L);
        check(state.remainingBudget(4, 4) == 2, "duplicate tick calls share their budget");
        check(state.remainingBudget(5, 4) == 4, "new tick replenishes budget");
        check(!state.mayClose(1500L, 350L) && !state.mayClose(1849L, 350L)
                && state.mayClose(1850L, 350L), "idle close delay is measured once");
        state.hasWork();
        check(!state.mayClose(2000L, 350L), "new work restarts idle close timer");
        state.open(new Object(), 3000L);
        check(!state.ready(3349L, 350L), "replacement container restarts start delay");
        state.reset();
        check(!state.ready(10000L, 0L), "world reset discards old timing");
    }

    private static void bestItemsAndEquipment(Fixture f) {
        f.start();
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.IRON_SWORD));
        f.chest.getSlot(0).putStack(new ItemStack(Items.WOODEN_SWORD));
        f.chest.getSlot(1).putStack(new ItemStack(Items.DIAMOND_SWORD));
        f.chest.getSlot(2).putStack(new ItemStack(Items.DIAMOND_SWORD));
        ChestStealer.Move move = f.module.nextMove(f.chest);
        check(move != null && move.slot() == 1, "best chest sword beats owned sword and ties choose one slot");
        f.chest.slotClick(move.slot(), move.button(), move.type(), f.player);
        check(f.module.nextMove(f.chest) == null, "already-owned equal or weaker swords are not taken again");
        f.player.inventory.setInventorySlotContents(39, new ItemStack(Items.DIAMOND_HELMET));
        f.chest.getSlot(3).putStack(new ItemStack(Items.IRON_HELMET));
        check(f.module.nextMove(f.chest) == null, "equipped armour participates in chest comparisons");
        f.chest.getSlot(4).putStack(new ItemStack(Items.STICK));
        flag(f.module, "Ignore Junk", false);
        check(f.module.nextMove(f.chest) != null, "Ignore Junk off permits duplicates and junk");
    }

    private static void fullInventoryMerges(Fixture f) {
        f.start();
        flag(f.module, "Ignore Junk", false);
        for (int slot = 0; slot < 36; slot++) f.player.inventory.setInventorySlotContents(slot, new ItemStack(Items.COBBLESTONE, 64));
        f.player.inventory.getStackInSlot(0).setCount(63);
        f.chest.getSlot(0).putStack(new ItemStack(Items.COBBLESTONE, 2));
        check(ChestStealer.capacityFor(f.chest, f.chest.getSlot(0).getStack(), -1) == 1,
                "full inventory still accepts one matching item");
        ChestStealer.Move move = f.module.nextMove(f.chest);
        check(move != null && move.type() == ClickType.QUICK_MOVE, "mergeable full inventory is not treated as finished");
        f.chest.slotClick(move.slot(), move.button(), move.type(), f.player);
        check(f.chest.getSlot(0).getStack().getCount() == 1 && f.module.nextMove(f.chest) == null,
                "partially merged chest stack stops when all destinations are full");
        f.player.inventory.getStackInSlot(0).setCount(63);
        f.chest.getSlot(0).getStack().setDisplayName(new StringTextComponent("Other stack"));
        check(f.module.nextMove(f.chest) == null, "incompatible NBT is not considered merge capacity");
        f.player.inventory.setInventorySlotContents(10, ItemStack.EMPTY);
        check(f.module.nextMove(f.chest) != null, "empty inventory slot is valid capacity");
    }

    private static void boundedBurstAndSessionDelays(Fixture f) {
        f.start();
        number(f.module, "Start Delay", 0F);
        number(f.module, "Min Delay", 0F);
        number(f.module, "Max Delay", 0F);
        number(f.module, "Max Clicks", 4F);
        flag(f.module, "Instant", true);
        for (int slot = 0; slot < 8; slot++) f.chest.getSlot(slot).putStack(new ItemStack(Items.GOLDEN_APPLE, 64));
        f.tick(0L);
        check(f.module.clicks == 4, "float-backed Max Clicks setting gives the configured four-click burst");
        f.module.onTick(new EventUpdate());
        check(f.module.clicks == 4, "repeated same-tick callbacks cannot exceed click limit");
        f.tick(50L);
        check(f.module.clicks == 8, "next tick replans and takes remaining stacks");
        f.start();
        number(f.module, "Start Delay", 0.35F);
        number(f.module, "Min Delay", 0.1F);
        number(f.module, "Max Delay", 0.1F);
        number(f.module, "Close Delay", 0.2F);
        f.chest.getSlot(0).putStack(new ItemStack(Items.GOLDEN_APPLE));
        f.tick(0L);
        f.tick(349L);
        check(f.module.clicks == 0, "new session honours start delay");
        f.tick(350L);
        check(f.module.clicks == 1 && f.module.closed == 0, "first move starts the separate idle timer");
        f.tick(549L);
        check(f.module.closed == 0, "close delay does not expire early");
        f.tick(550L);
        check(f.module.closed == 1 && !f.module.field23621, "finished chest closes and releases ownership");
    }

    private static void boostReturnsOwnedItems(Fixture f) {
        f.start();
        InvManager manager = new InvManager();
        manager.setSetting("Sort", "Hotbar");
        Client.getInstance().moduleManager.getModuleMap().put(InvManager.class, manager);
        flag(f.module, "InvManager Boost", true);
        number(f.module, "Start Delay", 0F);
        number(f.module, "Min Delay", 0F);
        number(f.module, "Max Delay", 0F);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.WOODEN_SWORD));
        f.chest.getSlot(0).putStack(new ItemStack(Items.DIAMOND_SWORD));
        ChestStealer.Move move = f.module.nextMove(f.chest);
        check(move != null && move.type() == ClickType.SWAP && move.button() == 0, "boost uses configured weapon hotbar slot");
        f.tick(0L);
        check(f.player.inventory.getStackInSlot(0).getItem() == Items.DIAMOND_SWORD, "boost immediately equips the upgrade");
        for (int slot = 1; slot < 36; slot++) f.player.inventory.setInventorySlotContents(slot, new ItemStack(Items.COBBLESTONE, 64));
        number(f.module, "Close Delay", 0F);
        f.tick(50L);
        check(f.module.closed == 0 && f.chest.getSlot(0).getStack().getItem() == Items.WOODEN_SWORD,
                "an owned item awaiting recovery prevents auto-close when capacity changes");
        f.player.inventory.setInventorySlotContents(9, ItemStack.EMPTY);
        f.tick(100L);
        check(count(f.player.inventory, Items.WOODEN_SWORD) == 1 && f.chest.getSlot(0).getStack().isEmpty(),
                "displaced owned sword is recovered even though it is now weaker");
        f.start();
        Client.getInstance().moduleManager.getModuleMap().put(InvManager.class, manager);
        flag(f.module, "InvManage", true);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.COBBLESTONE, 64));
        f.player.inventory.setInventorySlotContents(1, new ItemStack(Items.STONE, 64));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STONE, 64));
        for (int i = 0; i < 4; i++) {
            move = f.module.nextMove(f.chest);
            if (move == null) break;
            f.chest.slotClick(move.slot(), move.button(), move.type(), f.player);
        }
        check(f.module.nextMove(f.chest) == null, "equal block types settle in a stable hotbar layout");
    }

    private static void screenAndLifecycle(Fixture f) {
        f.start();
        flag(f.module, "Full Silent", true);
        f.minecraft.currentScreen = new ChestScreen(f.chest, f.player.inventory, new StringTextComponent("Shop"));
        check(!ChestStealer.shouldSilenceChestScreen(), "unaccepted menu is not hidden");
        number(f.module, "Start Delay", 0F);
        f.chest.getSlot(0).putStack(new ItemStack(Items.GOLDEN_APPLE));
        f.tick(0L);
        check(f.module.clicks == 0 && !f.module.field23621, "generic container menus are not looted");
        f.minecraft.currentScreen = new ChestScreen(f.chest, f.player.inventory, new StringTextComponent("Chest"));
        check(ChestStealer.shouldSilenceChestScreen(), "Full Silent compatibility hook remains available");
        f.player.inventory.setItemStack(new ItemStack(Items.STONE));
        f.tick(50L);
        check(f.module.clicks == 0 && f.module.closed == 0, "carried cursor item pauses looting and closing");
        f.player.inventory.setItemStack(ItemStack.EMPTY);
        f.tick(100L);
        check(f.module.clicks == 1, "looting resumes once cursor clears");
        f.module.onWorldLoad(new EventLoadWorld());
        check(!f.module.field23621, "world transition releases chest session");
        f.start();
        number(f.module, "Start Delay", 0F);
        f.tick(0L);
        ChestScreen screen = (ChestScreen) f.minecraft.currentScreen;
        f.minecraft.currentScreen = null;
        f.chest.getSlot(0).putStack(new ItemStack(Items.GOLDEN_APPLE));
        f.tick(50L);
        check(f.module.clicks == 0, "a detached container is not treated as an active screen");
        f.minecraft.currentScreen = screen;
        f.tick(100L);
        check(f.module.clicks == 1, "restoring the same live screen resumes the owned session");
        f.module.onDisable();
        check(f.module.closed == 0 && !f.module.field23621 && f.minecraft.currentScreen == screen,
                "disable leaves the real screen and its vanilla close lifecycle intact");
    }

    private static void silentScreenLifecycle(Fixture f) {
        for (String option : new String[]{"Full Silent", "AntiGUI"}) {
            f.start();
            flag(f.module, option, true);
            number(f.module, "Start Delay", 0F);
            number(f.module, "Min Delay", 0F);
            number(f.module, "Max Delay", 0F);
            f.chest.getSlot(0).putStack(new ItemStack(Items.GOLDEN_APPLE));
            ChestScreen screen = (ChestScreen) f.minecraft.currentScreen;
            check(ChestStealer.shouldSilenceChestScreen(), option + " suppresses rendering of an accepted chest");
            f.tick(0L);
            check(f.minecraft.currentScreen == screen && !screen.passEvents,
                    option + " retains the real screen and native gameplay-input suppression");
            check(f.player.openContainer == f.chest && f.module.clicks == 1 && f.module.field23621,
                    option + " keeps its real container and normal looting session");
            f.module.enabled = false;
            f.module.onDisable();
            check(!ChestStealer.shouldSilenceChestScreen() && f.minecraft.currentScreen == screen,
                    "disabling " + option + " reveals the original screen without reopening or closing it");
        }
    }

    private static void profileMigration(Fixture f) {
        f.start();
        JsonObject config = new JsonObject();
        config.addProperty("enabled", false);
        config.addProperty("allowed", true);
        JsonArray options = new JsonArray();
        config.add("options", options);
        options.add(option("Delay", 0.17F));
        options.add(option("First Item", 0.29F));
        options.add(option("Max Delay", 0.22F));
        String original = config.toString();
        f.module.initialize(config);
        check(f.module.getNumberValueBySettingName("Start Delay") == 0.29F
                && f.module.getNumberValueBySettingName("Min Delay") == 0.17F,
                "legacy timing keys migrate to the new settings");
        check(f.module.getNumberValueBySettingName("Max Delay") == 0.22F, "explicit new range value wins over legacy value");
        check(config.toString().equals(original), "loading a profile does not rewrite its source JSON");
        check(f.module.getSettingMap().containsKey("HUD") && f.module.getSettingMap().containsKey("AntiGUI")
                && f.module.getSettingMap().containsKey("Full Silent"), "chest UI options remain compatible");
    }

    private static JsonObject option(String name, float value) {
        JsonObject result = new JsonObject();
        result.addProperty("name", name);
        result.addProperty("value", value);
        return result;
    }

    private static int count(PlayerInventory inventory, net.minecraft.item.Item item) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) if (inventory.getStackInSlot(slot).getItem() == item) count += inventory.getStackInSlot(slot).getCount();
        return count;
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final TestModule module;
        ChestContainer chest;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            set(Entity.class, player, "positionVec", new Vector3d(0.5D, 64D, 0.5D));
            set(Entity.class, player, "position", new BlockPos(0, 64, 0));
            set(Entity.class, player, "eyeHeight", 1.62F);
            ClientPlayNetHandler connection = (ClientPlayNetHandler) unsafe.allocateInstance(ClientPlayNetHandler.class);
            set(ClientPlayNetHandler.class, connection, "netManager", new net.minecraft.network.NetworkManager(net.minecraft.network.PacketDirection.CLIENTBOUND));
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.player = player;
            ClientWorld world = (ClientWorld) unsafe.allocateInstance(ClientWorld.class);
            set(World.class, world, "loadedTileEntityList", new ArrayList<>());
            minecraft.world = world;
            Module.mc = minecraft;
            Client.getInstance().moduleManager = new ModuleManager();
            module = new TestModule();
        }

        void start() {
            module.resetModuleState();
            module.enabled = true;
            module.onEnable();
            module.clicks = module.closed = 0;
            module.now = 0L;
            player.inventory.clear();
            player.inventory.setItemStack(ItemStack.EMPTY);
            player.ticksExisted = 100;
            chest = ChestContainer.createGeneric9X3(7, player.inventory, new Inventory(27));
            player.openContainer = chest;
            minecraft.currentScreen = new ChestScreen(chest, player.inventory, new StringTextComponent("Chest"));
            Client.getInstance().moduleManager.getModuleMap().clear();
            Client.getInstance().moduleManager.getModuleMap().put(ChestStealer.class, module);
        }

        void tick(long now) {
            module.now = now;
            player.ticksExisted++;
            module.onTick(new EventUpdate());
        }
    }

    private static final class TestModule extends ChestStealer {
        long now;
        int clicks;
        int closed;
        @Override public boolean isEnabled() { return enabled; }
        @Override protected long clockMillis() { return now; }
        @Override protected void click(ChestContainer container, Move move) {
            clicks++;
            container.slotClick(move.slot(), move.button(), move.type(), mc.player);
        }
        @Override protected void closeContainer() {
            closed++;
            mc.player.openContainer = mc.player.container;
            mc.currentScreen = null;
        }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
    }

    private static void flag(Module module, String name, boolean value) {
        ((BooleanSetting) module.getSettingMap().get(name)).setCurrentValue(value);
    }

    private static void number(Module module, String name, float value) {
        ((NumberSetting<?>) module.getSettingMap().get(name)).setCurrentValue(value);
    }

    private static void set(Class<?> owner, Object object, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.util.text.StringTextComponent;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Production inventory clicks, cursor restoration and fake-window lifecycle using real containers. */
public final class InvManagerCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
        Fixture f = new Fixture();
        completeActionsAndFakeWindow(f);
        dropTransactionResult(f);
        autoArmorPacket(f);
        moduleAndContainerOwnership(f);
        refillsAndOffhand(f);
        armourAndInterruptedTransfer(f);
        settingsCompatibility(f);
        System.out.println("InvManagerCheck: " + checks + " assertions passed");
    }

    private static void completeActionsAndFakeWindow(Fixture f) {
        f.start();
        f.manager.setSetting("Mode", "FakeInv");
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.DIAMOND_SWORD));
        f.player.inventory.setInventorySlotContents(10, new ItemStack(Items.STONE, 64));
        f.tick();
        check(f.player.inventory.getStackInSlot(0).getItem() == Items.DIAMOND_SWORD
                && f.player.inventory.getStackInSlot(1).isEmpty(), "one update performs only its first freshly planned action");
        check(f.connection.packets.size() == 1 && f.connection.packets.get(0) instanceof CClickWindowPacket,
                "modern FakeInv performs the click without the legacy open-inventory status");
        check(f.connection.network.flushes == 0 && !InvManager.fakeInventoryOpen,
                "no legacy fake session is retained on modern protocols");
        f.manager.onTick(new EventUpdate());
        check(f.connection.clicks == 1, "duplicate same-tick callbacks cannot repeat inventory actions");
        f.tick();
        check(f.player.inventory.getStackInSlot(1).getItem() == Items.STONE && f.connection.clicks == 2,
                "next update replans from the changed source slots");
        f.tick();
        check(f.connection.clicks == 2 && !InvManager.fakeInventoryOpen && f.player.inventory.getItemStack().isEmpty(),
                "finished layout stays idle with no fake window or cursor item");
        f.manager.onDisable();
        check(f.connection.packets.size() == 2, "disable does not submit extra fake open/close status packets");
    }

    private static void dropTransactionResult(Fixture f) {
        f.start();
        f.manager.setSetting("Sort", "None");
        f.manager.setSetting("Clean Type", "All");
        flag(f.manager, "Cleaner", true);
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STICK));
        f.tick();
        check(f.player.inventory.getStackInSlot(9).isEmpty(), "Cleaner predicts the throw locally");
        check(f.connection.packets.size() == 1 && f.connection.packets.get(0) instanceof CClickWindowPacket,
                "Cleaner emits one click transaction");
        CClickWindowPacket packet = (CClickWindowPacket) f.connection.packets.get(0);
        check(packet.getClickType() == net.minecraft.inventory.container.ClickType.THROW
                        && packet.getClickedItem().isEmpty(),
                "THROW sends the EMPTY result returned by Container.slotClick");
    }

    private static void autoArmorPacket(Fixture f) {
        f.start();
        f.manager.setSetting("Sort", "None");
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.DIAMOND_HELMET));
        AutoArmor autoArmor = new AutoArmor();
        autoArmor.enabled = true;
        autoArmor.onEnable();
        number(autoArmor, "Delay", 0F);
        autoArmor.setSetting("Mode", "FakeInv");
        Client.getInstance().moduleManager.getModuleMap().put(AutoArmor.class, autoArmor);

        autoArmor.method16615(new EventUpdate());
        check(f.player.inventory.getStackInSlot(39).getItem() == Items.DIAMOND_HELMET
                        && f.player.inventory.getItemStack().isEmpty(),
                "AutoArmor equips the candidate with an empty cursor");
        check(f.connection.packets.size() == 1 && f.connection.packets.get(0) instanceof CClickWindowPacket,
                "modern AutoArmor FakeInv sends no unsupported open-inventory status");
        CClickWindowPacket click = (CClickWindowPacket) f.connection.packets.get(0);
        check(click.getClickType() == net.minecraft.inventory.container.ClickType.QUICK_MOVE
                        && click.getClickedItem().getItem() == Items.DIAMOND_HELMET,
                "AutoArmor sends the QUICK_MOVE result stack computed by the container");
    }

    private static void moduleAndContainerOwnership(Fixture f) throws Exception {
        f.start();
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.DIAMOND_SWORD));
        AutoArmor.field23798 = true;
        f.tick();
        check(f.connection.clicks == 0, "AutoArmor active transaction has priority");
        AutoArmor.field23798 = false;
        f.player.inventory.setItemStack(new ItemStack(Items.STICK));
        f.tick();
        check(f.connection.clicks == 0, "occupied cursor blocks every manager action");
        f.player.inventory.setItemStack(ItemStack.EMPTY);
        f.player.openContainer = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        f.tick();
        check(f.connection.clicks == 0 && f.connection.packets.isEmpty(), "foreign container blocks player-window clicks and closes");
        set(InvManager.class, f.manager, "fakingInventory", true);
        set(InvManager.class, f.manager, "fakeOwner", f.player);
        set(InvManager.class, f.manager, "fakeWindowId", 0);
        InvManager.fakeInventoryOpen = true;
        f.manager.onDisable();
        check(f.connection.packets.isEmpty() && !InvManager.fakeInventoryOpen, "disable clears ownership without closing an intervening chest");
        f.player.openContainer = f.player.container;
        f.manager.setSetting("Mode", "OpenInv");
        f.tick();
        check(f.connection.clicks == 0, "OpenInv mode waits for the actual inventory page");
        f.manager.setSetting("Mode", "Basic");
        f.player.abilities.isCreativeMode = true;
        f.tick();
        check(f.connection.clicks == 0, "creative inventory is not managed as a survival container");
        f.player.abilities.isCreativeMode = false;
        f.manager.onWorldChange(new EventLoadWorld());
        check(f.manager.method16435().isEmpty() && !InvManager.fakeInventoryOpen, "world reset releases fake and junk state");

        f.start();
        AutoTotem autoTotem = new AutoTotem();
        autoTotem.enabled = true;
        Client.getInstance().moduleManager.getModuleMap().put(AutoTotem.class, autoTotem);
        f.manager.setSetting("Offhand", "Shield");
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.TOTEM_OF_UNDYING));
        f.player.inventory.setInventorySlotContents(10, new ItemStack(Items.SHIELD));
        f.tick();
        check(f.connection.clicks == 0, "pending life-saving AutoTotem action blocks even hotbar sorting");
        f.player.inventory.setInventorySlotContents(40, new ItemStack(Items.TOTEM_OF_UNDYING));
        f.tick();
        check(f.player.inventory.getStackInSlot(40).getItem() == Items.TOTEM_OF_UNDYING, "AutoTotem owns the offhand while enabled");
    }

    private static void refillsAndOffhand(Fixture f) {
        f.start();
        f.manager.setSetting("Sort", "None");
        flag(f.manager, "Refill", true);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.STONE, 2));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STONE, 64));
        f.tick();
        check(f.player.inventory.getStackInSlot(0).getCount() == 64 && f.player.inventory.getStackInSlot(9).getCount() == 2
                && f.player.inventory.getItemStack().isEmpty(), "refill merges exactly into the intended hotbar stack and returns its remainder");
        check(f.connection.clicks == 3, "partial merge completes one bounded cursor transaction");
        f.start();
        f.manager.setSetting("Sort", "None");
        flag(f.manager, "Refill", true);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.STONE, 2));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STONE, 64).setDisplayName(new StringTextComponent("Other blocks")));
        f.tick();
        check(f.connection.clicks == 0 && f.player.inventory.getStackInSlot(0).getCount() == 2, "refill never merges incompatible item NBT");
        f.start();
        f.manager.setSetting("Sort", "None");
        flag(f.manager, "Refill", true);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.STONE, 2));
        f.tick();
        f.player.inventory.setInventorySlotContents(0, ItemStack.EMPTY);
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STONE, 64));
        f.tick();
        check(f.player.inventory.getStackInSlot(0).getCount() == 64, "consumed final hotbar stack is refilled from remembered item identity");
        f.start();
        f.manager.setSetting("Sort", "None");
        f.manager.setSetting("Offhand", "Shield");
        for (int i = 0; i < 36; i++) f.player.inventory.setInventorySlotContents(i, new ItemStack(Items.STONE, 64));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.SHIELD));
        f.player.inventory.setInventorySlotContents(40, new ItemStack(Items.TOTEM_OF_UNDYING));
        f.tick();
        check(f.player.inventory.getStackInSlot(40).getItem() == Items.SHIELD
                && f.player.inventory.getStackInSlot(9).getItem() == Items.TOTEM_OF_UNDYING && f.player.inventory.getItemStack().isEmpty(),
                "offhand swap preserves the previous item even with a full inventory");
        check(((CClickWindowPacket) f.connection.packets.get(0)).getUsedButton() == 40, "offhand uses the native MCP swap button");
    }

    private static void armourAndInterruptedTransfer(Fixture f) {
        f.start();
        f.manager.setSetting("Sort", "None");
        flag(f.manager, "Auto Armor", true);
        f.player.inventory.setInventorySlotContents(39, new ItemStack(Items.IRON_HELMET));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.DIAMOND_HELMET));
        AutoArmor autoArmor = new AutoArmor();
        autoArmor.enabled = true;
        Client.getInstance().moduleManager.getModuleMap().put(AutoArmor.class, autoArmor);
        f.tick();
        check(f.connection.clicks == 0, "separate AutoArmor module retains equipment ownership even while waiting for its delay");
        autoArmor.enabled = false;
        f.tick();
        check(f.player.inventory.getStackInSlot(39).getItem() == Items.DIAMOND_HELMET
                && f.player.inventory.getStackInSlot(9).getItem() == Items.IRON_HELMET && f.player.inventory.getItemStack().isEmpty(),
                "standalone armour upgrade preserves the previous worn piece and finishes with an empty cursor");
        f.start();
        f.manager.setSetting("Mode", "FakeInv");
        f.manager.setSetting("Sort", "None");
        flag(f.manager, "Refill", true);
        f.player.inventory.setInventorySlotContents(0, new ItemStack(Items.STONE, 2));
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.STONE, 64));
        f.connection.failClick = 2;
        boolean failed = false;
        try { f.tick(); } catch (RuntimeException expected) { failed = true; }
        check(failed && f.player.inventory.getItemStack().isEmpty()
                && f.player.inventory.getStackInSlot(0).getCount() + f.player.inventory.getStackInSlot(9).getCount() == 66,
                "interrupted merge returns the cursor remainder without losing local item count");
        check(!InvManager.fakeInventoryOpen && f.connection.packets.get(f.connection.packets.size() - 1) instanceof CClickWindowPacket,
                "modern fake inventory submits no legacy close status after an interrupted transfer");
    }

    private static void settingsCompatibility(Fixture f) {
        f.start();
        number(f.manager, "Sword Slot", 4F);
        check(f.manager.resolveHotbarSlot(new ItemStack(Items.DIAMOND_SWORD)) == 3, "float-backed slot settings round to a valid zero-based hotkey");
        InventoryPolicy.Options first = f.manager.getPolicyOptions();
        first.ignoreJunk = false;
        first.hotbarSlots.clear();
        check(f.manager.getPolicyOptions().ignoreJunk && f.manager.preferredHotbarSlot(new ItemStack(Items.DIAMOND_SWORD)) == 3,
                "ChestStealer may override its independent policy options without changing manager configuration");
        flag(f.manager, "Archery", true);
        flag(f.manager, "Food", true);
        f.manager.setSetting("Tools", "Keep");
        InventoryPolicy.Options legacy = f.manager.getPolicyOptions();
        check(!legacy.keepArchery && !legacy.keepFood && legacy.tools == InventoryPolicy.Tools.KEEP,
                "legacy Archery/Food booleans and Tools mode retain their original meanings");
        f.manager.setSetting("Sort", "None");
        check(f.manager.preferredHotbarSlot(new ItemStack(Items.DIAMOND_SWORD)) < 0, "legacy Sort=None disables the shared boost layout");
        RecordingNetwork network = f.connection.network;
        f.connection.network = null;
        check(!f.manager.getPolicyOptions().legacyCombat, "connection initialization falls back to native 1.16.4 scoring");
        f.connection.network = network;
        flag(f.manager, "Fake Items", true);
        Client.getInstance().slotChangeTracker = null;
        f.manager.setSetting("Sort", "Hotbar");
        f.player.inventory.setInventorySlotContents(9, new ItemStack(Items.DIAMOND_SWORD));
        f.tick();
        check(f.player.inventory.getStackInSlot(3).getItem() == Items.DIAMOND_SWORD,
                "Fake Items allows a real action with an uninitialized slot-change tracker");
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final RecordingConnection connection;
        InvManager manager;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            connection = (RecordingConnection) unsafe.allocateInstance(RecordingConnection.class);
            connection.packets = new ArrayList<>();
            connection.network = new RecordingNetwork();
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.player = player;
            minecraft.world = (ClientWorld) unsafe.allocateInstance(ClientWorld.class);
            minecraft.playerController = (PlayerController) unsafe.allocateInstance(PlayerController.class);
            Module.mc = minecraft;
            Client.getInstance().moduleManager = new ModuleManager();
        }

        void start() {
            AutoArmor.field23798 = false;
            player.inventory.clear();
            player.inventory.setItemStack(ItemStack.EMPTY);
            player.abilities.isCreativeMode = false;
            player.active = false;
            player.openContainer = player.container;
            player.ticksExisted = 100;
            minecraft.currentScreen = null;
            connection.packets.clear();
            connection.clicks = connection.failClick = connection.network.flushes = 0;
            Client.getInstance().moduleManager.getModuleMap().clear();
            manager = new InvManager();
            manager.enabled = true;
            manager.onEnable();
            number(manager, "Delay", 0F);
            flag(manager, "Cleaner", false);
            flag(manager, "Auto Armor", false);
            Client.getInstance().moduleManager.getModuleMap().put(InvManager.class, manager);
        }

        void tick() {
            player.ticksExisted++;
            manager.onTick(new EventUpdate());
        }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        boolean active;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isHandActive() { return active; }
        @Override public ItemEntity dropItem(ItemStack stack, boolean flag) { return null; }
    }

    private static final class RecordingNetwork extends NetworkManager {
        int flushes;
        RecordingNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public void flushQueuedWindowClicksNow() { flushes++; }
    }

    private static final class RecordingConnection extends ClientPlayNetHandler {
        List<IPacket<?>> packets;
        RecordingNetwork network;
        int clicks;
        int failClick;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public NetworkManager getNetworkManager() { return network; }
        @Override public void sendPacket(IPacket<?> packet) {
            packets.add(packet);
            if (packet instanceof CClickWindowPacket && ++clicks == failClick) throw new IllegalStateException("recording submission failure");
        }
    }

    private static void flag(Module module, String name, boolean value) { ((BooleanSetting) module.getSettingMap().get(name)).setCurrentValue(value); }
    private static void number(Module module, String name, float value) { ((NumberSetting<?>) module.getSettingMap().get(name)).setCurrentValue(value); }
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

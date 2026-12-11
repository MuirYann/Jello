package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.action.EventMouseHover;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.game.player.tracker.PlayerStateTracker;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.Enchantments;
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
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Production tool selection and real slot swaps, including the no-hotbar-ToolItem guard. */
public final class AutoToolsCheck {
    private static int checks;

    public static void main(String[] args) {
        int exit = 0;
        try {
            net.minecraft.util.SharedConstants.useDatafixers = false;
            check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
            Fixture f = new Fixture();
            noHotbarTools(f);
            toolCandidates(f);
            inventoryModes(f);
            restorationOwnership(f);
            System.out.println("AutoToolsCheck: " + checks + " assertions passed");
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void noHotbarTools(Fixture f) throws Exception {
        for (String mode : List.of("Basic", "OpenInv", "FakeInv")) {
            for (ProtocolVersion version : new ProtocolVersion[]{ProtocolVersion.v1_8, ProtocolVersion.v1_16_4}) {
                f.start();
                f.module.setSetting("Inv Mode", mode);
                f.connection.network.target = version;
                f.player.inventory.currentItem = 4;
                f.controller.setCurrentPlayerItem(4);
                f.put(0, Items.DIAMOND_SWORD);
                f.put(1, Items.SHEARS);
                f.put(2, Items.BOW);
                f.put(3, Items.STONE);
                f.put(4, Items.STICK);
                f.put(9, Items.DIAMOND_PICKAXE);
                f.minecraft.currentScreen = "OpenInv".equals(mode) ? new InventoryScreen(f.player) : null;
                f.module.selectBestTool(BlockPos.ZERO);
                f.module.onKeyPress(new EventKeyPress(0, false, BlockPos.ZERO));
                f.settings.keyBindAttack.pressed = true;
                f.module.onTick(new EventUpdate());
                f.module.onMouseHover(new EventMouseHover(0));
                f.module.onDisable();
                check(f.player.inventory.currentItem == 4 && f.module.previousSlot == -1, mode + ": no ToolItem in hotbar leaves selection and ownership untouched");
                check(f.connection.packets.isEmpty() && f.controller.syncs == 0 && f.connection.network.flushes == 0,
                        mode + "/" + version + ": all event/direct/cleanup paths produce zero packet, click or sync");
                check(f.player.inventory.getStackInSlot(9).getItem() == Items.DIAMOND_PICKAXE
                        && f.player.inventory.getStackInSlot(4).getItem() == Items.STICK, "main-inventory tool is never borrowed without a hotbar tool");
            }
        }
        f.start();
        f.player.inventory.currentItem = 7;
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 7 && f.connection.packets.isEmpty(), "entirely empty hotbar remains inert");
    }

    private static void toolCandidates(Fixture f) throws Exception {
        f.start();
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(1, Items.DIAMOND_PICKAXE);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 1 && f.module.previousSlot == 0
                && f.connection.packets.size() == 1 && f.connection.packets.get(0) instanceof CHeldItemChangePacket,
                "existing hotbar tools still select and synchronize the better pickaxe");
        f.module.onMouseHover(new EventMouseHover(0));
        check(f.player.inventory.currentItem == 0 && f.module.previousSlot == -1 && f.controller.syncs == 2,
                "release restores the previous user selection");
        f.start();
        f.put(0, Items.WOODEN_AXE);
        f.put(1, Items.STICK);
        f.player.inventory.getStackInSlot(1).addEnchantment(Enchantments.EFFICIENCY, 5);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 0 && f.connection.packets.isEmpty(), "unharvestable held tool cannot lose to empty slots or ordinary items");
        f.start();
        f.world.state = Blocks.COBWEB.getDefaultState();
        f.put(0, Items.WOODEN_AXE);
        f.put(1, Items.DIAMOND_SWORD);
        f.put(2, Items.SHEARS);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 0 && f.connection.packets.isEmpty(), "faster swords and shears remain outside the ToolItem candidates");
        f.start();
        f.put(0, Items.STONE_PICKAXE);
        f.put(1, Items.DIAMOND_PICKAXE);
        ItemStack worn = f.player.inventory.getStackInSlot(1);
        worn.setDamage(worn.getMaxDamage() - 1);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 0 && f.connection.packets.isEmpty(), "one-use-left tools are not selected");
        f.start();
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(1, Items.DIAMOND_PICKAXE);
        f.player.inventory.getStackInSlot(0).addEnchantment(Enchantments.EFFICIENCY, 5);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.player.inventory.currentItem == 0, "efficiency score and stable current-slot tie behavior are retained");
    }

    private static void inventoryModes(Fixture f) throws Exception {
        for (String mode : List.of("Basic", "OpenInv", "FakeInv")) {
            for (ProtocolVersion version : new ProtocolVersion[]{ProtocolVersion.v1_8, ProtocolVersion.v1_16_4}) {
                f.start();
                f.module.setSetting("Inv Mode", mode);
                f.connection.network.target = version;
                f.put(0, Items.WOODEN_PICKAXE);
                f.put(9, Items.DIAMOND_PICKAXE);
                if ("OpenInv".equals(mode)) f.minecraft.currentScreen = new InventoryScreen(f.player);
                f.module.selectBestTool(BlockPos.ZERO);
                check(f.player.inventory.getStackInSlot(0).getItem() == Items.DIAMOND_PICKAXE
                        && f.player.inventory.getStackInSlot(9).getItem() == Items.WOODEN_PICKAXE,
                        mode + ": permitted inventory tool upgrade uses a native anchored swap");
                List<IPacket<?>> packets = f.connection.packets;
                CClickWindowPacket swap = (CClickWindowPacket) packets.stream().filter(packet -> packet instanceof CClickWindowPacket).findFirst().orElseThrow();
                check(swap.getWindowId() == 0 && swap.getSlotId() == 9 && swap.getUsedButton() == 0
                        && swap.getClickType() == ClickType.SWAP, "swap retains native player-window, container-slot and hotbar-button mapping");
                boolean legacyFake = "FakeInv".equals(mode) && version.olderThanOrEqualTo(ProtocolVersion.v1_11_1);
                check(legacyFake ? packets.size() == 3 && packets.get(0) instanceof CClientStatusPacket
                        && packets.get(2) instanceof CCloseWindowPacket && f.connection.network.flushes == 1
                        : packets.size() == 1 && f.connection.network.flushes == 0, "FakeInv open/flush/close is limited to supported protocols");
                f.player.inventory.getStackInSlot(0).setDamage(7);
                f.module.onMouseHover(new EventMouseHover(0));
                check(f.player.inventory.getStackInSlot(0).getItem() == Items.WOODEN_PICKAXE
                        && f.player.inventory.getStackInSlot(9).getItem() == Items.DIAMOND_PICKAXE
                        && f.player.inventory.getStackInSlot(9).getDamage() == 7, "tool wear does not prevent restoring the exact anchored inventory swap");
            }
        }
        f.start();
        f.module.setSetting("Inv Mode", "OpenInv");
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(9, Items.DIAMOND_PICKAXE);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.connection.packets.isEmpty(), "OpenInv does not borrow a backpack tool while the inventory page is closed");
        f.start();
        set(PlayerStateTracker.class, Client.getInstance().playerTracker, "mode", 1);
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(9, Items.DIAMOND_PICKAXE);
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.connection.packets.isEmpty(), "inventory click cooldown remains enforced");
    }

    private static void restorationOwnership(Fixture f) throws Exception {
        f.start();
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(1, Items.DIAMOND_PICKAXE);
        f.module.selectBestTool(BlockPos.ZERO);
        f.player.inventory.currentItem = 4;
        f.module.onTick(new EventUpdate());
        check(f.player.inventory.currentItem == 4 && f.module.previousSlot == -1, "manual slot selection owns restoration after an automatic switch");
        f.start();
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(1, Items.DIAMOND_PICKAXE);
        f.module.selectBestTool(BlockPos.ZERO);
        f.player.inventory.setInventorySlotContents(0, ItemStack.EMPTY);
        f.player.inventory.setInventorySlotContents(1, ItemStack.EMPTY);
        f.connection.packets.clear();
        int syncs = f.controller.syncs;
        f.module.onMouseHover(new EventMouseHover(0));
        f.module.onDisable();
        check(f.player.inventory.currentItem == 1 && f.connection.packets.isEmpty()
                && f.controller.syncs == syncs && f.module.previousSlot == -1, "losing the final ToolItem drops ownership with zero cleanup slot writes or packets");
        f.start();
        f.put(0, Items.WOODEN_PICKAXE);
        f.put(9, Items.DIAMOND_PICKAXE);
        f.player.openContainer = ChestContainer.createGeneric9X3(7, f.player.inventory, new Inventory(27));
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.connection.packets.isEmpty(), "foreign containers block all tool movement");
        f.player.openContainer = f.player.container;
        f.player.inventory.setItemStack(new ItemStack(Items.STICK));
        f.module.selectBestTool(BlockPos.ZERO);
        check(f.connection.packets.isEmpty(), "occupied cursor blocks the anchored swap");
        f.module.onWorldChange(new EventLoadWorld());
        check(f.module.previousSlot == -1, "world transition clears selection ownership");
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final TestWorld world;
        final GameSettings settings;
        final RecordingConnection connection;
        final RecordingController controller;
        AutoTools module;

        Fixture() throws Exception {
            minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            player = (TestPlayer) unsafe().allocateInstance(TestPlayer.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            minecraft.player = player;
            world = (TestWorld) unsafe().allocateInstance(TestWorld.class);
            minecraft.world = world;
            player.world = world;
            settings = (GameSettings) unsafe().allocateInstance(GameSettings.class);
            set(GameSettings.class, settings, "keyBindAttack", new KeyBinding("check.attack", 32, "key.categories.gameplay"));
            set(Minecraft.class, minecraft, "gameSettings", settings);
            connection = (RecordingConnection) unsafe().allocateInstance(RecordingConnection.class);
            connection.packets = new ArrayList<>();
            connection.network = new RecordingNetwork();
            set(ClientPlayerEntity.class, player, "connection", connection);
            controller = (RecordingController) unsafe().allocateInstance(RecordingController.class);
            set(PlayerController.class, controller, "mc", minecraft);
            set(PlayerController.class, controller, "connection", connection);
            minecraft.playerController = controller;
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().playerTracker = new PlayerStateTracker();
        }

        void start() throws Exception {
            player.inventory.clear();
            player.inventory.setItemStack(ItemStack.EMPTY);
            player.inventory.currentItem = 0;
            player.openContainer = player.container;
            controller.setCurrentPlayerItem(0);
            controller.syncs = 0;
            connection.packets.clear();
            connection.network.flushes = 0;
            connection.network.target = ProtocolVersion.v1_16_4;
            minecraft.currentScreen = null;
            minecraft.objectMouseOver = new BlockRayTraceResult(Vector3d.ZERO, Direction.UP, BlockPos.ZERO, false);
            world.state = Blocks.STONE.getDefaultState();
            settings.keyBindAttack.pressed = false;
            set(PlayerStateTracker.class, Client.getInstance().playerTracker, "mode", 10);
            module = new AutoTools();
            module.enabled = true;
        }
        void put(int slot, net.minecraft.item.Item item) { player.inventory.setInventorySlotContents(slot, new ItemStack(item)); }
    }

    private static final class TestWorld extends ClientWorld {
        BlockState state;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0); }
        @Override public BlockState getBlockState(BlockPos pos) { return state; }
    }
    private static final class TestPlayer extends ClientPlayerEntity {
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isHandActive() { return false; }
    }
    private static final class RecordingController extends PlayerController {
        int syncs;
        private RecordingController() { super(null, null); }
        @Override public void syncCurrentPlayItem() { syncs++; super.syncCurrentPlayItem(); }
    }
    private static final class RecordingNetwork extends NetworkManager {
        int flushes;
        ProtocolVersion target = ProtocolVersion.v1_16_4;
        RecordingNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public ProtocolVersion getTargetProtocolVersion() { return target; }
        @Override public void flushQueuedWindowClicksNow() { flushes++; }
    }
    private static final class RecordingConnection extends ClientPlayNetHandler {
        List<IPacket<?>> packets;
        RecordingNetwork network;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public NetworkManager getNetworkManager() { return network; }
        @Override public void sendPacket(IPacket<?> packet) { packets.add(packet); }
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

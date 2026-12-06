package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.util.text.StringTextComponent;
import sun.misc.Unsafe;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Replays production inventory-click packets against a second, independent PlayerContainer.
 * Uses actual packet serialization and container clicks, without a socket, Minecraft startup or OpenGL.
 * The replay boundary models ServerPlayNetHandler's window/canCraft/result checks; it does not
 * instantiate that handler or claim to exercise Via translation or real server networking.
 */
public final class InventoryClickReplayCheck {
    private static int checks;
    private static int scenarios;
    private static int replayedPackets;
    private static final EnumSet<ClickType> FIXED_MODES = EnumSet.noneOf(ClickType.class);
    private static final EnumSet<ClickType> NORMAL_MODES = EnumSet.noneOf(ClickType.class);

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
        Fixture fixture = new Fixture();
        for (boolean fixed : new boolean[]{false, true}) {
            throwSingleAndWholeStack(fixture, fixed);
            rightClickPickup(fixture, fixed);
            hotbarAndOffhandSwap(fixture, fixed);
            quickMoveWithoutSpace(fixture, fixed);
            quickMoveArmor(fixture, fixed);
            quickMovePartialMerge(fixture, fixed);
            pickupPartialMerge(fixture, fixed);
            replaceHelmetWithFullInventory(fixture, fixed);
            pickupAllRespectsTags(fixture, fixed);
            quickCraftSplit(fixture, fixed);
            creativeClone(fixture, fixed);
            legacyWrongPacketLocksLaterArmor(fixture, fixed);
        }
        check(FIXED_MODES.equals(EnumSet.allOf(ClickType.class)), "fixed=true covers every click mode");
        check(NORMAL_MODES.equals(EnumSet.allOf(ClickType.class)), "fixed=false covers every click mode");
        System.out.println("InventoryClickReplayCheck: " + checks + " assertions passed; "
                + scenarios + " scenarios, " + replayedPackets
                + " wire-roundtripped click replays; all 7 modes with fixed=false/true");
    }

    private static void throwSingleAndWholeStack(Fixture f, boolean fixed) {
        f.start(fixed, "THROW one and whole stack");
        f.slot(9, new ItemStack(Items.DIRT, 7));
        CClickWindowPacket single = f.click(9, 0, ClickType.THROW);
        check(single.getClickedItem().isEmpty(), f.label + ": single-item THROW result is EMPTY");
        f.expectSlot(9, Items.DIRT, 6);
        check(f.server.drops.size() == 1 && f.server.drops.get(0).getCount() == 1,
                f.label + ": exactly one item drops");
        CClickWindowPacket whole = f.click(9, 1, ClickType.THROW);
        check(whole.getClickedItem().isEmpty(), f.label + ": whole-stack THROW result is EMPTY");
        f.expectEmpty(9);
        check(f.server.drops.size() == 2 && f.server.drops.get(1).getCount() == 6,
                f.label + ": the remaining whole stack drops");
        f.click(9, 1, ClickType.THROW);
        check(f.server.drops.size() == 2, f.label + ": throwing an empty slot is an accepted no-op");
    }

    private static void rightClickPickup(Fixture f, boolean fixed) {
        f.start(fixed, "right-click PICKUP and one-item placement");
        ItemStack named = named(Items.STONE, 5, "Same tagged stones");
        f.slot(9, named);
        CClickWindowPacket pickup = f.click(9, 1, ClickType.PICKUP);
        equal(pickup.getClickedItem(), named, f.label + ": PICKUP returns the pre-click slot, not the cursor");
        f.expectSlot(9, Items.STONE, 2);
        f.expectCursor(Items.STONE, 3);
        f.click(10, 1, ClickType.PICKUP);
        f.expectSlot(10, Items.STONE, 1);
        f.expectCursor(Items.STONE, 2);
        f.click(9, 1, ClickType.PICKUP);
        f.expectSlot(9, Items.STONE, 3);
        f.expectCursor(Items.STONE, 1);
        f.click(9, 0, ClickType.PICKUP);
        f.expectSlot(9, Items.STONE, 4);
        f.expectEmptyCursor();
        check(ItemStack.areItemStackTagsEqual(f.client.container.getSlot(10).getStack(), named),
                f.label + ": right-click placement preserves NBT across the wire");
    }

    private static void hotbarAndOffhandSwap(Fixture f, boolean fixed) {
        f.start(fixed, "hotbar and offhand SWAP");
        f.slot(9, named(Items.DIAMOND_SWORD, 1, "Sword"));
        f.slot(36, new ItemStack(Items.STONE, 64));
        check(f.click(9, 0, ClickType.SWAP).getClickedItem().isEmpty(),
                f.label + ": hotbar SWAP result is EMPTY");
        f.expectSlot(36, Items.DIAMOND_SWORD, 1);
        f.expectSlot(9, Items.STONE, 64);
        f.slot(10, new ItemStack(Items.TOTEM_OF_UNDYING));
        f.slot(45, named(Items.SHIELD, 1, "Previous offhand"));
        check(f.click(10, 40, ClickType.SWAP).getClickedItem().isEmpty(),
                f.label + ": offhand SWAP uses button 40 and returns EMPTY");
        f.expectSlot(45, Items.TOTEM_OF_UNDYING, 1);
        f.expectSlot(10, Items.SHIELD, 1);
        f.expectEmptyCursor();
    }

    private static void quickMoveWithoutSpace(Fixture f, boolean fixed) {
        f.start(fixed, "QUICK_MOVE full destination");
        for (int slot = 9; slot < 45; slot++) f.slot(slot, new ItemStack(Items.STONE, 64));
        check(f.click(9, 0, ClickType.QUICK_MOVE).getClickedItem().isEmpty(),
                f.label + ": nonempty source returns EMPTY when no destination can accept it");
        f.expectSlot(9, Items.STONE, 64);
        for (int slot = 36; slot < 45; slot++) f.expectSlot(slot, Items.STONE, 64);

        f.slot(5, new ItemStack(Items.IRON_HELMET));
        f.slot(9, new ItemStack(Items.DIAMOND_HELMET));
        check(f.click(9, 0, ClickType.QUICK_MOVE).getClickedItem().isEmpty(),
                f.label + ": occupied armor and full hotbar also produce an accepted EMPTY result");
        f.expectSlot(5, Items.IRON_HELMET, 1);
        f.expectSlot(9, Items.DIAMOND_HELMET, 1);
        f.expectEmptyCursor();
    }

    private static void quickMoveArmor(Fixture f, boolean fixed) {
        f.start(fixed, "QUICK_MOVE into empty armor slots");
        ItemStack helmet = named(Items.DIAMOND_HELMET, 1, "Helmet from main inventory");
        f.slot(9, helmet);
        check(f.click(9, 0, ClickType.QUICK_MOVE).getClickedItem().isEmpty(),
                f.label + ": fully shifted armor uses this container's actual EMPTY return");
        equal(f.client.container.getSlot(5).getStack(), helmet,
                f.label + ": successful shift-equip preserves the helmet and its NBT");
        f.expectSlot(5, Items.DIAMOND_HELMET, 1);
        f.expectEmpty(9);
        f.slot(36, new ItemStack(Items.DIAMOND_LEGGINGS));
        f.click(36, 0, ClickType.QUICK_MOVE);
        f.expectSlot(7, Items.DIAMOND_LEGGINGS, 1);
        f.expectEmpty(36);
        f.expectEmptyCursor();
    }

    private static void quickMovePartialMerge(Fixture f, boolean fixed) {
        f.start(fixed, "QUICK_MOVE partial stack merge");
        f.slot(9, new ItemStack(Items.STONE, 20));
        f.slot(36, new ItemStack(Items.STONE, 50));
        for (int slot = 37; slot < 45; slot++) f.slot(slot, new ItemStack(Items.DIRT, 64));
        CClickWindowPacket packet = f.click(9, 0, ClickType.QUICK_MOVE);
        check(packet.getClickedItem().getItem() == Items.STONE && packet.getClickedItem().getCount() == 20,
                f.label + ": packet contains the original stack rather than its six-item remainder");
        f.expectSlot(9, Items.STONE, 6);
        f.expectSlot(36, Items.STONE, 64);
        f.expectEmptyCursor();
    }

    private static void pickupPartialMerge(Fixture f, boolean fixed) {
        f.start(fixed, "three-click partial PICKUP merge");
        f.slot(9, named(Items.STONE, 64, "Merge me"));
        f.slot(36, named(Items.STONE, 50, "Merge me"));
        f.click(9, 0, ClickType.PICKUP);
        f.click(36, 0, ClickType.PICKUP);
        f.expectSlot(36, Items.STONE, 64);
        f.expectCursor(Items.STONE, 50);
        check(f.click(9, 0, ClickType.PICKUP).getClickedItem().isEmpty(),
                f.label + ": returning the remainder into an empty source returns EMPTY");
        f.expectSlot(9, Items.STONE, 50);
        f.expectEmptyCursor();
    }

    private static void replaceHelmetWithFullInventory(Fixture f, boolean fixed) {
        f.start(fixed, "three-click helmet replacement with a full inventory");
        for (int slot = 9; slot < 45; slot++) f.slot(slot, new ItemStack(Items.STONE, 64));
        ItemStack current = named(Items.IRON_HELMET, 1, "Previous helmet");
        current.setDamage(37);
        ItemStack upgrade = named(Items.DIAMOND_HELMET, 1, "Replacement helmet");
        f.slot(5, current);
        f.slot(9, upgrade);
        equal(f.click(9, 0, ClickType.PICKUP).getClickedItem(), upgrade,
                f.label + ": first packet contains the replacement helmet");
        equal(f.click(5, 0, ClickType.PICKUP).getClickedItem(), current,
                f.label + ": armor click returns the old helmet, including its damage and NBT");
        check(f.click(9, 0, ClickType.PICKUP).getClickedItem().isEmpty(),
                f.label + ": third packet returns EMPTY while restoring the old helmet");
        equal(f.client.container.getSlot(5).getStack(), upgrade, f.label + ": replacement is equipped");
        equal(f.client.container.getSlot(9).getStack(), current, f.label + ": previous helmet is preserved");
        f.expectEmptyCursor();
    }

    private static void pickupAllRespectsTags(Fixture f, boolean fixed) {
        f.start(fixed, "PICKUP_ALL ignores incompatible NBT");
        f.cursor(new ItemStack(Items.STONE, 8));
        f.slot(9, new ItemStack(Items.STONE, 20));
        f.slot(10, new ItemStack(Items.STONE, 64));
        ItemStack other = named(Items.STONE, 4, "Do not merge");
        f.slot(11, other);
        check(f.click(12, 0, ClickType.PICKUP_ALL).getClickedItem().isEmpty(),
                f.label + ": PICKUP_ALL result is EMPTY while the cursor grows");
        f.expectCursor(Items.STONE, 64);
        f.expectEmpty(9);
        f.expectSlot(10, Items.STONE, 28);
        equal(f.client.container.getSlot(11).getStack(), other, f.label + ": named stack remains untouched");
    }

    private static void quickCraftSplit(Fixture f, boolean fixed) {
        f.start(fixed, "QUICK_CRAFT native drag sequence");
        f.cursor(new ItemStack(Items.STONE, 6));
        f.click(-999, 0, ClickType.QUICK_CRAFT);
        f.click(10, 1, ClickType.QUICK_CRAFT);
        f.click(11, 1, ClickType.QUICK_CRAFT);
        f.click(-999, 2, ClickType.QUICK_CRAFT);
        f.expectSlot(10, Items.STONE, 3);
        f.expectSlot(11, Items.STONE, 3);
        f.expectEmptyCursor();
    }

    private static void creativeClone(Fixture f, boolean fixed) {
        f.start(fixed, "creative CLONE");
        f.client.abilities.isCreativeMode = f.server.abilities.isCreativeMode = true;
        ItemStack original = named(Items.STONE, 5, "Cloned stack");
        f.slot(9, original);
        check(f.click(9, 2, ClickType.CLONE).getClickedItem().isEmpty(),
                f.label + ": CLONE result is EMPTY rather than the populated source");
        f.expectCursor(Items.STONE, 64);
        equal(f.client.container.getSlot(9).getStack(), original, f.label + ": CLONE preserves its source");
    }

    private static void legacyWrongPacketLocksLaterArmor(Fixture f, boolean fixed) {
        f.start(fixed, "legacy pre-click THROW packet reproduces Fake Armor");
        ItemStack dropped = new ItemStack(Items.DIRT, 7);
        f.slot(9, dropped);
        f.slot(10, new ItemStack(Items.DIAMOND_HELMET));
        CClickWindowPacket correct = f.submit(9, 1, ClickType.THROW);
        check(correct.getClickedItem().isEmpty(), f.label + ": current helper produces the correct EMPTY result");
        // Recreate the former helper's payload while retaining the real click's window/action data.
        CClickWindowPacket legacy = wireCopy(new CClickWindowPacket(correct.getWindowId(), correct.getSlotId(),
                correct.getUsedButton(), correct.getClickType(), dropped, correct.getActionNumber()));
        check(f.replay(legacy) == Replay.REJECTED, f.label + ": old nonempty THROW payload is rejected");
        check(!f.server.container.getCanCraft(f.server), f.label + ": rejection locks the real server container");
        f.assertSameState(); // The rejected click itself still ran on both sides before the comparison.
        check(f.replay(f.submit(10, 0, ClickType.PICKUP)) == Replay.LOCKED,
                f.label + ": subsequent helmet pickup is ignored until transaction acknowledgement");
        check(f.replay(f.submit(5, 0, ClickType.PICKUP)) == Replay.LOCKED,
                f.label + ": subsequent armor placement is ignored as well");
        check(f.client.container.getSlot(5).getStack().getItem() == Items.DIAMOND_HELMET
                        && f.server.container.getSlot(5).getStack().isEmpty(),
                f.label + ": client displays equipped armor that the server never equipped");
        check(f.server.container.getSlot(10).getStack().getItem() == Items.DIAMOND_HELMET,
                f.label + ": the authoritative helmet remains in its original source slot");

        f.start(fixed, "correct THROW permits the same subsequent helmet sequence");
        f.slot(9, dropped);
        f.slot(10, new ItemStack(Items.DIAMOND_HELMET));
        f.click(9, 1, ClickType.THROW);
        f.click(10, 0, ClickType.PICKUP);
        f.click(5, 0, ClickType.PICKUP);
        f.expectSlot(5, Items.DIAMOND_HELMET, 1);
        f.expectEmpty(10);
        f.expectEmptyCursor();
        check(f.server.container.getCanCraft(f.server), f.label + ": correct payload never locks the container");
    }

    private enum Replay { ACCEPTED, REJECTED, LOCKED, WRONG_WINDOW }

    private static final class Fixture {
        final Unsafe unsafe;
        final Minecraft minecraft;
        final RecordingConnection connection;
        TestPlayer client;
        TestPlayer server;
        boolean fixed;
        String label;
        short previousAction;

        Fixture() throws Exception {
            unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            connection = (RecordingConnection) unsafe.allocateInstance(RecordingConnection.class);
            connection.packets = new ArrayList<>();
            Module.mc = minecraft;
        }

        void start(boolean fixed, String label) {
            try {
                this.fixed = fixed;
                this.label = label + " [fixed=" + fixed + "]";
                client = newPlayer();
                server = newPlayer();
                set(ClientPlayerEntity.class, client, "connection", connection);
                minecraft.player = client;
                connection.packets.clear();
                previousAction = 0;
                scenarios++;
                check(client.container != server.container && client.inventory != server.inventory,
                        this.label + ": client and server have independent real containers and inventories");
                assertSameState();
            } catch (Exception exception) {
                throw new AssertionError("Could not initialize replay fixture", exception);
            }
        }

        private TestPlayer newPlayer() throws Exception {
            TestPlayer player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            player.drops = new ArrayList<>();
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "container", new PlayerContainer(player.inventory, false, player));
            player.openContainer = player.container;
            return player;
        }

        void slot(int slot, ItemStack stack) {
            client.container.getSlot(slot).putStack(stack.copy());
            server.container.getSlot(slot).putStack(stack.copy());
            if (!stack.isEmpty()) {
                check(client.container.getSlot(slot).getStack() != server.container.getSlot(slot).getStack(),
                        label + ": seeded slot " + slot + " does not share a mutable ItemStack");
            }
        }

        void cursor(ItemStack stack) {
            client.inventory.setItemStack(stack.copy());
            server.inventory.setItemStack(stack.copy());
        }

        CClickWindowPacket submit(int slot, int button, ClickType mode) {
            int before = connection.packets.size();
            ItemStack result = InvManagerUtil.clickSlot(client.container.windowId, slot, button, mode, client, fixed);
            check(connection.packets.size() == before + 1, label + ": helper emits exactly one packet");
            IPacket<?> sent = connection.packets.get(before);
            check(sent instanceof CClickWindowPacket, label + ": helper emits a real CClickWindowPacket");
            CClickWindowPacket packet = wireCopy((CClickWindowPacket) sent);
            check(packet.getWindowId() == client.container.windowId && packet.getSlotId() == slot
                            && packet.getUsedButton() == button && packet.getClickType() == mode,
                    label + ": wire roundtrip preserves window/slot/button/mode");
            check(packet.getActionNumber() == (short) (previousAction + 1),
                    label + ": action numbers increase once for each submitted click");
            previousAction = packet.getActionNumber();
            equal(packet.getClickedItem(), result, label + ": packet carries the helper's actual slotClick return");
            (fixed ? FIXED_MODES : NORMAL_MODES).add(mode);
            return packet;
        }

        CClickWindowPacket click(int slot, int button, ClickType mode) {
            CClickWindowPacket packet = submit(slot, button, mode);
            check(replay(packet) == Replay.ACCEPTED, label + ": server accepts " + mode + " at slot " + slot);
            assertSameState();
            return packet;
        }

        Replay replay(CClickWindowPacket packet) {
            replayedPackets++;
            // Mirror processClickWindow's gate and validation, using the actual server-side container mutation.
            if (server.openContainer.windowId != packet.getWindowId()) return Replay.WRONG_WINDOW;
            if (!server.openContainer.getCanCraft(server)) return Replay.LOCKED;
            ItemStack authoritativeResult = server.openContainer.slotClick(packet.getSlotId(), packet.getUsedButton(),
                    packet.getClickType(), server);
            if (!ItemStack.areItemStacksEqual(packet.getClickedItem(), authoritativeResult)) {
                server.openContainer.setCanCraft(server, false);
                return Replay.REJECTED;
            }
            equal(packet.getClickedItem(), authoritativeResult,
                    label + ": packet.clickedItem equals independent server slotClick return");
            return Replay.ACCEPTED;
        }

        void assertSameState() {
            check(client.container.inventorySlots.size() == server.container.inventorySlots.size(),
                    label + ": matching container sizes");
            for (int slot = 0; slot < client.container.inventorySlots.size(); slot++) {
                equal(client.container.getSlot(slot).getStack(), server.container.getSlot(slot).getStack(),
                        label + ": client/server slot " + slot + " agrees");
            }
            equal(client.inventory.getItemStack(), server.inventory.getItemStack(), label + ": client/server cursors agree");
            check(client.drops.size() == server.drops.size(), label + ": client/server drop counts agree");
            for (int index = 0; index < client.drops.size(); index++) {
                equal(client.drops.get(index), server.drops.get(index), label + ": dropped stack " + index + " agrees");
            }
        }

        void expectSlot(int slot, Item item, int count) {
            ItemStack actual = client.container.getSlot(slot).getStack();
            check(actual.getItem() == item && actual.getCount() == count,
                    label + ": slot " + slot + " has the expected item and count " + count);
        }

        void expectEmpty(int slot) {
            check(client.container.getSlot(slot).getStack().isEmpty(), label + ": slot " + slot + " is empty");
        }

        void expectCursor(Item item, int count) {
            ItemStack cursor = client.inventory.getItemStack();
            check(cursor.getItem() == item && cursor.getCount() == count,
                    label + ": cursor has the expected item and count " + count);
        }

        void expectEmptyCursor() {
            check(client.inventory.getItemStack().isEmpty(), label + ": cursor is empty");
        }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        List<ItemStack> drops;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return abilities.isCreativeMode; }
        @Override public ItemEntity dropItem(ItemStack stack, boolean unused) {
            drops.add(stack.copy());
            return null;
        }
    }

    private static final class RecordingConnection extends ClientPlayNetHandler {
        List<IPacket<?>> packets;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public void sendPacket(IPacket<?> packet) { packets.add(packet); }
    }

    private static ItemStack named(Item item, int count, String name) {
        return new ItemStack(item, count).setDisplayName(new StringTextComponent(name));
    }

    private static CClickWindowPacket wireCopy(CClickWindowPacket packet) {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            packet.writePacketData(buffer);
            CClickWindowPacket copy = new CClickWindowPacket();
            copy.readPacketData(buffer);
            check(buffer.readableBytes() == 0, "click packet consumes its complete native wire representation");
            return copy;
        } catch (IOException exception) {
            throw new AssertionError("Click packet wire roundtrip failed", exception);
        } finally {
            buffer.release();
        }
    }

    private static void equal(ItemStack actual, ItemStack expected, String message) {
        check(ItemStack.areItemStacksEqual(actual, expected), message + " (actual=" + actual + ", expected=" + expected + ")");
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

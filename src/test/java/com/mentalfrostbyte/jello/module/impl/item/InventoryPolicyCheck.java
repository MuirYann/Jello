package com.mentalfrostbyte.jello.module.impl.item;

import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.PotionUtils;
import net.minecraft.potion.Potions;
import net.minecraft.util.text.StringTextComponent;

import java.util.*;

/** Real item/slot decisions and repeated layout planning, without Minecraft, rendering or a network. */
public final class InventoryPolicyCheck {
    private static int checks;

    public static void main(String[] args) {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "item registry initializes");
        equipmentAndStableTies();
        rangedAndSpecialWeapons();
        resourcesAndIgnoreJunk();
        snapshotIdentityAndIsolation();
        completeInventoryLayout();
        System.out.println("InventoryPolicyCheck: " + checks + " assertions passed");
    }

    private static void equipmentAndStableTies() {
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        InventoryPolicy policy = policy(options, slots(9, stack(Items.IRON_SWORD)));
        List<Slot> chest = chest(stack(Items.DIAMOND_SWORD), stack(Items.DIAMOND_SWORD), stack(Items.WOODEN_SWORD));
        check(take(policy, chest, 0), "best chest sword improves held sword");
        check(!take(policy, chest, 1) && !take(policy, chest, 2), "one stable winner among equal chest items");
        policy = policy(options, slots(36, stack(Items.DIAMOND_SWORD)));
        check(!take(policy, chest, 0) && !take(policy, chest, 1), "equal held item wins over every chest duplicate");
        ItemStack damaged = stack(Items.DIAMOND_SWORD);
        damaged.setDamage(100);
        policy = policy(options, slots(36, damaged));
        check(take(policy, chest, 0), "remaining durability improves equal attack score");
        policy = policy(options, slots(9, stack(Items.DIAMOND_SWORD), 36, stack(Items.DIAMOND_SWORD)));
        check(policy.shouldKeep(36) && !policy.shouldKeep(9), "equally durable weapon already in its hotkey remains selected");

        ItemStack enchantedIron = stack(Items.IRON_CHESTPLATE);
        enchantedIron.addEnchantment(Enchantments.PROTECTION, 4);
        Map<Integer, ItemStack> kit = slots(6, stack(Items.DIAMOND_CHESTPLATE), 9, enchantedIron);
        policy = policy(options, kit);
        check(policy.shouldKeep(9), "protection iron can improve an otherwise empty kit");
        kit.put(5, stack(Items.DIAMOND_HELMET));
        kit.put(7, stack(Items.DIAMOND_LEGGINGS));
        kit.put(8, stack(Items.DIAMOND_BOOTS));
        policy = policy(options, kit);
        check(!policy.shouldKeep(9), "same replacement loses when the other three kit pieces are included");
        ItemStack bound = stack(Items.NETHERITE_HELMET);
        bound.addEnchantment(Enchantments.BINDING_CURSE, 1);
        policy = policy(options, slots(9, bound, 5, stack(Items.IRON_HELMET)));
        check(!policy.shouldKeep(9) && policy.shouldKeep(5), "binding-cursed spare cannot replace removable worn armour");
        policy = policy(options, slots(5, bound, 9, stack(Items.IRON_HELMET)));
        check(policy.shouldKeep(5), "worn cursed armour is preserved");

        ItemStack efficientIron = stack(Items.IRON_PICKAXE);
        efficientIron.addEnchantment(Enchantments.EFFICIENCY, 5);
        policy = policy(options, slots(9, efficientIron, 10, stack(Items.DIAMOND_PICKAXE), 38, stack(Items.DIAMOND_PICKAXE)));
        check(policy.bestSlot(InventoryPolicy.Role.PICKAXE) == 38 && !policy.shouldKeep(9) && !policy.shouldKeep(10),
                "reference tool score prefers material speed and stable configured hotkey");
        options.tools = InventoryPolicy.Tools.KEEP;
        policy = policy(options, slots(9, stack(Items.WOODEN_PICKAXE), 10, stack(Items.DIAMOND_HOE)));
        check(policy.shouldKeep(9) && policy.shouldKeep(10), "legacy Keep mode preserves every tool including hoes");
        options.tools = InventoryPolicy.Tools.THROW;
        policy = policy(options, slots(9, stack(Items.NETHERITE_PICKAXE)));
        check(!policy.shouldKeep(9) && policy.preferredHotbarSlot(stack(Items.NETHERITE_PICKAXE)) < 0,
                "Throw mode neither retains nor organizes ordinary tools");
    }

    private static void rangedAndSpecialWeapons() {
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        ItemStack power = stack(Items.BOW);
        power.addEnchantment(Enchantments.POWER, 5);
        ItemStack punch = stack(Items.BOW);
        punch.addEnchantment(Enchantments.PUNCH, 2);
        ItemStack flame = stack(Items.BOW);
        flame.addEnchantment(Enchantments.FLAME, 1);
        Map<Integer, ItemStack> inventory = slots(9, power, 10, punch, 11, flame, 12, stack(Items.BOW), 13, stack(Items.CROSSBOW));
        InventoryPolicy policy = policy(options, inventory);
        check(policy.shouldKeep(9) && policy.shouldKeep(10) && policy.shouldKeep(11) && !policy.shouldKeep(12),
                "power, punch and flame specialists are retained independently");
        check(policy.bestSlot(InventoryPolicy.Role.RANGED) == 13, "plain crossbow is a legal preferred ranged weapon");
        check(policy.compareToHotbar(stack(Items.CROSSBOW), power, 4) > 0
                && policy.compareToHotbar(power, stack(Items.CROSSBOW), 4) < 0, "boost comparison respects crossbow preference");
        options.bowPriority = "Punch Bow";
        policy = policy(options, inventory);
        check(policy.bestSlot(InventoryPolicy.Role.RANGED) == 10, "punch preference chooses its own score");
        check(policy.compareToHotbar(punch, stack(Items.CROSSBOW), 4) > 0, "bow preference also governs boost comparison");
        ItemStack wornBow = power.copy();
        wornBow.setDamage(300);
        check(InventoryPolicy.bowScore(wornBow, "Power Bow") == InventoryPolicy.bowScore(power, "Power Bow"),
                "bow score no longer rewards damaged items");

        ItemStack axe = stack(Items.GOLDEN_AXE);
        axe.addEnchantment(Enchantments.SHARPNESS, 8);
        policy = policy(options, slots(9, stack(Items.NETHERITE_SWORD), 10, axe, 11, stack(Items.IRON_AXE)));
        check(policy.bestSlot(InventoryPolicy.Role.WEAPON) == 10 && policy.bestSlot(InventoryPolicy.Role.AXE) == 11,
                "reference sharpness axe is a weapon distinct from the mining axe");
        check(policy.shouldKeep(10) && InventoryPolicy.toolScore(axe) == 0.0F, "special weapon is never discarded as a poor tool");
        ItemStack stick = stack(Items.STICK);
        stick.addEnchantment(Enchantments.KNOCKBACK, 2);
        policy = policy(options, slots(9, stick));
        check(policy.shouldKeep(9), "knockback utility item survives the ordinary junk list");
    }

    private static void resourcesAndIgnoreJunk() {
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        options.blockCap = 150;
        InventoryPolicy policy = policy(options, slots(37, stack(Items.STONE, 64), 9, stack(Items.COBBLESTONE, 64),
                10, stack(Items.OAK_PLANKS, 32), 11, stack(Items.STONE, 64)));
        check(policy.shouldKeep(37) && policy.shouldKeep(9) && policy.shouldKeep(11) && !policy.shouldKeep(10),
                "keep hotbar then larger complete stacks until the cap is reached");
        policy = policy(options, slots(9, stack(Items.STONE, 149)));
        List<Slot> chest = chest(stack(Items.STONE, 64), stack(Items.COBBLESTONE, 1));
        check(take(policy, chest, 0) && !take(policy, chest, 1), "last required complete stack is accepted below cap");
        policy = policy(options, slots(9, stack(Items.STONE, 150)));
        check(!take(policy, chest, 0) && !take(policy, chest, 1), "resources stop exactly at held cap");
        options.blockCap = 0;
        policy = policy(options, slots(9, stack(Items.STONE)));
        check(!policy.shouldKeep(9) && !take(policy, chest, 0), "zero cap permits no ordinary building resources");
        check(InventoryPolicy.buildingBlock(stack(Items.GLASS)) && !InventoryPolicy.buildingBlock(stack(Items.SAND))
                && !InventoryPolicy.buildingBlock(stack(Items.OAK_SLAB)) && !InventoryPolicy.buildingBlock(stack(Items.TNT)),
                "full building cubes exclude falling, partial and explosive blocks");
        check(policy(options, slots(9, stack(Items.OBSIDIAN, 64), 10, stack(Items.TNT))).shouldKeep(9)
                && policy(options, slots(9, stack(Items.TNT))).shouldKeep(9), "valuable survival blocks and TNT remain explicit extensions");

        options.projectileCap = 64;
        options.arrowCap = 64;
        policy = policy(options, slots(9, stack(Items.EGG, 16), 10, stack(Items.SNOWBALL, 16), 11, stack(Items.ARROW, 64),
                12, stack(Items.WATER_BUCKET), 13, stack(Items.COBWEB, 64)));
        chest = chest(stack(Items.SNOWBALL, 16), stack(Items.EGG, 16), stack(Items.SNOWBALL, 16),
                stack(Items.TIPPED_ARROW), stack(Items.WATER_BUCKET), stack(Items.LAVA_BUCKET), stack(Items.COBWEB));
        check(take(policy, chest, 0) && take(policy, chest, 1) && !take(policy, chest, 2), "projectile cap combines eggs and snowballs");
        check(!take(policy, chest, 3), "arrow cap combines arrow variants");
        check(!take(policy, chest, 4) && take(policy, chest, 5) && !take(policy, chest, 6), "bucket and cobweb caps include already-owned resources");
        options.foodCap = 16;
        policy = policy(options, slots(9, stack(Items.BREAD, 16)));
        chest = chest(stack(Items.APPLE), stack(Items.GOLDEN_APPLE));
        check(!take(policy, chest, 0) && take(policy, chest, 1), "ordinary food cap leaves golden apples protected");
        chest = chest(PotionUtils.addPotionToItemStack(stack(Items.POTION), Potions.POISON),
                PotionUtils.addPotionToItemStack(stack(Items.POTION), Potions.HEALING), stack(Items.BOOK), stack(Items.STICK));
        check(!take(policy, chest, 0) && take(policy, chest, 1) && !take(policy, chest, 2), "harmful potions and reference junk are rejected");
        options.ignoreJunk = false;
        policy = policy(options, slots(9, stack(Items.NETHERITE_SWORD), 10, stack(Items.STONE, 512)));
        chest = chest(stack(Items.WOODEN_SWORD), stack(Items.STICK), stack(Items.STONE), stack(Items.EGG));
        for (int i = 0; i < chest.size(); i++) check(take(policy, chest, i), "Ignore Junk=false takes all nonempty candidates " + i);
        check(!policy.worthTaking(ItemStack.EMPTY, 0, chest), "Ignore Junk=false still rejects empty slots");
        check(policy.priority(stack(Items.IRON_SWORD)) < policy.priority(stack(Items.STONE)), "equipment priority precedes building resources");
    }

    private static void snapshotIdentityAndIsolation() {
        PlayerInventory inventory = new PlayerInventory(null);
        inventory.setInventorySlotContents(27, stack(Items.STONE, 64));
        inventory.setInventorySlotContents(0, stack(Items.DIAMOND_SWORD));
        inventory.setInventorySlotContents(39, stack(Items.DIAMOND_HELMET));
        inventory.setInventorySlotContents(40, stack(Items.TOTEM_OF_UNDYING));
        Slot main = slot(inventory, 27, 45);
        Slot hotbar = slot(inventory, 0, 54);
        Slot duplicateHotbar = slot(inventory, 0, 36);
        Slot helmet = slot(inventory, 39, 5);
        Slot offhand = slot(inventory, 40, 45);
        InventoryPolicy.Snapshot snapshot = InventoryPolicy.Snapshot.of(Arrays.asList(main, hotbar, helmet, offhand, duplicateHotbar));
        check(snapshot.count(Items.DIAMOND_SWORD) == 1 && snapshot.stackAt(36).getItem() == Items.DIAMOND_SWORD,
                "aliases from player/chest containers are deduplicated by logical inventory slot");
        check(snapshot.stackAt(5).getItem() == Items.DIAMOND_HELMET && snapshot.stackAt(45).getItem() == Items.TOTEM_OF_UNDYING,
                "worn and offhand logical indices map to the canonical layout");
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        options.blockCap = 0;
        InventoryPolicy policy = new InventoryPolicy(options, snapshot);
        check(!policy.shouldKeep(main) && policy.shouldKeep(offhand), "single-chest main slot45 never aliases supplemental offhand45");
        Inventory external = new Inventory(54);
        external.setInventorySlotContents(45, stack(Items.NETHERITE_SWORD));
        Slot candidate = new Slot(external, 45, 0, 0);
        candidate.slotNumber = 45;
        check(policy.worthTaking(candidate.getStack(), 45, Collections.singletonList(candidate)),
                "candidate chest slot45 remains independent of owned offhand45");
        options.blockCap = 512;
        options.hotbarSlots.clear();
        inventory.setInventorySlotContents(27, ItemStack.EMPTY);
        ItemStack exposed = snapshot.stackAt(27);
        exposed.setCount(0);
        check(!policy.shouldKeep(45) && snapshot.count(Items.STONE) == 64,
                "live stacks, returned stacks and mutable input options cannot change an existing snapshot decision");
        options = new InventoryPolicy.Options();
        options.keepItems = "minecraft:stick;Very Nice Sword";
        ItemStack named = stack(Items.WOODEN_SWORD).setDisplayName(new StringTextComponent("Very Nice Sword"));
        policy = policy(options, slots(9, named, 10, stack(Items.DIAMOND_SWORD), 11, stack(Items.STICK)));
        check(policy.shouldKeep(9) && policy.shouldKeep(11), "keep list supports namespaced ids and complete display names");
    }

    private static void completeInventoryLayout() {
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        Map<Integer, ItemStack> inventory = slots(9, stack(Items.DIAMOND_SWORD), 10, stack(Items.STONE, 64),
                11, stack(Items.DIAMOND_PICKAXE), 12, stack(Items.IRON_AXE), 13, stack(Items.CROSSBOW),
                14, stack(Items.WATER_BUCKET), 15, stack(Items.ENDER_PEARL, 16), 16, stack(Items.FIRE_CHARGE, 32),
                17, stack(Items.GOLDEN_APPLE, 12));
        int actions = converge(options, inventory, 30);
        check(actions == 9 && inventory.get(36).getItem() == Items.DIAMOND_SWORD && inventory.get(44).getItem() == Items.GOLDEN_APPLE,
                "default layout pulls all nine categories from the complete main inventory");
        check(converge(options, inventory, 1) == 0, "fresh snapshots reach a stable layout without repeated clicks");
        inventory.put(9, stack(Items.COBBLESTONE, 64));
        InventoryPolicy policy = policy(options, inventory);
        check(policy.hotbarPlan().get(1) == 37 && policy.compareToHotbar(inventory.get(9), inventory.get(37), 1) == 0,
                "equal different building blocks retain the current configured slot");
        options.hotbarSlots.put(InventoryPolicy.Role.BLOCK, 0);
        actions = converge(options, inventory, 10);
        check(actions == 0 && policy(options, inventory).hotbarPlan().get(0) == 36, "colliding hotkeys have deterministic first-role ownership");
        options.sortCustom = "minecraft:ender_pearl,very nice sword";
        inventory.put(20, stack(Items.WOODEN_SWORD).setDisplayName(new StringTextComponent("Very Nice Sword")));
        converge(options, inventory, 30);
        check(inventory.get(36).getItem() == Items.ENDER_PEARL
                && inventory.get(37).getDisplayName().getString().equals("Very Nice Sword"), "custom full-name entries override numeric category targets");
        options.hotbarSlots.clear();
        options.sortCustom = "";
        check(policy(options, inventory).hotbarPlan().isEmpty(), "disabled layout generates no movements");
    }

    private static int converge(InventoryPolicy.Options options, Map<Integer, ItemStack> inventory, int limit) {
        for (int actions = 0; actions < limit; actions++) {
            InventoryPolicy policy = policy(options, inventory);
            Map.Entry<Integer, Integer> next = null;
            for (Map.Entry<Integer, Integer> move : policy.hotbarPlan().entrySet()) {
                if (move.getValue() != 36 + move.getKey()) { next = move; break; }
            }
            if (next == null) return actions;
            int source = next.getValue();
            int target = 36 + next.getKey();
            ItemStack old = inventory.getOrDefault(target, ItemStack.EMPTY);
            inventory.put(target, inventory.get(source));
            inventory.put(source, old);
        }
        throw new AssertionError("layout failed to converge after " + limit + " completed actions");
    }

    private static Slot slot(PlayerInventory inventory, int index, int containerSlot) {
        Slot slot = new Slot(inventory, index, 0, 0);
        slot.slotNumber = containerSlot;
        return slot;
    }

    private static InventoryPolicy policy(InventoryPolicy.Options options, Map<Integer, ItemStack> inventory) {
        return new InventoryPolicy(options, InventoryPolicy.Snapshot.fromStacks(inventory));
    }

    private static Map<Integer, ItemStack> slots(Object... values) {
        Map<Integer, ItemStack> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put((Integer) values[i], (ItemStack) values[i + 1]);
        return result;
    }

    private static List<Slot> chest(ItemStack... stacks) {
        Inventory inventory = new Inventory(stacks);
        List<Slot> result = new ArrayList<>();
        for (int i = 0; i < stacks.length; i++) {
            Slot slot = new Slot(inventory, i, 0, 0);
            slot.slotNumber = i;
            result.add(slot);
        }
        return result;
    }

    private static boolean take(InventoryPolicy policy, List<Slot> chest, int slot) {
        return policy.worthTaking(chest.get(slot).getStack(), chest.get(slot).slotNumber, chest);
    }

    private static ItemStack stack(Item item) { return stack(item, 1); }
    private static ItemStack stack(Item item, int count) { return new ItemStack(item, count); }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

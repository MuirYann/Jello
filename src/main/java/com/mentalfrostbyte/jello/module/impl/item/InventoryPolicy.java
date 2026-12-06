package com.mentalfrostbyte.jello.module.impl.item;

import net.minecraft.block.*;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.Attributes;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.*;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.Effects;
import net.minecraft.potion.PotionUtils;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.EmptyBlockReader;

import java.util.*;
import java.util.function.Predicate;

/**
 * Read-only inventory decisions shared by InvManager and ChestStealer.
 * Rebuild a snapshot after every completed inventory action; no method clicks or changes a live stack.
 */
public final class InventoryPolicy {
    public enum Tools { KEEP, BEST, THROW }

    public enum Role {
        HELMET, CHESTPLATE, LEGGINGS, BOOTS, SWORD, WEAPON, PICKAXE, AXE, SHOVEL, HOE,
        POWER_BOW, PUNCH_BOW, FLAME_BOW, CROSSBOW, RANGED, BLOCK, WATER_BUCKET, LAVA_BUCKET,
        PEARL, FIREBALL, GAPPLE, PROJECTILE, ROD, FOOD, SHIELD, TRIDENT, ELYTRA, COMPASS
    }

    /** Mutable input options. A policy makes its own copy, so callers can safely override ignoreJunk. */
    public static class Options {
        public boolean ignoreJunk = true;
        public boolean swordsOnly = true;
        public Tools tools = Tools.BEST;
        public boolean keepArchery = true;
        public boolean keepFood = true;
        public boolean keepHeads = true;
        public boolean keepProjectiles = true;
        public boolean keepHoes;
        public boolean legacyCombat;
        public boolean strictJunk;
        public int blockCap = 256;
        public int arrowCap = 256;
        public int projectileCap = 64;
        public int waterBucketCap = 1;
        public int lavaBucketCap = 1;
        public int cobwebCap = 64;
        public int foodCap = 128;
        public String keepItems = "";
        public String sortCustom = "";
        public String bowPriority = "Crossbow";
        public String offhandMode = "None";
        /** Values are hotbar indices 0..8; a missing/negative value disables that role's layout. */
        public final EnumMap<Role, Integer> hotbarSlots = new EnumMap<>(Role.class);

        public Options() {
            Role[] defaults = {Role.WEAPON, Role.BLOCK, Role.PICKAXE, Role.AXE, Role.RANGED,
                    Role.WATER_BUCKET, Role.PEARL, Role.FIREBALL, Role.GAPPLE};
            for (int i = 0; i < defaults.length; i++) hotbarSlots.put(defaults[i], i);
        }

        public Options(Options source) {
            this();
            if (source == null) return;
            ignoreJunk = source.ignoreJunk;
            swordsOnly = source.swordsOnly;
            tools = source.tools;
            keepArchery = source.keepArchery;
            keepFood = source.keepFood;
            keepHeads = source.keepHeads;
            keepProjectiles = source.keepProjectiles;
            keepHoes = source.keepHoes;
            legacyCombat = source.legacyCombat;
            strictJunk = source.strictJunk;
            blockCap = source.blockCap;
            arrowCap = source.arrowCap;
            projectileCap = source.projectileCap;
            waterBucketCap = source.waterBucketCap;
            lavaBucketCap = source.lavaBucketCap;
            cobwebCap = source.cobwebCap;
            foodCap = source.foodCap;
            keepItems = source.keepItems;
            sortCustom = source.sortCustom;
            bowPriority = source.bowPriority;
            offhandMode = source.offhandMode;
            hotbarSlots.clear();
            hotbarSlots.putAll(source.hotbarSlots);
        }
    }

    /** Canonical player slots: armour 5..8, main 9..35, hotbar 36..44, offhand 45. */
    public static final class Snapshot {
        private final List<Entry> entries;

        private Snapshot(List<Entry> entries) {
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        }

        public static Snapshot empty() {
            return new Snapshot(Collections.emptyList());
        }

        /**
         * Pass only owned slots. ChestContainer player slots are supported. Armour/offhand may be
         * appended from player.container; logical PlayerInventory slots are deduplicated.
         */
        public static Snapshot of(List<Slot> ownedSlots) {
            Map<Integer, Entry> result = new LinkedHashMap<>();
            if (ownedSlots != null) {
                for (Slot slot : ownedSlots) {
                    if (slot == null || slot.getStack().isEmpty()) continue;
                    int canonical = canonicalSlot(slot);
                    if (canonical < 5 || canonical > 45) continue;
                    result.putIfAbsent(canonical, new Entry(slot.slotNumber, canonical, slot.getStack(), true));
                }
            }
            return new Snapshot(new ArrayList<>(result.values()));
        }

        /** Convenient for fixtures or a caller which already knows canonical player slots. */
        public static Snapshot fromStacks(Map<Integer, ItemStack> stacks) {
            List<Entry> result = new ArrayList<>();
            if (stacks != null) {
                for (Map.Entry<Integer, ItemStack> value : stacks.entrySet()) {
                    if (value.getValue() != null && !value.getValue().isEmpty()) {
                        result.add(new Entry(value.getKey(), value.getKey(), value.getValue(), true));
                    }
                }
            }
            return new Snapshot(result);
        }

        public ItemStack stackAt(int canonicalSlot) {
            for (Entry entry : entries) if (entry.canonical == canonicalSlot) return entry.stack.copy();
            return ItemStack.EMPTY;
        }

        public int count(Item item) {
            int count = 0;
            for (Entry entry : entries) if (entry.stack.getItem() == item) count += entry.stack.getCount();
            return count;
        }
    }

    private static final class Entry {
        final int slot;
        final int canonical;
        final ItemStack stack;
        final boolean owned;

        Entry(int slot, int canonical, ItemStack stack, boolean owned) {
            this.slot = slot;
            this.canonical = canonical;
            this.stack = stack.copy();
            this.owned = owned;
        }
    }

    private static final Role[] LAYOUT_ROLES = {Role.WEAPON, Role.BLOCK, Role.PICKAXE, Role.AXE,
            Role.RANGED, Role.WATER_BUCKET, Role.PEARL, Role.FIREBALL, Role.GAPPLE,
            Role.PROJECTILE, Role.ROD, Role.SHOVEL, Role.HOE, Role.FOOD};
    private static final Set<String> JUNK = new HashSet<>(Arrays.asList(
            "stick", "string", "feather", "flint", "bowl", "wheat", "carrot", "wheat_seeds",
            "beetroot_seeds", "pumpkin_seeds", "melon_seeds", "dead_bush", "glass_bottle", "leather",
            "paper", "sugar", "gunpowder", "clay_ball", "brick", "nether_brick", "nether_wart",
            "spider_eye", "fermented_spider_eye", "poisonous_potato", "rotten_flesh", "bone", "bone_meal",
            "ink_sac", "cocoa_beans", "lapis_lazuli", "quartz", "prismarine_shard", "prismarine_crystals",
            "nautilus_shell", "heart_of_the_sea", "lead", "bucket", "piston", "sticky_piston", "dropper",
            "dispenser", "hopper", "rail", "minecart", "boat", "cake", "cookie", "torch", "redstone_torch",
            "lever", "tripwire_hook", "book", "written_book", "writable_book", "bookshelf", "flint_and_steel"
    ));
    // Keep the existing client's useful survival/PvP extensions, separately from building-block caps.
    private static final Set<String> VALUABLE_BLOCKS = new HashSet<>(Arrays.asList(
            "obsidian", "crying_obsidian", "ancient_debris", "netherite_block", "diamond_block", "emerald_block",
            "gold_block", "iron_block", "lapis_block", "redstone_block", "coal_block", "quartz_block",
            "ender_chest", "enchanting_table", "anvil", "chipped_anvil", "damaged_anvil", "beacon", "respawn_anchor"
    ));

    private final Options options;
    private final Snapshot owned;
    private final List<String> keepItems;
    private final List<String> custom;

    public InventoryPolicy(Options options, Snapshot owned) {
        this.options = new Options(options);
        this.owned = owned == null ? Snapshot.empty() : owned;
        keepItems = parseList(this.options.keepItems);
        custom = parseList(this.options.sortCustom);
    }

    /** MCP Slot has no public logical-index getter. Nonempty player stacks have stable inventory identity. */
    public static int canonicalSlot(Slot slot) {
        if (slot.inventory instanceof PlayerInventory inventory) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) return -1;
            for (int i = 0; i < 41; i++) {
                if (inventory.getStackInSlot(i) == stack) {
                    if (i < 9) return 36 + i;
                    if (i < 36) return i;
                    if (i < 40) return 44 - i;
                    return 45;
                }
            }
            return -1;
        }
        return slot.slotNumber;
    }

    /** All nonempty items pass when Ignore Junk is disabled, including duplicates and over-cap resources. */
    public boolean worthTaking(ItemStack candidate, int candidateSlot, List<Slot> chestSlots) {
        if (empty(candidate)) return false;
        if (!options.ignoreJunk || protectedItem(candidate)) return true;
        List<Entry> pool = new ArrayList<>(owned.entries);
        Entry wanted = null;
        if (chestSlots != null) {
            for (Slot slot : chestSlots) {
                if (slot == null || slot.getStack().isEmpty() || slot.inventory instanceof PlayerInventory) continue;
                Entry entry = new Entry(slot.slotNumber, 1000 + slot.slotNumber, slot.getStack(), false);
                pool.add(entry);
                if (slot.slotNumber == candidateSlot) wanted = entry;
            }
        }
        if (wanted == null) {
            wanted = new Entry(candidateSlot, 1000 + candidateSlot, candidate, false);
            pool.add(wanted);
        }
        return keep(wanted, pool);
    }

    /** Keep decision for an actual owned slot; safe with chest and supplemental armour/offhand slots. */
    public boolean shouldKeep(Slot slot) {
        int canonical = canonicalSlot(slot);
        for (Entry entry : owned.entries) if (entry.canonical == canonical) return keep(entry, owned.entries);
        return true;
    }

    /** Container-slot overload; prefer shouldKeep(Slot) when mixing slots from two containers. */
    public boolean shouldKeep(int containerSlot) {
        for (Entry entry : owned.entries) {
            if (entry.slot == containerSlot && entry.canonical >= 9 && entry.canonical < 45) return keep(entry, owned.entries);
        }
        return true;
    }

    /** Lower numbers are taken first. Score ties and equal priorities use stable slot order at the caller. */
    public int priority(ItemStack stack) {
        if (empty(stack)) return Integer.MAX_VALUE;
        if (stack.getItem() instanceof ArmorItem || weapon(stack)) return 0;
        if (stack.getItem() instanceof ToolItem || stack.getItem() instanceof BowItem
                || stack.getItem() instanceof CrossbowItem || stack.getItem() instanceof TridentItem) return 1;
        if (stack.getItem() == Items.TOTEM_OF_UNDYING || stack.getItem() == Items.ENDER_PEARL
                || stack.getItem() == Items.GOLDEN_APPLE || stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE) return 2;
        if (stack.getItem() instanceof BlockItem) return 3;
        if (stack.isFood() || stack.getItem() instanceof PotionItem) return 4;
        return 5;
    }

    public int bestSlot(Role role) {
        Entry best = best(role, owned.entries, false);
        return best == null ? -1 : best.slot;
    }

    public ItemStack bestStack(Role role) {
        Entry best = best(role, owned.entries, false);
        return best == null ? ItemStack.EMPTY : best.stack.copy();
    }

    /** One target per role, with deterministic first-wins handling of colliding settings. */
    public Map<Integer, Integer> hotbarPlan() {
        Map<Integer, Integer> plan = new LinkedHashMap<>();
        Set<Integer> used = new HashSet<>();
        for (int target = 0; target < Math.min(9, custom.size()); target++) {
            final String token = custom.get(target);
            Entry entry = select(owned.entries, value -> mainSlot(value) && matches(value.stack, token), null, target);
            if (entry != null && used.add(entry.canonical)) plan.put(target, entry.slot);
        }
        for (Role role : LAYOUT_ROLES) {
            int target = target(role);
            if (target < 0 || plan.containsKey(target) || offhandRole(role) || !enabledRole(role)) continue;
            Entry entry = best(role, owned.entries, true);
            if (entry != null && used.add(entry.canonical)) plan.put(target, entry.slot);
        }
        return Collections.unmodifiableMap(plan);
    }

    /** Category-to-layout mapping only; worthTaking/compareToHotbar decide whether to replace an occupant. */
    public int preferredHotbarSlot(ItemStack stack) {
        if (empty(stack)) return -1;
        for (int i = 0; i < Math.min(9, custom.size()); i++) if (matches(stack, custom.get(i))) return i;
        Set<Integer> reserved = new HashSet<>();
        for (Role role : LAYOUT_ROLES) {
            int target = target(role);
            if (target < 0 || offhandRole(role) || !enabledRole(role) || !reserved.add(target)) continue;
            if (matchesRole(stack, role)) return target;
        }
        return -1;
    }

    /** Positive means a candidate improves the configured role in that hotbar slot. */
    public int compareToHotbar(ItemStack candidate, ItemStack current, int hotbarSlot) {
        if (empty(candidate)) return -1;
        if (empty(current)) return 1;
        if (hotbarSlot >= 0 && hotbarSlot < custom.size() && matches(candidate, custom.get(hotbarSlot))
                && !matches(current, custom.get(hotbarSlot))) return 1;
        Role role = layoutRole(candidate, hotbarSlot);
        if (role == null) {
            if (candidate.getItem() != current.getItem()) return 0;
            return Integer.compare(candidate.getCount(), current.getCount());
        }
        if (!matchesRole(current, role)) return 1;
        int value = Float.compare(score(candidate, role), score(current, role));
        if (value != 0) return value;
        return Integer.compare(durability(candidate), durability(current));
    }

    private Role layoutRole(ItemStack stack, int slot) {
        for (Role role : LAYOUT_ROLES) {
            if (target(role) == slot && !offhandRole(role) && enabledRole(role) && matchesRole(stack, role)) return role;
        }
        return null;
    }

    private boolean keep(Entry entry, List<Entry> pool) {
        ItemStack stack = entry.stack;
        if (protectedItem(stack)) return true;
        if (!useful(stack)) return false;
        Item item = stack.getItem();
        if (item instanceof ArmorItem armor) {
            if (entry.canonical >= 5 && entry.canonical <= 8) return true;
            if (EnchantmentHelper.hasBindingCurse(stack)) return false;
            return chosen(entry, armorRole(armor.getEquipmentSlot()), pool);
        }
        if (item instanceof SwordItem) return !options.swordsOnly || chosen(entry, Role.SWORD, pool);
        if (item instanceof ToolItem) {
            if (options.tools == Tools.KEEP) return true;
            if (options.tools == Tools.THROW) return false;
            if (item instanceof HoeItem && !options.keepHoes) return false;
            Role role = item instanceof PickaxeItem ? Role.PICKAXE : item instanceof AxeItem ? Role.AXE
                    : item instanceof ShovelItem ? Role.SHOVEL : Role.HOE;
            return chosen(entry, role, pool);
        }
        if (item instanceof BowItem) return chosen(entry, Role.POWER_BOW, pool)
                || chosen(entry, Role.PUNCH_BOW, pool) || chosen(entry, Role.FLAME_BOW, pool);
        if (item instanceof CrossbowItem) return chosen(entry, Role.CROSSBOW, pool);
        if (item instanceof FishingRodItem) return chosen(entry, Role.ROD, pool);
        if (item instanceof TridentItem) return chosen(entry, Role.TRIDENT, pool);
        if (item == Items.SHIELD) return chosen(entry, Role.SHIELD, pool);
        if (item == Items.COMPASS) return chosen(entry, Role.COMPASS, pool);
        int cap = cap(stack);
        if (cap < 0) return true;
        List<Entry> resource = new ArrayList<>();
        for (Entry other : pool) if (sameResource(stack, other.stack)) resource.add(other);
        resource.sort((a, b) -> {
            // Never steal resources already present, even when the cleaner has not removed their excess yet.
            if (a.owned != b.owned) return a.owned ? -1 : 1;
            int order = Integer.compare(retentionPriority(a), retentionPriority(b));
            if (order != 0) return order;
            order = Integer.compare(b.stack.getCount(), a.stack.getCount());
            return order != 0 ? order : Integer.compare(a.slot, b.slot);
        });
        int kept = 0;
        for (Entry other : resource) {
            boolean retain = InventoryDecision.keepStack(kept, cap);
            if (other == entry) return retain;
            if (retain || !entry.owned && other.owned) kept += other.stack.getCount();
        }
        return false;
    }

    private boolean chosen(Entry entry, Role role, List<Entry> pool) {
        return best(role, pool, false) == entry;
    }

    private Entry best(Role role, List<Entry> pool, boolean mainOnly) {
        if (role == Role.RANGED) {
            Role first = "Power Bow".equals(options.bowPriority) ? Role.POWER_BOW
                    : "Punch Bow".equals(options.bowPriority) ? Role.PUNCH_BOW : Role.CROSSBOW;
            for (Role choice : new Role[]{first, Role.CROSSBOW, Role.POWER_BOW, Role.PUNCH_BOW}) {
                Entry value = best(choice, pool, mainOnly);
                if (value != null) return value;
            }
            return null;
        }
        return select(pool, value -> (!mainOnly || mainSlot(value)) && matchesRole(value.stack, role)
                && (!(value.stack.getItem() instanceof ArmorItem) || value.canonical >= 5 && value.canonical <= 8
                || !EnchantmentHelper.hasBindingCurse(value.stack)), role, target(role));
    }

    private Entry select(List<Entry> pool, Predicate<Entry> predicate, Role role, int target) {
        Entry result = null;
        for (Entry entry : pool) {
            if (!predicate.test(entry)) continue;
            if (result == null || better(entry, result, role, target)) result = entry;
        }
        return result;
    }

    private boolean better(Entry candidate, Entry current, Role role, int target) {
        float score = role == null ? candidate.stack.getCount() : score(candidate.stack, role);
        float bestScore = role == null ? current.stack.getCount() : score(current.stack, role);
        int priority = tiePriority(candidate, target);
        int bestPriority = tiePriority(current, target);
        return InventoryDecision.better(score, durability(candidate.stack), priority, candidate.slot,
                bestScore, durability(current.stack), bestPriority, current.slot);
    }

    private int tiePriority(Entry entry, int target) {
        if (!entry.owned) return 10;
        if (entry.canonical >= 5 && entry.canonical <= 8) return 0;
        if (entry.canonical == 45) return 1;
        if (target >= 0 && entry.canonical == 36 + target) return 2;
        return entry.canonical >= 36 ? 3 : 4;
    }

    private int retentionPriority(Entry entry) {
        if (!entry.owned) return 10;
        if (entry.canonical == 45) return 0;
        int preferred = preferredHotbarSlot(entry.stack);
        if (preferred >= 0 && entry.canonical == 36 + preferred) return 1;
        return entry.canonical >= 36 ? 2 : 3;
    }

    private boolean useful(ItemStack stack) {
        if (empty(stack)) return false;
        Item item = stack.getItem();
        if (item instanceof BowItem || item instanceof CrossbowItem || item instanceof ArrowItem) return options.keepArchery;
        if (item == Items.EGG || item == Items.SNOWBALL) return options.keepProjectiles;
        if (item instanceof SkullItem) return options.keepHeads;
        if (item instanceof PotionItem) {
            for (EffectInstance effect : PotionUtils.getEffectsFromStack(stack)) {
                if (effect.getPotion() == Effects.POISON || effect.getPotion() == Effects.INSTANT_DAMAGE
                        || effect.getPotion() == Effects.SLOWNESS || effect.getPotion() == Effects.WEAKNESS) return false;
            }
            return true;
        }
        if (item == Items.COBWEB || item == Items.TNT) return true;
        if (item instanceof BlockItem) return valuableBlock(stack) || buildingBlock(stack);
        String name = stack.getDisplayName().getString().toLowerCase(Locale.ROOT);
        if (name.contains("点击使用") || name.contains("(right click)") || name.contains("(clique direito)")
                || name.contains("(click derecho)") || name.contains("§k||")) return false;
        String path = path(item);
        if (JUNK.contains(path) || path.endsWith("_dye") || path.endsWith("_seeds")) return false;
        if (stack.isFood()) return options.keepFood;
        if (options.strictJunk) return item instanceof ArmorItem || item instanceof SwordItem || item instanceof ToolItem
                || item instanceof FishingRodItem || item instanceof TridentItem || item instanceof BucketItem
                || item == Items.SHIELD || item == Items.COMPASS || item == Items.ENDER_PEARL || item == Items.FIRE_CHARGE;
        return true;
    }

    private boolean protectedItem(ItemStack stack) {
        for (String token : keepItems) if (matches(stack, token)) return true;
        Item item = stack.getItem();
        return item == Items.ELYTRA || item == Items.TOTEM_OF_UNDYING || item == Items.END_CRYSTAL
                || item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE || item == Items.ENDER_PEARL
                || item == Items.ENDER_EYE || item == Items.MILK_BUCKET || item == Items.SADDLE || item == Items.NAME_TAG
                || item == Items.EXPERIENCE_BOTTLE || sharpnessAxe(stack)
                || item == Items.GOLDEN_AXE && level(stack, Enchantments.SHARPNESS) > 100
                || (item == Items.STICK || item == Items.SLIME_BALL) && level(stack, Enchantments.KNOCKBACK) > 1;
    }

    private int cap(ItemStack stack) {
        Item item = stack.getItem();
        if (buildingBlock(stack) && !valuableBlock(stack)) return Math.max(0, options.blockCap);
        if (item instanceof ArrowItem) return Math.max(0, options.arrowCap);
        if (item == Items.EGG || item == Items.SNOWBALL) return Math.max(0, options.projectileCap);
        if (item == Items.WATER_BUCKET) return Math.max(0, options.waterBucketCap);
        if (item == Items.LAVA_BUCKET) return Math.max(0, options.lavaBucketCap);
        if (item == Items.COBWEB) return Math.max(0, options.cobwebCap);
        if (stack.isFood()) return Math.max(0, options.foodCap);
        return -1;
    }

    private boolean sameResource(ItemStack first, ItemStack second) {
        if (buildingBlock(first) && !valuableBlock(first)) return buildingBlock(second) && !valuableBlock(second);
        if (first.getItem() instanceof ArrowItem) return second.getItem() instanceof ArrowItem;
        if (first.getItem() == Items.EGG || first.getItem() == Items.SNOWBALL)
            return second.getItem() == Items.EGG || second.getItem() == Items.SNOWBALL;
        if (first.isFood()) return second.isFood() && second.getItem() != Items.GOLDEN_APPLE
                && second.getItem() != Items.ENCHANTED_GOLDEN_APPLE;
        return first.getItem() == second.getItem();
    }

    private boolean matchesRole(ItemStack stack, Role role) {
        if (empty(stack)) return false;
        Item item = stack.getItem();
        return switch (role) {
            case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> item instanceof ArmorItem armor && armorRole(armor.getEquipmentSlot()) == role;
            case SWORD -> item instanceof SwordItem;
            case WEAPON -> weapon(stack);
            case PICKAXE -> item instanceof PickaxeItem;
            case AXE -> item instanceof AxeItem && !sharpnessAxe(stack)
                    && !(item == Items.GOLDEN_AXE && level(stack, Enchantments.SHARPNESS) > 100);
            case SHOVEL -> item instanceof ShovelItem;
            case HOE -> item instanceof HoeItem;
            case POWER_BOW, PUNCH_BOW, FLAME_BOW -> item instanceof BowItem;
            case CROSSBOW -> item instanceof CrossbowItem;
            case RANGED -> item instanceof BowItem || item instanceof CrossbowItem;
            case BLOCK -> buildingBlock(stack);
            case WATER_BUCKET -> item == Items.WATER_BUCKET;
            case LAVA_BUCKET -> item == Items.LAVA_BUCKET;
            case PEARL -> item == Items.ENDER_PEARL;
            case FIREBALL -> item == Items.FIRE_CHARGE;
            case GAPPLE -> item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE;
            case PROJECTILE -> item == Items.EGG || item == Items.SNOWBALL;
            case ROD -> item instanceof FishingRodItem;
            case FOOD -> stack.isFood() && item != Items.GOLDEN_APPLE && item != Items.ENCHANTED_GOLDEN_APPLE;
            case SHIELD -> item == Items.SHIELD;
            case TRIDENT -> item instanceof TridentItem;
            case ELYTRA -> item == Items.ELYTRA;
            case COMPASS -> item == Items.COMPASS;
        };
    }

    private float score(ItemStack stack, Role role) {
        return switch (role) {
            case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> armorScore(stack);
            case SWORD, WEAPON -> weaponScore(stack);
            case PICKAXE, AXE, SHOVEL, HOE -> toolScore(stack);
            case POWER_BOW -> bowScore(stack, "Power Bow");
            case PUNCH_BOW -> bowScore(stack, "Punch Bow");
            case FLAME_BOW -> bowScore(stack, "Flame Bow");
            case CROSSBOW -> crossbowScore(stack);
            case RANGED -> (stack.getItem() instanceof CrossbowItem
                    ? ("Crossbow".equals(options.bowPriority) ? 1000.0F : 0.0F) + crossbowScore(stack)
                    : ("Crossbow".equals(options.bowPriority) ? 0.0F : 1000.0F) + bowScore(stack, options.bowPriority));
            case GAPPLE -> (stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE ? 1000.0F : 0.0F) + stack.getCount();
            case FOOD -> (stack.getItem().getFood() == null ? 0.0F : stack.getItem().getFood().getHealing()) * 100.0F + stack.getCount();
            case BLOCK, WATER_BUCKET, LAVA_BUCKET, PEARL, FIREBALL, PROJECTILE -> stack.getCount();
            default -> level(stack, Enchantments.UNBREAKING) * 0.1F;
        };
    }

    /** Same kit-aware damage model as ItemArmorScoring, evaluated from the snapshot instead of global mc.player. */
    private float armorScore(ItemStack candidate) {
        if (!(candidate.getItem() instanceof ArmorItem armor)) return -1.0F;
        double defense = armor.getDamageReduceAmount();
        double toughness = armor.getArmorMaterial().getToughness();
        int protection = protection(candidate);
        for (Entry entry : owned.entries) {
            if (entry.canonical < 5 || entry.canonical > 8 || !(entry.stack.getItem() instanceof ArmorItem other)
                    || other.getEquipmentSlot() == armor.getEquipmentSlot()) continue;
            defense += other.getDamageReduceAmount();
            toughness += other.getArmorMaterial().getToughness();
            protection += protection(entry.stack);
        }
        double reduction = options.legacyCombat ? ArmorRating.legacyReduction(defense, protection)
                : ArmorRating.modernReduction(6.0, defense, toughness, protection);
        return (float) Math.round(reduction * 1_000_000.0);
    }

    private int protection(ItemStack stack) {
        int level = level(stack, Enchantments.PROTECTION);
        return options.legacyCombat ? ArmorRating.legacyProtection(level) : level;
    }

    public static float weaponScore(ItemStack stack) {
        if (empty(stack)) return 0.0F;
        double damage = 1.0;
        Collection<AttributeModifier> modifiers = stack.getAttributeModifiers(EquipmentSlotType.MAINHAND).get(Attributes.ATTACK_DAMAGE);
        for (AttributeModifier modifier : modifiers) if (modifier.getOperation() == AttributeModifier.Operation.ADDITION) damage += modifier.getAmount();
        double base = damage;
        for (AttributeModifier modifier : modifiers) if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) damage += base * modifier.getAmount();
        for (AttributeModifier modifier : modifiers) if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) damage *= 1.0 + modifier.getAmount();
        return (float) damage + level(stack, Enchantments.SHARPNESS) * 1.25F + level(stack, Enchantments.FIRE_ASPECT) * 0.01F;
    }

    /** Reference tool preference: material mining speed, then a small Efficiency bonus. */
    public static float toolScore(ItemStack stack) {
        if (empty(stack) || !(stack.getItem() instanceof ToolItem) || sharpnessAxe(stack)) return 0.0F;
        Block sample = stack.getItem() instanceof PickaxeItem ? Blocks.STONE : stack.getItem() instanceof AxeItem ? Blocks.OAK_LOG
                : stack.getItem() instanceof ShovelItem ? Blocks.DIRT : Blocks.NETHER_WART_BLOCK;
        return stack.getDestroySpeed(sample.getDefaultState()) + level(stack, Enchantments.EFFICIENCY) * 0.0075F;
    }

    public static float bowScore(ItemStack stack, String preference) {
        if (empty(stack) || !(stack.getItem() instanceof BowItem)) return 0.0F;
        float power = level(stack, Enchantments.POWER);
        float punch = level(stack, Enchantments.PUNCH);
        float flame = level(stack, Enchantments.FLAME);
        float score = 10.0F + level(stack, Enchantments.INFINITY);
        if ("Punch Bow".equals(preference)) return score + punch + flame + power * 0.1F;
        if ("Flame Bow".equals(preference)) return score + flame * 2.0F + power * 0.1F + punch * 0.1F;
        return score + power + flame + punch * 0.1F;
    }

    public static float crossbowScore(ItemStack stack) {
        if (empty(stack) || !(stack.getItem() instanceof CrossbowItem)) return 0.0F;
        return 10.0F + level(stack, Enchantments.QUICK_CHARGE) + level(stack, Enchantments.MULTISHOT) + level(stack, Enchantments.PIERCING);
    }

    public static boolean sharpnessAxe(ItemStack stack) {
        int sharpness = empty(stack) ? 0 : level(stack, Enchantments.SHARPNESS);
        return !empty(stack) && stack.getItem() instanceof AxeItem && sharpness >= 8 && sharpness < 50;
    }

    public static boolean weapon(ItemStack stack) {
        return !empty(stack) && (stack.getItem() instanceof SwordItem || sharpnessAxe(stack));
    }

    /** Full, safe building cubes; does not initialize Minecraft or consult a world. */
    public static boolean buildingBlock(ItemStack stack) {
        if (empty(stack) || !(stack.getItem() instanceof BlockItem item)) return false;
        Block block = item.getBlock();
        if (block instanceof FallingBlock || block instanceof ContainerBlock || block instanceof CactusBlock
                || block == Blocks.TNT || block == Blocks.COBWEB || block == Blocks.ICE || block == Blocks.PACKED_ICE
                || block == Blocks.BLUE_ICE || block == Blocks.SLIME_BLOCK || block == Blocks.HONEY_BLOCK
                || block == Blocks.PUMPKIN || block == Blocks.CARVED_PUMPKIN || block == Blocks.JACK_O_LANTERN
                || block == Blocks.CRAFTING_TABLE || block == Blocks.NOTE_BLOCK || block == Blocks.JUKEBOX
                || block == Blocks.MAGMA_BLOCK || block == Blocks.SOUL_SAND) return false;
        String path = path(stack.getItem());
        if (path.contains("terracotta") && !path.equals("blue_terracotta") && !path.equals("red_terracotta")) return false;
        return Block.isOpaque(block.getDefaultState().getCollisionShape(EmptyBlockReader.INSTANCE, BlockPos.ZERO));
    }

    private static boolean valuableBlock(ItemStack stack) {
        String path = path(stack.getItem());
        return VALUABLE_BLOCKS.contains(path) || path.endsWith("shulker_box");
    }

    private boolean offhandRole(Role role) {
        return switch (options.offhandMode == null ? "None" : options.offhandMode) {
            case "GApple", "Golden Apple" -> role == Role.GAPPLE;
            case "Projectile" -> role == Role.PROJECTILE;
            case "Fishing Rod" -> role == Role.ROD;
            case "Block" -> role == Role.BLOCK;
            default -> false;
        };
    }

    private boolean enabledRole(Role role) {
        if (role == Role.RANGED) return options.keepArchery;
        if (role == Role.PROJECTILE) return options.keepProjectiles;
        if (role == Role.FOOD) return options.keepFood;
        if (role == Role.PICKAXE || role == Role.AXE || role == Role.SHOVEL || role == Role.HOE)
            return options.tools != Tools.THROW && (role != Role.HOE || options.keepHoes || options.tools == Tools.KEEP);
        return true;
    }

    private int target(Role role) {
        Role layoutRole = role == Role.SWORD ? Role.WEAPON
                : role == Role.CROSSBOW || role == Role.POWER_BOW || role == Role.PUNCH_BOW || role == Role.FLAME_BOW
                ? Role.RANGED : role;
        int value = options.hotbarSlots.getOrDefault(layoutRole, -1);
        return value >= 0 && value < 9 ? value : -1;
    }

    private static Role armorRole(EquipmentSlotType type) {
        return switch (type) {
            case HEAD -> Role.HELMET;
            case CHEST -> Role.CHESTPLATE;
            case LEGS -> Role.LEGGINGS;
            default -> Role.BOOTS;
        };
    }

    private static boolean mainSlot(Entry entry) { return entry.owned && entry.canonical >= 9 && entry.canonical < 45; }
    private static boolean empty(ItemStack stack) { return stack == null || stack.isEmpty(); }
    private static int durability(ItemStack stack) { return stack.getMaxDamage() > 0 ? stack.getMaxDamage() - stack.getDamage() : 0; }
    private static int level(ItemStack stack, net.minecraft.enchantment.Enchantment enchantment) { return EnchantmentHelper.getEnchantmentLevel(enchantment, stack); }

    public static String path(Item item) {
        return Registry.ITEM.getKey(item).getPath().toLowerCase(Locale.ROOT);
    }

    public static List<String> parseList(String value) {
        List<String> entries = new ArrayList<>();
        if (value != null) for (String part : value.split("[,;]+")) {
            String entry = part.trim().toLowerCase(Locale.ROOT);
            if (!entry.isEmpty()) entries.add(entry);
        }
        return entries;
    }

    private static boolean matches(ItemStack stack, String entry) {
        String path = path(stack.getItem());
        int colon = entry.lastIndexOf(':');
        String token = colon < 0 ? entry : entry.substring(colon + 1);
        return token.equals(path) || entry.equals(stack.getDisplayName().getString().toLowerCase(Locale.ROOT));
    }
}

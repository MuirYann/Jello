package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.InputSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.*;
import net.minecraft.network.play.client.CCloseWindowPacket;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.*;
import java.util.function.Predicate;

/** One completed action per update, planned again from the resulting inventory. */
public class InvManager extends Module {
    public static boolean fakeInventoryOpen;
    public static int field23654 = 36;
    public static int field23655 = 37;
    public static int field23656 = 38;
    public static int field23657 = 39;
    public ArrayList<Integer> field23661 = new ArrayList<>();

    private static final EquipmentSlotType[] ARMOR_TYPES = {EquipmentSlotType.HEAD, EquipmentSlotType.CHEST,
            EquipmentSlotType.LEGS, EquipmentSlotType.FEET};
    private static final InventoryPolicy.Role[] ARMOR_ROLES = {InventoryPolicy.Role.HELMET, InventoryPolicy.Role.CHESTPLATE,
            InventoryPolicy.Role.LEGGINGS, InventoryPolicy.Role.BOOTS};
    private static final Item[] REFILL_ITEMS = {Items.END_CRYSTAL, Items.OBSIDIAN, Items.RESPAWN_ANCHOR,
            Items.GLOWSTONE, Items.TOTEM_OF_UNDYING};
    private static final InventoryPolicy.Role[] LAYOUT_ROLES = {InventoryPolicy.Role.WEAPON, InventoryPolicy.Role.BLOCK,
            InventoryPolicy.Role.PICKAXE, InventoryPolicy.Role.AXE, InventoryPolicy.Role.RANGED, InventoryPolicy.Role.WATER_BUCKET,
            InventoryPolicy.Role.PEARL, InventoryPolicy.Role.FIREBALL, InventoryPolicy.Role.GAPPLE, InventoryPolicy.Role.PROJECTILE,
            InventoryPolicy.Role.ROD, InventoryPolicy.Role.SHOVEL, InventoryPolicy.Role.HOE, InventoryPolicy.Role.FOOD};
    private static final String[] LAYOUT_NAMES = {"Sword Slot", "Block Slot", "Pickaxe Slot", "Axe Slot", "Bow Slot",
            "Water Bucket Slot", "Ender Pearl Slot", "Fireball Slot", "Golden Apple Slot", "Projectile Slot", "Rod Slot",
            "Shovel Slot", "Hoe Slot", "Food Slot"};

    private final TimerUtil timer = new TimerUtil();
    private final Random random = new Random();
    private final ItemStack[] refillMemory = new ItemStack[9];
    private boolean fakingInventory;
    private PlayerEntity fakeOwner;
    private int fakeWindowId = -1;
    private int clickCount;
    private double lastDelay;
    private double lastClickX = -1.0;
    private double lastClickY = -1.0;
    private int pendingDelaySlot = -1;
    private double pendingClickDelay;
    private long lastOffhandAt;
    private long lastRefillAt;
    private int lastActionTick = Integer.MIN_VALUE;
    private int useCooldown;

    private enum Kind { SWAP, DROP, MERGE, ARMOR }

    private static final class Action {
        final Kind kind;
        final int source;
        final int target;
        final ItemStack sourceStack;
        final ItemStack targetStack;

        Action(Kind kind, int source, int target) {
            this.kind = kind;
            this.source = source;
            this.target = target;
            sourceStack = mc.player.container.getSlot(source).getStack().copy();
            targetStack = target < 0 ? ItemStack.EMPTY : mc.player.container.getSlot(target).getStack().copy();
        }
    }

    public InvManager() {
        super(ModuleCategory.ITEM, "InvManager", "Keeps the best equipment and maintains your inventory layout");
        registerSetting(new ModeSetting("Mode", "When inventory actions are allowed", 0, "Basic", "OpenInv", "FakeInv"));
        BooleanSetting smartDelay = new BooleanSetting("Smart Delay", "Vary inventory delay by slot distance", false);
        registerSetting(smartDelay);
        NumberSetting<Float> delay = new NumberSetting<Float>("Delay", "Seconds between inventory actions", 0.1F, 0.0F, 1.0F, 0.01F) {
            @Override public boolean isHidden() { return smartDelay.getCurrentValue(); }
        };
        registerSetting(delay);
        smartDelay.addObserver(setting -> delay.notifyObservers());
        registerSetting(new NumberSetting<Float>("Block Cap", "Keep whole building stacks until this count is reached", 256.0F, 0.0F, 1024.0F, 16.0F));
        registerSetting(new ModeSetting("Clean Type", "All also discards unknown non-combat items", 0, "Skywars", "All"));
        registerSetting(new BooleanSetting("Fake Items", "Wait for recently changed slots before moving them", false));
        registerSetting(new BooleanSetting("Cleaner", "Drop junk and surplus items", true));
        registerSetting(new ModeSetting("Sort", "Apply the layout using the entire inventory", 1, "None", "Hotbar"));
        registerSetting(new InputSetting("Sort Custom", "Comma-separated item ids/names for hotbar slots 1 onward", ""));
        registerSetting(new InputSetting("Keep Items", "Comma-separated item ids/names never discarded", ""));
        registerSetting(new BooleanSetting("Sword", "Keep the best sword rather than every sword", true));
        registerSetting(new ModeSetting("Tools", "Keep all tools, keep the best of each type, or discard them", 1, "Keep", "Organize", "Throw"));
        // Retain the old boolean meanings so existing saved configurations still behave as requested.
        registerSetting(new BooleanSetting("Archery", "Discard bows, crossbows and arrows", false));
        registerSetting(new BooleanSetting("Food", "Discard ordinary food; keep golden apples", false));
        registerSetting(new BooleanSetting("Heads", "Discard heads", false));
        registerSetting(new BooleanSetting("Auto Shield", "Use a shield when no other offhand item is selected", false));
        registerSetting(new ModeSetting("Offhand", "Item to keep in the offhand", 0, "None", "Totem", "Crystal", "Shield", "GApple",
                "Golden Apple", "Projectile", "Fishing Rod", "Block"));
        registerSetting(new BooleanSetting("Refill", "Refill compatible hotbar and offhand stacks", false));
        registerSetting(new NumberSetting<Float>("RefillMin", "Refill stacks below this count", 16.0F, 1.0F, 64.0F, 1.0F));
        registerSetting(new BooleanSetting("Auto Armor", "Equip the best armour when the AutoArmor module is disabled", true));
        registerSetting(new BooleanSetting("No Move", "Only manage items while standing still", false));
        registerSetting(new BooleanSetting("Keep Projectiles", "Keep eggs and snowballs up to their cap", true));
        registerSetting(new BooleanSetting("Keep Hoes", "Retain the best hoe in Organize mode", false));
        registerSetting(new ModeSetting("Bow Priority", "Ranged weapon placed in the bow slot", 0, "Crossbow", "Power Bow", "Punch Bow"));
        registerSetting(new NumberSetting<Float>("Arrow Cap", "Maximum arrows before discarding complete surplus stacks", 256.0F, 0.0F, 512.0F, 16.0F));
        registerSetting(new NumberSetting<Float>("Projectile Cap", "Combined eggs and snowballs to keep", 64.0F, 0.0F, 256.0F, 16.0F));
        registerSetting(new NumberSetting<Float>("Water Buckets", "Water buckets to keep", 1.0F, 0.0F, 5.0F, 1.0F));
        registerSetting(new NumberSetting<Float>("Lava Buckets", "Lava buckets to keep", 1.0F, 0.0F, 5.0F, 1.0F));
        registerSetting(new NumberSetting<Float>("Cobweb Cap", "Cobwebs to keep", 64.0F, 0.0F, 640.0F, 16.0F));
        registerSetting(new NumberSetting<Float>("Food Cap", "Ordinary food to keep", 128.0F, 0.0F, 512.0F, 16.0F));
        for (int i = 0; i < LAYOUT_NAMES.length; i++) {
            registerSetting(new NumberSetting<Float>(LAYOUT_NAMES[i], "Hotbar position; 0 disables this category",
                    i < 9 ? (float) i + 1 : 0.0F, 0.0F, 9.0F, 1.0F));
        }
    }

    /** New independent options on every call: ChestStealer may override ignoreJunk safely. */
    public InventoryPolicy.Options getPolicyOptions() {
        InventoryPolicy.Options options = new InventoryPolicy.Options();
        options.swordsOnly = getBooleanValueFromSettingName("Sword");
        String tools = getStringSettingValueByName("Tools");
        options.tools = "Keep".equals(tools) ? InventoryPolicy.Tools.KEEP : "Throw".equals(tools)
                ? InventoryPolicy.Tools.THROW : InventoryPolicy.Tools.BEST;
        options.keepArchery = !getBooleanValueFromSettingName("Archery");
        options.keepFood = !getBooleanValueFromSettingName("Food");
        options.keepHeads = !getBooleanValueFromSettingName("Heads");
        options.keepHoes = getBooleanValueFromSettingName("Keep Hoes");
        options.keepProjectiles = getBooleanValueFromSettingName("Keep Projectiles");
        options.strictJunk = "All".equals(getStringSettingValueByName("Clean Type"));
        options.blockCap = amount("Block Cap", 1024);
        options.arrowCap = amount("Arrow Cap", 512);
        options.projectileCap = amount("Projectile Cap", 256);
        options.waterBucketCap = amount("Water Buckets", 5);
        options.lavaBucketCap = amount("Lava Buckets", 5);
        options.cobwebCap = amount("Cobweb Cap", 640);
        options.foodCap = amount("Food Cap", 512);
        options.keepItems = getStringSettingValueByName("Keep Items");
        options.sortCustom = getStringSettingValueByName("Sort Custom");
        options.bowPriority = getStringSettingValueByName("Bow Priority");
        options.offhandMode = getStringSettingValueByName("Offhand");
        ProtocolVersion version = ProtocolVersion.v1_16_4;
        if (mc == null || mc.getConnection() == null || mc.getConnection().getNetworkManager() != null) {
            ProtocolVersion configured = JelloPortal.getVersion();
            if (configured != null) version = configured;
        }
        options.legacyCombat = version.olderThanOrEqualTo(ProtocolVersion.v1_8);
        options.hotbarSlots.clear();
        if (!"None".equals(getStringSettingValueByName("Sort"))) {
            for (int i = 0; i < LAYOUT_NAMES.length; i++) options.hotbarSlots.put(LAYOUT_ROLES[i], amount(LAYOUT_NAMES[i], 9) - 1);
        } else {
            options.sortCustom = "";
        }
        field23654 = options.hotbarSlots.getOrDefault(InventoryPolicy.Role.WEAPON, -1) + 36;
        field23655 = options.hotbarSlots.getOrDefault(InventoryPolicy.Role.BLOCK, -1) + 36;
        field23656 = options.hotbarSlots.getOrDefault(InventoryPolicy.Role.PICKAXE, -1) + 36;
        field23657 = options.hotbarSlots.getOrDefault(InventoryPolicy.Role.AXE, -1) + 36;
        return options;
    }

    public int preferredHotbarSlot(ItemStack stack) {
        return new InventoryPolicy(getPolicyOptions(), InventoryPolicy.Snapshot.empty()).preferredHotbarSlot(stack);
    }

    public int resolveHotbarSlot(ItemStack stack) { return preferredHotbarSlot(stack); }

    private int amount(String name, int maximum) {
        return Math.max(0, Math.min(maximum, Math.round(getNumberValueBySettingName(name))));
    }

    @Override
    public void onEnable() {
        closeFakeInventory();
        timer.start();
        timer.reset();
        resetState();
    }

    @Override
    public void onDisable() {
        closeFakeInventory();
        resetState();
    }

    @EventTarget
    public void onWorldChange(com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld event) {
        clearFakeInventory();
        resetState();
    }

    private void resetState() {
        lastOffhandAt = lastRefillAt = 0;
        lastActionTick = Integer.MIN_VALUE;
        useCooldown = 0;
        clickCount = 0;
        lastDelay = 0.0;
        lastClickX = lastClickY = -1.0;
        pendingDelaySlot = -1;
        pendingClickDelay = 0.0;
        Arrays.fill(refillMemory, ItemStack.EMPTY);
        field23661.clear();
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        // Always release an owned fake window even when a GUI/mode/world change interrupts work.
        closeFakeInventory();
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.playerController == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.abilities.isCreativeMode || mc.player.openContainer != mc.player.container
                || !mc.player.inventory.getItemStack().isEmpty() || lastActionTick == mc.player.ticksExisted) return;
        if (AutoArmor.field23798) return;
        String mode = getStringSettingValueByName("Mode");
        if ("OpenInv".equals(mode) && !(mc.currentScreen instanceof InventoryScreen)) return;
        if (!(mc.currentScreen == null || mc.currentScreen instanceof InventoryScreen || mc.currentScreen instanceof ChatScreen)) return;
        if (mc.player.isHandActive()) useCooldown = 5;
        else if (useCooldown > 0) useCooldown--;
        if (useCooldown > 0 || getBooleanValueFromSettingName("No Move")
                && (mc.player.moveForward != 0.0F || mc.player.moveStrafing != 0.0F)) return;
        if (!timer.isEnabled()) timer.start();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.container.getSlot(36 + i).getStack();
            if (!stack.isEmpty()) refillMemory[i] = stack.copy();
        }
        // AutoTotem has priority even if its update handler runs later than this one.
        if (enabledModule(AutoTotem.class) && mc.player.container.getSlot(45).getStack().getItem() != Items.TOTEM_OF_UNDYING
                && findSource(stack -> stack.getItem() == Items.TOTEM_OF_UNDYING, 9, 45) >= 0) return;

        InventoryPolicy policy = new InventoryPolicy(getPolicyOptions(), InventoryPolicy.Snapshot.of(mc.player.container.inventorySlots));
        refreshJunk(policy);
        Action action = planOffhand(policy);
        if (action == null) action = planArmor(policy);
        if (action == null) action = planRefill();
        if (action == null) action = planLayout(policy);
        if (action == null && getBooleanValueFromSettingName("Cleaner")) action = planCleanup();
        if (action == null) {
            pendingDelaySlot = -1;
            return;
        }
        if (clickDelayAllows(action.source)) perform(action, "FakeInv".equals(mode));
    }

    private void refreshJunk(InventoryPolicy policy) {
        field23661.clear();
        for (int slot = 9; slot < 45; slot++) {
            if (!mc.player.container.getSlot(slot).getStack().isEmpty() && !policy.shouldKeep(slot)) field23661.add(slot);
        }
    }

    private Action planCleanup() {
        for (int source : field23661) if (canUseSlot(source)) return new Action(Kind.DROP, source, -1);
        return null;
    }

    private Action planLayout(InventoryPolicy policy) {
        for (Map.Entry<Integer, Integer> move : policy.hotbarPlan().entrySet()) {
            int target = 36 + move.getKey();
            int source = move.getValue();
            if (source != target && canUseSlot(source) && canUseSlot(target)) return new Action(Kind.SWAP, source, target);
        }
        return null;
    }

    private Action planArmor(InventoryPolicy policy) {
        if (!getBooleanValueFromSettingName("Auto Armor") || enabledModule(AutoArmor.class)) return null;
        for (int i = 0; i < ARMOR_TYPES.length; i++) {
            int target = 8 - ARMOR_TYPES[i].getIndex();
            ItemStack current = mc.player.container.getSlot(target).getStack();
            if (!canUseSlot(target) || current.getItem() == Items.ELYTRA || EnchantmentHelper.hasBindingCurse(current)) continue;
            int source = policy.bestSlot(ARMOR_ROLES[i]);
            if (source >= 9 && source < 45 && canUseSlot(source)) return new Action(Kind.ARMOR, source, target);
        }
        return null;
    }

    private Action planOffhand(InventoryPolicy policy) {
        if (enabledModule(AutoTotem.class) || System.currentTimeMillis() - lastOffhandAt < 350L) return null;
        String mode = getStringSettingValueByName("Offhand");
        Predicate<ItemStack> matches = offhandPredicate(mode);
        if (matches == null && getBooleanValueFromSettingName("Auto Shield")) matches = stack -> stack.getItem() == Items.SHIELD;
        if (matches == null || !canUseSlot(45)) return null;
        int source;
        if ("Block".equals(mode)) source = policy.bestSlot(InventoryPolicy.Role.BLOCK);
        else if ("GApple".equals(mode) || "Golden Apple".equals(mode)) source = policy.bestSlot(InventoryPolicy.Role.GAPPLE);
        else if ("Projectile".equals(mode)) source = policy.bestSlot(InventoryPolicy.Role.PROJECTILE);
        else if ("Fishing Rod".equals(mode)) source = policy.bestSlot(InventoryPolicy.Role.ROD);
        else source = findSource(matches, 9, 45);
        if (source == 45) source = findSource(matches, 9, 45);
        if (source < 9 || source >= 45 || !canUseSlot(source)) return null;
        ItemStack current = mc.player.container.getSlot(45).getStack();
        ItemStack candidate = mc.player.container.getSlot(source).getStack();
        if (matches.test(current)) {
            if (getBooleanValueFromSettingName("Refill") && current.getCount() < amount("RefillMin", 64)
                    && mergeable(candidate, current) && current.getCount() < current.getMaxStackSize())
                return new Action(Kind.MERGE, source, 45);
            if (current.getItem() == candidate.getItem() && (current.isStackable()
                    ? current.getCount() >= candidate.getCount() : remainingDurability(current) >= remainingDurability(candidate))) return null;
            // Golden apples do not replace an enchanted apple; block/projectile ties keep the current hand.
            if (("GApple".equals(mode) || "Golden Apple".equals(mode)) && current.getItem() == Items.ENCHANTED_GOLDEN_APPLE) return null;
            if (("Block".equals(mode) || "Projectile".equals(mode)) && current.getCount() >= candidate.getCount()) return null;
        }
        return new Action(Kind.SWAP, source, 45);
    }

    private static Predicate<ItemStack> offhandPredicate(String mode) {
        return switch (mode) {
            case "Totem" -> stack -> stack.getItem() == Items.TOTEM_OF_UNDYING;
            case "Crystal" -> stack -> stack.getItem() == Items.END_CRYSTAL;
            case "Shield" -> stack -> stack.getItem() == Items.SHIELD;
            case "GApple", "Golden Apple" -> stack -> stack.getItem() == Items.GOLDEN_APPLE || stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE;
            case "Projectile" -> stack -> stack.getItem() == Items.EGG || stack.getItem() == Items.SNOWBALL;
            case "Fishing Rod" -> stack -> stack.getItem() instanceof FishingRodItem;
            case "Block" -> InventoryPolicy::buildingBlock;
            default -> null;
        };
    }

    private Action planRefill() {
        if (!getBooleanValueFromSettingName("Refill") || System.currentTimeMillis() - lastRefillAt < 250L) return null;
        int minimum = amount("RefillMin", 64);
        for (int target = 36; target < 45; target++) {
            if (!canUseSlot(target)) continue;
            ItemStack current = mc.player.container.getSlot(target).getStack();
            ItemStack remembered = refillMemory[target - 36];
            if (!current.isEmpty() && current.isStackable() && current.getCount() < minimum
                    && current.getCount() < current.getMaxStackSize()) {
                int source = findSource(stack -> mergeable(stack, current), 9, 36);
                if (source >= 0) return new Action(Kind.MERGE, source, target);
            } else if (current.isEmpty() && remembered != null && !remembered.isEmpty() && remembered.isStackable()) {
                int source = findSource(stack -> mergeable(stack, remembered), 9, 36);
                if (source >= 0) return new Action(Kind.SWAP, source, target);
            }
        }
        // Preserve the existing crystal/anchor/obsidian refill extension when its hotbar stack ran out.
        for (Item item : REFILL_ITEMS) {
            if (findSource(stack -> stack.getItem() == item, 36, 45) >= 0) continue;
            int source = findSource(stack -> stack.getItem() == item, 9, 36);
            if (source < 0) continue;
            for (int target = 36; target < 45; target++) {
                if (mc.player.container.getSlot(target).getStack().isEmpty() && canUseSlot(target))
                    return new Action(Kind.SWAP, source, target);
            }
        }
        return null;
    }

    private int findSource(Predicate<ItemStack> predicate, int first, int end) {
        int result = -1;
        for (int slot = first; slot < end; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (stack.isEmpty() || !predicate.test(stack) || !canUseSlot(slot)) continue;
            if (result < 0 || stack.getCount() > mc.player.container.getSlot(result).getStack().getCount()
                    || stack.getCount() == mc.player.container.getSlot(result).getStack().getCount()
                    && remainingDurability(stack) > remainingDurability(mc.player.container.getSlot(result).getStack())) result = slot;
        }
        return result;
    }

    private boolean canUseSlot(int slot) {
        if (!mc.player.container.getSlot(slot).canTakeStack(mc.player)) return false;
        return !getBooleanValueFromSettingName("Fake Items") || Client.getInstance() == null
                || Client.getInstance().slotChangeTracker == null
                || Client.getInstance().slotChangeTracker.method33238(slot) >= 1500L;
    }

    private static boolean mergeable(ItemStack source, ItemStack target) {
        return !source.isEmpty() && !target.isEmpty() && source.isStackable()
                && ItemStack.areItemsEqual(source, target) && ItemStack.areItemStackTagsEqual(source, target);
    }

    private static boolean enabledModule(Class<? extends Module> type) {
        if (Client.getInstance() == null || Client.getInstance().moduleManager == null) return false;
        Module module = Client.getInstance().moduleManager.getModuleByClass(type);
        return module != null && module.isEnabled();
    }

    private void perform(Action action, boolean fakeInv) {
        // Recheck immediately before submitting: the cursor and container must still be ours.
        if (mc.player.openContainer != mc.player.container || !mc.player.inventory.getItemStack().isEmpty()
                || !ItemStack.areItemStacksEqual(mc.player.container.getSlot(action.source).getStack(), action.sourceStack)
                || action.target >= 0 && !ItemStack.areItemStacksEqual(mc.player.container.getSlot(action.target).getStack(), action.targetStack)) return;
        try {
            if (fakeInv && !fakingInventory && !(mc.currentScreen instanceof InventoryScreen)
                    && InvManagerUtil.supportsInventoryOpenStatus()) {
                fakeOwner = mc.player;
                fakeWindowId = mc.player.container.windowId;
                fakingInventory = fakeInventoryOpen = true;
                InvManagerUtil.sendInventoryOpenStatus();
            }
            int window = mc.player.container.windowId;
            lastActionTick = mc.player.ticksExisted;
            switch (action.kind) {
                case DROP -> InvManagerUtil.clickSlot(action.source);
                case SWAP -> InvManagerUtil.clickSlot(window, action.source, action.target == 45 ? 40 : action.target - 36,
                        ClickType.SWAP, mc.player, true);
                case MERGE, ARMOR -> {
                    try {
                        InvManagerUtil.clickSlot(window, action.source, 0, ClickType.PICKUP, mc.player, true);
                        InvManagerUtil.clickSlot(window, action.target, 0, ClickType.PICKUP, mc.player, true);
                    } finally {
                        if (mc.player.openContainer == mc.player.container && mc.player.container.windowId == window
                                && !mc.player.inventory.getItemStack().isEmpty())
                            InvManagerUtil.clickSlot(window, action.source, 0, ClickType.PICKUP, mc.player, true);
                    }
                }
            }
            if (action.target == 45) lastOffhandAt = System.currentTimeMillis();
            if (action.kind == Kind.MERGE || action.kind == Kind.SWAP && action.target >= 36) lastRefillAt = System.currentTimeMillis();
            timer.reset();
            pendingDelaySlot = -1;
            clickCount++;
        } finally {
            // A single owned fake session cannot starve AutoArmor or accidentally close the next chest.
            closeFakeInventory();
        }
    }

    private void closeFakeInventory() {
        try {
            if (fakingInventory && mc.player != null && mc.player == fakeOwner && mc.getConnection() != null
                    && mc.player.openContainer == mc.player.container && mc.player.container.windowId == fakeWindowId
                    && !(mc.currentScreen instanceof InventoryScreen)) {
                InvManagerUtil.flushQueuedWindowClicks();
                mc.getConnection().sendPacket(new CCloseWindowPacket(fakeWindowId));
            }
        } finally {
            clearFakeInventory();
        }
    }

    private void clearFakeInventory() {
        fakingInventory = fakeInventoryOpen = false;
        fakeOwner = null;
        fakeWindowId = -1;
    }

    private boolean clickDelayAllows(int slotIndex) {
        if (!getBooleanValueFromSettingName("Smart Delay")) {
            pendingDelaySlot = -1;
            float delay = getNumberValueBySettingName("Delay");
            return delay <= 0.0F || timer.getElapsedTime() >= delay * 1000.0;
        }
        Slot slot = mc.player.container.getSlot(slotIndex);
        double x = slot.xPos + 8;
        double y = slot.yPos + 8;
        if (mc.currentScreen instanceof InventoryScreen screen) {
            x += screen.getGuiLeft();
            y += screen.getGuiTop();
        }
        if (lastClickX < 0) {
            lastClickX = mc.mouseHelper.getMouseX() * mc.getMainWindow().getScaledWidth() / mc.getMainWindow().getWidth();
            lastClickY = mc.mouseHelper.getMouseY() * mc.getMainWindow().getScaledHeight() / mc.getMainWindow().getHeight();
        }
        if (pendingDelaySlot != slotIndex) {
            double distance = Math.hypot(x - lastClickX, y - lastClickY);
            double raw = Math.max(0.1, 0.05 + 0.08 * Math.log1p(2.0 * distance / 32.0) / Math.log(2.0)
                    + random.nextGaussian() * 0.025 + Math.min(clickCount * 0.003, 0.06));
            pendingClickDelay = lastDelay == 0.0 ? raw : lastDelay * 0.35 + raw * 0.65;
            lastDelay = pendingClickDelay;
            pendingDelaySlot = slotIndex;
        }
        if (timer.getElapsedTime() < pendingClickDelay * 1000.0) return false;
        lastClickX = x;
        lastClickY = y;
        return true;
    }

    private static int remainingDurability(ItemStack stack) {
        return stack.getMaxDamage() > 0 ? stack.getMaxDamage() - stack.getDamage() : 0;
    }

    private static InventoryPolicy compatibilityPolicy() {
        Module module = Client.getInstance() == null || Client.getInstance().moduleManager == null ? null
                : Client.getInstance().moduleManager.getModuleByClass(InvManager.class);
        InventoryPolicy.Options options = module instanceof InvManager manager ? manager.getPolicyOptions() : new InventoryPolicy.Options();
        return new InventoryPolicy(options, mc.player == null ? InventoryPolicy.Snapshot.empty()
                : InventoryPolicy.Snapshot.of(mc.player.container.inventorySlots));
    }

    private static boolean sameOrBetterThanOwned(ItemStack candidate, InventoryPolicy.Role role) {
        if (candidate == null || candidate.isEmpty()) return false;
        InventoryPolicy policy = compatibilityPolicy();
        int best = policy.bestSlot(role);
        if (best < 0 || mc.player == null) return true;
        ItemStack other = mc.player.container.getSlot(best).getStack();
        if (other == candidate) return true;
        float score = role == InventoryPolicy.Role.WEAPON ? calculateItemDamageBonus(candidate) : method16445(candidate);
        float otherScore = role == InventoryPolicy.Role.WEAPON ? calculateItemDamageBonus(other) : method16445(other);
        int compare = Float.compare(score, otherScore);
        return compare > 0 || compare == 0 && remainingDurability(candidate) > remainingDurability(other);
    }

    // Compatibility entry points used by other modules and older integrations.
    public static boolean method16431(ItemStack stack) {
        return InventoryPolicy.weapon(stack) && sameOrBetterThanOwned(stack, InventoryPolicy.Role.WEAPON);
    }

    public static float calculateItemDamageBonus(ItemStack stack) {
        return stack == null || stack.isEmpty() || !(stack.getItem() instanceof SwordItem || stack.getItem() instanceof ToolItem)
                ? 0.0F : InventoryPolicy.weaponScore(stack) - 1.0F;
    }

    public static int method16437(Item item) {
        if (mc.player == null) return 0;
        int count = 0;
        for (int slot = 0; slot <= 45; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (!stack.isEmpty() && stack.getItem() == item) count += stack.getCount();
        }
        return count;
    }

    public static boolean method16442(ItemStack stack) {
        return stack != null && stack.getItem() instanceof PickaxeItem && sameOrBetterThanOwned(stack, InventoryPolicy.Role.PICKAXE);
    }

    public static boolean isHoe(ItemStack stack) {
        return stack != null && stack.getItem() instanceof HoeItem && sameOrBetterThanOwned(stack, InventoryPolicy.Role.HOE);
    }

    public static boolean method16444(ItemStack stack) {
        return stack != null && stack.getItem() instanceof AxeItem && sameOrBetterThanOwned(stack, InventoryPolicy.Role.AXE);
    }

    public static float method16445(ItemStack stack) { return InventoryPolicy.toolScore(stack); }
    public ArrayList<Integer> method16435() { return field23661; }
}

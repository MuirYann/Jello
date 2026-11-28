package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.InputSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.*;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.util.registry.Registry;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

   
                                     
  
                                                                                              
                                                                                                 
                                                                                              
                                                                                                
                                                               
  
                                                                                              
                                                                                                  
                                                                                                           
   
public class InvManager extends Module {
    public static boolean fakeInventoryOpen;
    public static int field23654 = 36;
    public static int field23655 = 37;
    public static int field23656 = 38;
    public static int field23657 = 39;
    public ArrayList<Integer> field23661 = new ArrayList<Integer>();

    private static final Set<String> JUNK = new HashSet<>(Arrays.asList(
            "stick", "string", "feather", "flint", "bowl", "seeds", "wheat_seeds",
            "beetroot_seeds", "pumpkin_seeds", "melon_seeds", "sapling", "dead_bush",
            "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "oxeye_daisy",
            "cornflower", "lily_of_the_valley", "brown_mushroom", "red_mushroom",
            "glass_bottle", "leather", "paper", "sugar", "gunpowder", "snowball", "egg",
            "clay_ball", "brick", "nether_brick", "nether_wart", "spider_eye",
            "fermented_spider_eye", "poisonous_potato", "rotten_flesh", "bone", "bone_meal",
            "ink_sac", "cocoa_beans", "dye", "yellow_dye", "red_dye", "green_dye",
            "lapis_lazuli", "quartz", "prismarine_shard", "prismarine_crystals",
            "nautilus_shell", "heart_of_the_sea", "name_tag", "lead", "bucket",
            "piston", "sticky_piston", "dropper", "dispenser", "hopper", "rail",
            "minecart", "boat", "cake", "cookie", "torch", "redstone_torch", "lever",
            "tripwire_hook", "button", "stone_button", "wooden_button", "pressure_plate"
    ));

    private static final Set<String> VALUABLE_BLOCKS = new HashSet<>(Arrays.asList(
            "obsidian", "crying_obsidian", "ancient_debris", "netherite_block", "diamond_block",
            "emerald_block", "gold_block", "iron_block", "lapis_block", "redstone_block",
            "coal_block", "quartz_block", "ender_chest", "enchanting_table", "anvil",
            "beacon", "respawn_anchor", "shulker_box", "white_shulker_box", "orange_shulker_box",
            "magenta_shulker_box", "light_blue_shulker_box", "yellow_shulker_box",
            "lime_shulker_box", "pink_shulker_box", "gray_shulker_box", "light_gray_shulker_box",
            "cyan_shulker_box", "purple_shulker_box", "blue_shulker_box", "brown_shulker_box",
            "green_shulker_box", "red_shulker_box", "black_shulker_box"
    ));

    private final TimerUtil timer = new TimerUtil();
    private final Random random = new Random();
    private boolean fakingInventory;
    private int clickCount;
    private double lastDelay;
    private double lastClickX = -1.0;
    private double lastClickY = -1.0;
    private static final double FITTS_A = 0.05;
    private static final double FITTS_B = 0.08;
    private static final double FITTS_W = 32.0;

    /** Materials a CPVP hotbar is expected to keep topped up. */
    private static final Item[] REFILL_ITEMS = new Item[]{
            Items.END_CRYSTAL, Items.OBSIDIAN, Items.RESPAWN_ANCHOR, Items.GLOWSTONE, Items.TOTEM_OF_UNDYING
    };

    private long lastOffhandAt;
    private long lastRefillAt;

    public InvManager() {
        super(ModuleCategory.ITEM, "InvManager", "Cleans junk and sorts the hotbar by category");
        this.registerSetting(new ModeSetting("Mode", "How items are moved", 0, "Basic", "OpenInv", "FakeInv"));
        BooleanSetting smartDelaySetting = new BooleanSetting("Smart Delay", "Use human-like delays based on mouse distance", false);
        this.registerSetting(smartDelaySetting);
        NumberSetting<Float> delaySetting = new NumberSetting<Float>("Delay", "Inventory click delay", 0.1F, 0.01F, 1.0F, 0.01F) {
            @Override
            public boolean isHidden() {
                return smartDelaySetting.getCurrentValue();
            }
        };
        this.registerSetting(delaySetting);
        smartDelaySetting.addObserver(setting -> delaySetting.notifyObservers());

        this.registerSetting(new NumberSetting<Float>("Block Cap", "Maximum placeable blocks to keep", 150.0F, 0.0F, 512.0F, 10.0F));
        this.registerSetting(new ModeSetting("Clean Type", "Junk cleaning scope", 0, "Skywars", "All"));
        this.registerSetting(new BooleanSetting("Fake Items", "Bypass recently changed slots", false));
        this.registerSetting(new BooleanSetting("Cleaner", "Drop junk from the inventory", true));
        this.registerSetting(new ModeSetting("Sort", "Hotbar sort order (weapons, blocks, food...)", 0, "None", "Hotbar"));
        this.registerSetting(new InputSetting("Sort Custom", "Comma-separated item ids/names placed first", ""));
        this.registerSetting(new InputSetting("Keep Items", "Comma-separated item ids/names that are never dropped", ""));
        this.registerSetting(new BooleanSetting("Sword", "Keep only the best sword as weapon", true));
        this.registerSetting(new ModeSetting("Tools", "How tools are handled", 0, "Keep", "Organize", "Throw"));
        this.registerSetting(new BooleanSetting("Archery", "Drop bows and arrows", true));
        this.registerSetting(new BooleanSetting("Food", "Drop food (golden apples are always kept)", false));
        this.registerSetting(new BooleanSetting("Heads", "Drop heads", false));
        this.registerSetting(new BooleanSetting("Auto Shield", "Keep a shield in the offhand", false));
        this.registerSetting(new ModeSetting("Offhand", "Item kept in the offhand", 0, "None", "Totem", "Crystal", "Shield", "GApple"));
        this.registerSetting(new BooleanSetting("Refill", "Top up hotbar stacks from the inventory", false));
        this.registerSetting(new NumberSetting<Float>("RefillMin", "Minimum hotbar count before a refill", 16.0F, 1.0F, 64.0F, 1.0F));
    }

    @Override
    public void onEnable() {
        if (!this.timer.isEnabled()) {
            this.timer.start();
        }
        this.fakingInventory = false;
        fakeInventoryOpen = false;
        this.resetHumanState();
    }

    @Override
    public void onDisable() {
        this.fakingInventory = false;
        fakeInventoryOpen = false;
    }

    private void resetHumanState() {
        this.clickCount = 0;
        this.lastDelay = 0.0;
        this.lastClickX = -1.0;
        this.lastClickY = -1.0;
    }

    private double computeSmartDelay(double dist) {
        double indexOfDifficulty = Math.log(1.0 + (2.0 * dist / FITTS_W)) / Math.log(2);
        double fitts = FITTS_A + FITTS_B * indexOfDifficulty;
        double noise = this.random.nextGaussian() * 0.025;
        double hesitation = this.random.nextDouble() < 0.08 ? this.random.nextDouble() * 0.12 : 0.0;
        double fatigue = Math.min((double) this.clickCount * 0.003, 0.06);
        double raw = Math.max(0.1, fitts + noise + hesitation + fatigue);
        double smoothed = this.lastDelay == 0.0 ? raw : this.lastDelay * 0.35 + raw * 0.65;
        this.lastDelay = smoothed;
        return smoothed;
    }

    private boolean checkSmartDelay(int slot) {
        if (!this.getBooleanValueFromSettingName("Smart Delay")) {
            float delay = this.getNumberValueBySettingName("Delay");
            return delay <= 0.0F || (double) this.timer.getElapsedTime() >= (double) delay * 1000.0D;
        }

        double targetX;
        double targetY;
        if (mc.currentScreen instanceof InventoryScreen) {
            InventoryScreen screen = (InventoryScreen) mc.currentScreen;
            targetX = screen.getGuiLeft() + slot % 9 * 18 + 8;
            targetY = screen.getGuiTop() + (slot / 9 - 1) * 18 + 8;
        } else {
            targetX = slot % 9 * 18 + 8;
            targetY = (slot / 9 - 1) * 18 + 8;
        }

        if (this.lastClickX == -1.0) {
            this.lastClickX = (double) mc.mouseHelper.getMouseX() * (double) mc.getMainWindow().getScaledWidth() / (double) mc.getMainWindow().getWidth();
            this.lastClickY = (double) mc.mouseHelper.getMouseY() * (double) mc.getMainWindow().getScaledHeight() / (double) mc.getMainWindow().getHeight();
        }

        double dist = Math.sqrt(Math.pow(targetX - this.lastClickX, 2.0) + Math.pow(targetY - this.lastClickY, 2.0));
        double delay = this.computeSmartDelay(dist);
        if ((double) this.timer.getElapsedTime() < delay * 1000.0) {
            return false;
        }

        this.lastClickX = targetX;
        this.lastClickY = targetY;
        return true;
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.player.container == null) {
            return;
        }
        if (!this.timer.isEnabled()) {
            this.timer.start();
        }
        if (AutoArmor.field23798) {
            return;
        }

        String mode = this.getStringSettingValueByName("Mode");
        if ("OpenInv".equals(mode) && !(mc.currentScreen instanceof InventoryScreen)) {
            return;
        }
        if (!(mc.currentScreen == null || mc.currentScreen instanceof InventoryScreen || mc.currentScreen instanceof ChatScreen)) {
            return;
        }

        if (mc.currentScreen instanceof InventoryScreen) {
            this.fakingInventory = false;
            fakeInventoryOpen = false;
        }

        boolean fakeInv = "FakeInv".equals(mode);
        boolean acted = false;

        if (this.getBooleanValueFromSettingName("Cleaner")) {
            acted = this.dropOne(fakeInv);
        }

        if (!acted && !"None".equals(this.getStringSettingValueByName("Sort"))) {
            acted = this.sortHotbar(fakeInv);
        }

        if (!acted) {
            acted = this.refillOffhand(fakeInv);
        }

        if (!acted) {
            acted = this.refillHotbar(fakeInv);
        }

        if (!acted && this.fakingInventory) {
            InvManagerUtil.flushQueuedWindowClicks();
            mc.getConnection().sendPacket(new CCloseWindowPacket(mc.player.container.windowId));
            this.fakingInventory = false;
            fakeInventoryOpen = false;
        }
    }

    private boolean dropOne(boolean fakeInv) {
        if (!mc.player.inventory.getItemStack().isEmpty()) {
            return false;
        }
        for (int slot = 9; slot < 45; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (stack.isEmpty() || !this.shouldDrop(stack, slot)) {
                continue;
            }
            if (this.getBooleanValueFromSettingName("Fake Items")
                    && Client.getInstance().slotChangeTracker.method33238(slot) < 1500L) {
                continue;
            }
            if (!this.checkSmartDelay(slot)) {
                return false;
            }
            if (this.sendOpenInventory(fakeInv)) {
                return true;
            }
            InvManagerUtil.clickSlot(slot);
            this.timer.reset();
            this.clickCount++;
            return true;
        }
        return false;
    }

       
                                                                                            
                                                                                             
       
    private boolean shouldDrop(ItemStack stack, int slot) {
        if (stack.isEmpty()) {
            return false;
        }

        Item item = stack.getItem();
        String path = registryPath(item);
        String display = stack.getDisplayName().getString().toLowerCase(Locale.ROOT);

        if (this.matchesList(this.getStringSettingValueByName("Keep Items"), path, display)) {
            return false;
        }

                                                     
        if (item == Items.ELYTRA || item == Items.TOTEM_OF_UNDYING || item == Items.END_CRYSTAL
                || item == Items.ENCHANTED_GOLDEN_APPLE || item == Items.GOLDEN_APPLE
                || item == Items.ENDER_PEARL || item == Items.ENDER_EYE
                || item == Items.WATER_BUCKET || item == Items.LAVA_BUCKET
                || item == Items.MILK_BUCKET || item == Items.SADDLE
                || item == Items.NAME_TAG || item == Items.EXPERIENCE_BOTTLE) {
            return false;
        }

        if (item == Items.SHIELD && this.getBooleanValueFromSettingName("Auto Shield")) {
            return false;
        }

        if (item instanceof PotionItem) {
            return InvManagerUtil.hasNegativePotionEffects(stack);
        }

        if (item instanceof BlockItem) {
            BlockItem blockItem = (BlockItem) item;
            if (BlockUtil.blocksToNotPlace.contains(blockItem.getBlock())) {
                return true;
            }
            if (this.method16436() > (int) this.getNumberValueBySettingName("Block Cap")
                    && !VALUABLE_BLOCKS.contains(path)) {
                return true;
            }
            return false;
        }

        if (InvManagerUtil.isArmorForSlot(stack, EquipmentSlotType.HEAD)
                || InvManagerUtil.isArmorForSlot(stack, EquipmentSlotType.CHEST)
                || InvManagerUtil.isArmorForSlot(stack, EquipmentSlotType.LEGS)
                || InvManagerUtil.isArmorForSlot(stack, EquipmentSlotType.FEET)) {
            if (item == Items.ELYTRA) {
                return false;
            }
            EquipmentSlotType type = typeForArmor(stack);
            return type != null && !this.isBestArmorForSlot(stack, slot, type);
        }

        if (item instanceof SwordItem) {
            if (!this.getBooleanValueFromSettingName("Sword")) {
                return false;
            }
            return !this.isBestSword(stack, slot);
        }

        if (item instanceof ToolItem) {
            String toolsMode = this.getStringSettingValueByName("Tools");
            if ("Throw".equals(toolsMode)) {
                return true;
            }
            if ("Organize".equals(toolsMode)) {
                return !this.isBestTool(stack, slot);
            }
            return false;
        }

        if (item instanceof BowItem || item instanceof ArrowItem) {
            return this.getBooleanValueFromSettingName("Archery");
        }

        if (stack.isFood() && this.getBooleanValueFromSettingName("Food")) {
            return item.getFood() != Foods.GOLDEN_APPLE;
        }

        if (item instanceof SkullItem && this.getBooleanValueFromSettingName("Heads")) {
            return true;
        }

        if (JUNK.contains(path) || JUNK.contains(display) || display.contains("(right click)")
                || display.contains("(clique direito)") || display.contains("(click derecho)")
                || display.contains("§k||")) {
            return true;
        }

                                                                                                     
                                                                                               
        return false;
    }

    private EquipmentSlotType typeForArmor(ItemStack stack) {
        for (EquipmentSlotType type : new EquipmentSlotType[]{EquipmentSlotType.HEAD, EquipmentSlotType.CHEST,
                EquipmentSlotType.LEGS, EquipmentSlotType.FEET}) {
            if (InvManagerUtil.isArmorForSlot(stack, type)) {
                return type;
            }
        }
        return null;
    }

    private boolean isBestArmorForSlot(ItemStack stack, int slot, EquipmentSlotType type) {
        float score = InvManagerUtil.getArmorScore(stack, type);
        if (score < 0.0F) {
            return false;
        }

        int bestSlot = slot;
        float bestScore = score;
        int bestDurability = remainingDurability(stack);
        int bestPriority = slotPriority(slot);
        for (int otherSlot = 5; otherSlot < 45; otherSlot++) {
            ItemStack other = mc.player.container.getSlot(otherSlot).getStack();
            if (other == stack || other.isEmpty() || !InvManagerUtil.isArmorForSlot(other, type)) {
                continue;
            }
            float otherScore = InvManagerUtil.getArmorScore(other, type);
            int otherDurability = remainingDurability(other);
            int otherPriority = slotPriority(otherSlot);
            if (otherScore > bestScore
                    || otherScore == bestScore && otherDurability > bestDurability
                    || otherScore == bestScore && otherDurability == bestDurability
                    && (otherPriority < bestPriority || otherPriority == bestPriority && otherSlot < bestSlot)) {
                bestSlot = otherSlot;
                bestScore = otherScore;
                bestDurability = otherDurability;
                bestPriority = otherPriority;
            }
        }
        return slot == bestSlot;
    }

    private boolean isBestSword(ItemStack stack, int slot) {
        float score = calculateItemDamageBonus(stack);
        int bestSlot = slot;
        float bestScore = score;
        int bestDurability = remainingDurability(stack);
        int bestPriority = slotPriority(slot);
        for (int otherSlot = 9; otherSlot < 45; otherSlot++) {
            ItemStack other = mc.player.container.getSlot(otherSlot).getStack();
            if (other == stack || other.isEmpty() || !(other.getItem() instanceof SwordItem)) {
                continue;
            }
            float otherScore = calculateItemDamageBonus(other);
            int otherDurability = remainingDurability(other);
            int otherPriority = slotPriority(otherSlot);
            if (otherScore > bestScore
                    || otherScore == bestScore && otherDurability > bestDurability
                    || otherScore == bestScore && otherDurability == bestDurability
                    && (otherPriority < bestPriority || otherPriority == bestPriority && otherSlot < bestSlot)) {
                bestSlot = otherSlot;
                bestScore = otherScore;
                bestDurability = otherDurability;
                bestPriority = otherPriority;
            }
        }
        return slot == bestSlot;
    }

    private boolean isBestTool(ItemStack stack, int slot) {
        if (!(stack.getItem() instanceof ToolItem)) {
            return false;
        }
        float score = method16445(stack);
        int bestSlot = slot;
        float bestScore = score;
        int bestDurability = remainingDurability(stack);
        int bestPriority = slotPriority(slot);
        for (int otherSlot = 9; otherSlot < 45; otherSlot++) {
            ItemStack other = mc.player.container.getSlot(otherSlot).getStack();
            if (other == stack || other.isEmpty()) {
                continue;
            }
            if (other.getItem().getClass() != stack.getItem().getClass()) {
                continue;
            }
            float otherScore = method16445(other);
            int otherDurability = remainingDurability(other);
            int otherPriority = slotPriority(otherSlot);
            if (otherScore > bestScore
                    || otherScore == bestScore && otherDurability > bestDurability
                    || otherScore == bestScore && otherDurability == bestDurability
                    && (otherPriority < bestPriority || otherPriority == bestPriority && otherSlot < bestSlot)) {
                bestSlot = otherSlot;
                bestScore = otherScore;
                bestDurability = otherDurability;
                bestPriority = otherPriority;
            }
        }
        return slot == bestSlot;
    }

                                                                                              
    private static int slotPriority(int slot) {
        if (slot >= 5 && slot <= 8) {
            return 0;
        }
        if (slot >= 36 && slot <= 44) {
            return 1;
        }
        return 2;
    }

    private static int remainingDurability(ItemStack stack) {
        return stack.getMaxDamage() > 0 ? stack.getMaxDamage() - stack.getDamage() : 0;
    }

    private boolean sendOpenInventory(boolean fakeInv) {
        if (fakeInv && !this.fakingInventory && !(mc.currentScreen instanceof InventoryScreen)) {
            mc.getConnection().sendPacket(new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY));
            this.fakingInventory = true;
            fakeInventoryOpen = true;
            return true;
        }
        return false;
    }

       
                                                                                               
                                                                                                 
       
    private boolean sortHotbar(boolean fakeInv) {
        if (!mc.player.inventory.getItemStack().isEmpty()) {
            return false;
        }
        List<ItemStack> desired = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.container.getSlot(36 + i).getStack();
            if (!stack.isEmpty()) {
                desired.add(stack.copy());
            }
        }

        final List<String> custom = this.parseList(this.getStringSettingValueByName("Sort Custom"));
        desired.sort((first, second) -> {
            int rank = Integer.compare(this.sortRank(first, custom), this.sortRank(second, custom));
            if (rank != 0) {
                return rank;
            }
            return first.getDisplayName().getString().compareToIgnoreCase(second.getDisplayName().getString());
        });

                                                                                              
                                                                                             
        if (!this.hotbarNeedsSort(desired)) {
            return !this.fakingInventory;
        }

        if (this.sendOpenInventory(fakeInv)) {
            return true;
        }

        for (int target = 0; target < desired.size(); target++) {
            ItemStack wanted = desired.get(target);
            ItemStack current = mc.player.container.getSlot(36 + target).getStack();
            if (ItemStack.areItemStacksEqual(current, wanted)) {
                continue;
            }

            int source = -1;
            for (int i = 0; i < 9; i++) {
                if (i != target && ItemStack.areItemStacksEqual(mc.player.container.getSlot(36 + i).getStack(), wanted)) {
                    source = i;
                    break;
                }
            }
            if (source < 0) {
                continue;
            }
            if (!this.checkSmartDelay(36 + source)) {
                return false;
            }

            InvManagerUtil.clickSlot(36 + source, target);
            this.timer.reset();
            this.clickCount++;
            return true;
        }

        return false;
    }

    private boolean hotbarNeedsSort(List<ItemStack> desired) {
        for (int i = 0; i < 9; i++) {
            ItemStack current = mc.player.container.getSlot(36 + i).getStack();
            if (i >= desired.size()) {
                if (!current.isEmpty()) {
                    return true;
                }
            } else if (current.isEmpty() || current.getItem() != desired.get(i).getItem()) {
                return true;
            }
        }
        return false;
    }

    private int sortRank(ItemStack stack, List<String> custom) {
        int customIndex = this.customIndex(stack, custom);
        if (customIndex >= 0) {
            return -1000 + customIndex;
        }

        Item item = stack.getItem();
        if (item instanceof SwordItem || item instanceof AxeItem || item instanceof TridentItem) {
            return 0;
        }
        if (item instanceof BlockItem) {
            return 1;
        }
        if (stack.isFood()) {
            return 2;
        }
        if (item instanceof PotionItem) {
            return 3;
        }
        if (item instanceof BowItem || item instanceof ArrowItem) {
            return 4;
        }
        if (item instanceof ToolItem) {
            return 5;
        }
        return 6;
    }

    private int customIndex(ItemStack stack, List<String> custom) {
        String path = registryPath(stack.getItem());
        String display = stack.getDisplayName().getString().toLowerCase(Locale.ROOT);
        for (int i = 0; i < custom.size(); i++) {
            if (this.matchesEntry(custom.get(i), path, display)) {
                return i;
            }
        }
        return -1;
    }

    private boolean matchesList(String setting, String path, String display) {
        for (String entry : this.parseList(setting)) {
            if (this.matchesEntry(entry, path, display)) {
                return true;
            }
        }
        return false;
    }

       
                                                                                         
                                                                                   
                                                                      
       
    private boolean matchesEntry(String entry, String path, String display) {
        if (entry == null || entry.isEmpty()) {
            return false;
        }
        String normalized = entry;
        int colon = normalized.lastIndexOf(':');
        if (colon >= 0) {
            normalized = normalized.substring(colon + 1);
        }
        return normalized.equals(path) || entry.equals(path) || entry.equals(display);
    }

    private List<String> parseList(String value) {
        List<String> entries = new ArrayList<>();
        if (value == null || value.trim().isEmpty()) {
            return entries;
        }
        for (String part : value.split("[,;]+")) {
            String entry = part.trim().toLowerCase(Locale.ROOT);
            if (entry.isEmpty()) {
                continue;
            }
                                                                                              
                                                                                          
            entries.add(entry);
            for (String token : entry.split("\\s+")) {
                if (!token.isEmpty() && !token.equals(entry)) {
                    entries.add(token);
                }
            }
        }
        return entries;
    }

    private static String registryPath(Item item) {
        try {
            return Registry.ITEM.getKey(item).getPath();
        } catch (Throwable ignored) {
            return item.getName().getString().toLowerCase(Locale.ROOT);
        }
    }

    public static boolean method16431(ItemStack var0) {
        if (var0 == null || var0.isEmpty()) {
            return false;
        }
        float damage = calculateItemDamageBonus(var0);
        Module module = Client.getInstance().moduleManager.getModuleByClass(InvManager.class);
        boolean swordsOnly = module == null || module.getBooleanValueFromSettingName("Sword");

        for (int slot = 9; slot < 45; slot++) {
            ItemStack other = mc.player.container.getSlot(slot).getStack();
            if (other.isEmpty() || other == var0) {
                continue;
            }
            if (calculateItemDamageBonus(other) > damage
                    && (other.getItem() instanceof SwordItem || !swordsOnly)) {
                return false;
            }
        }
        return var0.getItem() instanceof SwordItem || !swordsOnly;
    }

    public static float calculateItemDamageBonus(ItemStack itemStack) {
        if (itemStack == null || itemStack.isEmpty()) {
            return 0.0F;
        }
        float damage = 0.0F;
        Item item = itemStack.getItem();
        if (item instanceof ToolItem toolItem) {
            damage += (float) toolItem.getMaxDamage();
        }
        if (item instanceof SwordItem swordItem) {
            damage += swordItem.getAttackDamage();
        }
        return damage + (float) EnchantmentHelper.getEnchantmentLevel(Enchantments.SHARPNESS, itemStack) * 1.25F
                + (float) EnchantmentHelper.getEnchantmentLevel(Enchantments.FIRE_ASPECT, itemStack) * 0.01F;
    }

    public static int method16437(Item itemIn) {
        int count = 0;
        for (int slot = 0; slot < 45; slot++) {
            if (mc.player.container.getSlot(slot).getHasStack()) {
                ItemStack itemStack = mc.player.container.getSlot(slot).getStack();
                if (itemStack.getItem() == itemIn) {
                    count += itemStack.getCount();
                }
            }
        }
        return count;
    }

    public static boolean method16442(ItemStack stack) {
        return stack.getItem() instanceof PickaxeItem && isBestToolClass(stack, PickaxeItem.class);
    }

    public static boolean isHoe(ItemStack stack) {
        return stack.getItem() instanceof HoeItem && isBestToolClass(stack, HoeItem.class);
    }

    public static boolean method16444(ItemStack stack) {
        return stack.getItem() instanceof AxeItem && isBestToolClass(stack, AxeItem.class);
    }

    private static boolean isBestToolClass(ItemStack stack, Class<?> toolClass) {
        float score = method16445(stack);
        for (int slot = 9; slot < 45; slot++) {
            ItemStack other = mc.player.container.getSlot(slot).getStack();
            if (other.isEmpty() || other == stack || !toolClass.isInstance(other.getItem())) {
                continue;
            }
            if (method16445(other) > score) {
                return false;
            }
        }
        return true;
    }

    public static float method16445(ItemStack stack) {
        Item item = stack.getItem();
        if (!(item instanceof ToolItem toolItem)) {
            return 0.0F;
        }

        float speed;
        if (item instanceof PickaxeItem) {
            speed = toolItem.getDestroySpeed(stack, Blocks.STONE.getDefaultState());
        } else if (item instanceof AxeItem) {
            speed = toolItem.getDestroySpeed(stack, Blocks.OAK_LOG.getDefaultState());
        } else if (item instanceof HoeItem) {
            speed = toolItem.getDestroySpeed(stack, Blocks.DIRT.getDefaultState());
        } else if (item instanceof ShovelItem) {
            speed = toolItem.getDestroySpeed(stack, Blocks.DIRT.getDefaultState());
        } else {
            return 1.0F;
        }

        if (item.getName().getString().toLowerCase(Locale.ROOT).contains("gold")) {
            speed -= 5.0F;
        }
        speed += (float) ((double) EnchantmentHelper.getEnchantmentLevel(Enchantments.EFFICIENCY, stack) * 0.0075);
        speed += (float) EnchantmentHelper.getEnchantmentLevel(Enchantments.UNBREAKING, stack) / 100.0F;
        return speed;
    }

    public ArrayList<Integer> method16435() {
        return this.field23661;
    }

    // ------------------------------------------------------------------ offhand / refill

    /**
     * Keeps the chosen item in the offhand. Container slot 45 is the offhand; a SWAP click with button 40 moves
     * the source stack into it and the previous offhand item back to the source slot in one packet.
     */
    private boolean refillOffhand(boolean fakeInv) {
        if (mc.player == null) {
            return false;
        }
        Item wanted = offhandItem(this.getStringSettingValueByName("Offhand"));
        if (wanted == null) {
            return false;
        }
        ItemStack off = mc.player.container.getSlot(45).getStack();
        if (!off.isEmpty() && off.getItem() == wanted) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastOffhandAt < 350L) {
            return false;
        }
        int source = this.findSlot(wanted, 9, 45);
        if (source < 0) {
            return false;
        }
        if (this.sendOpenInventory(fakeInv)) {
            return true;
        }
        InvManagerUtil.clickSlot(mc.player.container.windowId, source, 40, ClickType.SWAP, mc.player, true);
        this.lastOffhandAt = now;
        return true;
    }

    /**
     * Tops up crystal, obsidian, anchor, glowstone and totem stacks in the hotbar. Only main-inventory stacks are
     * moved, so a half-used hotbar stack is never shuffled around for no reason.
     */
    private boolean refillHotbar(boolean fakeInv) {
        if (!this.getBooleanValueFromSettingName("Refill") || mc.player == null) {
            return false;
        }
        int minimum = (int) this.getNumberValueBySettingName("RefillMin");
        long now = System.currentTimeMillis();
        if (now - this.lastRefillAt < 250L) {
            return false;
        }

        for (Item item : REFILL_ITEMS) {
            if (this.countInRange(item, 36, 45) >= minimum) {
                continue;
            }
            int source = this.findSlot(item, 9, 36);
            if (source < 0) {
                continue;
            }
            if (this.sendOpenInventory(fakeInv)) {
                return true;
            }
            InvManagerUtil.clickSlot(mc.player.container.windowId, source, 0, ClickType.QUICK_MOVE, mc.player, true);
            this.lastRefillAt = now;
            return true;
        }
        return false;
    }

    private static Item offhandItem(String mode) {
        switch (mode) {
            case "Totem":
                return Items.TOTEM_OF_UNDYING;
            case "Crystal":
                return Items.END_CRYSTAL;
            case "Shield":
                return Items.SHIELD;
            case "GApple":
                return Items.ENCHANTED_GOLDEN_APPLE;
            default:
                return null;
        }
    }

    private int findSlot(Item item, int from, int to) {
        for (int slot = from; slot < to; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (!stack.isEmpty() && stack.getItem() == item) {
                return slot;
            }
        }
        return -1;
    }

    private int countInRange(Item item, int from, int to) {
        int count = 0;
        for (int slot = from; slot < to; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (!stack.isEmpty() && stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private int method16436() {
        int total = 0;
        for (int slot = 0; slot < 45; slot++) {
            if (!mc.player.container.getSlot(slot).getHasStack()) {
                continue;
            }
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (stack.getItem() instanceof BlockItem
                    && !BlockUtil.blocksToNotPlace.contains(((BlockItem) stack.getItem()).getBlock())) {
                total += stack.getCount();
            }
        }
        return total;
    }
}

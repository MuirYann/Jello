package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import team.sdhq.eventBus.annotations.EventTarget;

/** Mending keeps running from the start threshold until the configured stop threshold. */
public class AutoEXP extends Module {
    public static AutoEXP instance;
    private final NumberSetting<Float> delay, durability, stopAt, bottlesPer;
    private final BooleanSetting down, onlyBroken, usingPause, onlyGround, mendHands, inventory, autoDisable;
    private final Chronometer timer = new Chronometer(1_000_000L);
    private boolean repairing;
    private int lastThrowTick = Integer.MIN_VALUE;

    public AutoEXP() {
        super(ModuleCategory.COMBAT, "AutoEXP", "Throws experience bottles to repair gear");
        registerSetting(delay = new NumberSetting<>("Delay", "Milliseconds between throws", 60.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(durability = new NumberSetting<>("Durability", "Begin mending at this remaining durability percent", 20.0F, 1.0F, 100.0F, 1.0F));
        registerSetting(stopAt = new NumberSetting<>("StopAt", "Continue until all mending gear reaches this percent", 90.0F, 1.0F, 100.0F, 1.0F));
        registerSetting(bottlesPer = new NumberSetting<>("BottlesPer", "Bottles per throw batch", 1.0F, 1.0F, 16.0F, 1.0F));
        registerSetting(down = new BooleanSetting("Down", "Aim down while throwing", true));
        registerSetting(onlyBroken = new BooleanSetting("OnlyBroken", "Only throw when gear needs repair", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only throw while on ground", true));
        registerSetting(mendHands = new BooleanSetting("MendHands", "Include held mending tools", true));
        registerSetting(inventory = new BooleanSetting("InventorySwap", "Temporarily borrow bottles from the inventory", true));
        registerSetting(autoDisable = new BooleanSetting("AutoDisable", "Disable after repair or when bottles run out", false));
        instance = this;
    }

    @Override public void onEnable() { reset(); }
    @Override public void onDisable() { reset(); }
    @EventTarget public void onWorldChange(EventLoadWorld event) { reset(); }

    private void reset() {
        repairing = false;
        lastThrowTick = Integer.MIN_VALUE;
        timer.rewind(-1_000_000L);
    }

    @EventTarget public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.playerController == null
                || mc.getConnection() == null || mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.openContainer != mc.player.container || !mc.player.inventory.getItemStack().isEmpty()) return;
        if ((usingPause.getCurrentValue() && mc.player.isHandActive())
                || (onlyGround.getCurrentValue() && !mc.player.isOnGround())
                || lastThrowTick == mc.player.ticksExisted) return;

        if (onlyBroken.getCurrentValue()) {
            float start = durability.getCurrentValue();
            float stop = Math.max(start, stopAt.getCurrentValue());
            if (!repairing && needsRepair(start, true)) repairing = true;
            if (!repairing || !needsRepair(stop, false)) {
                boolean finished = repairing;
                repairing = false;
                if (finished && autoDisable.getCurrentValue()) setEnabled(false);
                return;
            }
        }
        if (!timer.hasPassed(delay.getCurrentValue().longValue())) return;

        Hand hand = mc.player.getHeldItemOffhand().getItem() == Items.EXPERIENCE_BOTTLE
                ? Hand.OFF_HAND : Hand.MAIN_HAND;
        int old = mc.player.inventory.currentItem;
        int slot = hand == Hand.OFF_HAND ? old : InventorySwitch.findItem(Items.EXPERIENCE_BOTTLE);
        boolean borrowed = false;
        if (slot == -1 && inventory.getCurrentValue() && !InventorySwitch.isSwapPending()) {
            int source = InventorySwitch.findItemContainerSlot(Items.EXPERIENCE_BOTTLE);
            if (source >= 9 && source < 36 && InventorySwitch.canSwapInventory()) {
                InventorySwitch.silentSwap(source, old);
                borrowed = InventorySwitch.isSwapPending();
                if (borrowed) slot = old;
            }
        }
        if (slot == -1) {
            if (autoDisable.getCurrentValue()) setEnabled(false);
            return;
        }
        float pitch = mc.player.rotationPitch;
        try {
            if (hand == Hand.MAIN_HAND) InventorySwitch.switchToSlot(slot);
            if (down.getCurrentValue()) {
                Rotations.look(mc.player.rotationYaw, 90.0F, false);
                // The protocol bridge may emit an additional full move in processRightClick.
                mc.player.rotationPitch = 90.0F;
            }
            int limit = Math.min(bottlesPer.getCurrentValue().intValue(), mc.player.getHeldItem(hand).getCount());
            for (int i = 0; i < limit; i++) {
                if (!mc.playerController.processRightClick(mc.player, mc.world, hand).isSuccessOrConsume()) break;
                lastThrowTick = mc.player.ticksExisted;
            }
            if (lastThrowTick == mc.player.ticksExisted) {
                mc.player.swingArm(hand);
                timer.reset();
            }
        } finally {
            mc.player.rotationPitch = pitch;
            if (borrowed) InventorySwitch.swapBack();
            InventorySwitch.switchToSlot(old);
        }
    }

    private boolean needsRepair(float percent, boolean inclusive) {
        for (ItemStack stack : mc.player.inventory.armorInventory) {
            if (needsRepair(stack, percent, inclusive)) return true;
        }
        return mendHands.getCurrentValue() && (needsRepair(mc.player.getHeldItemMainhand(), percent, inclusive)
                || needsRepair(mc.player.getHeldItemOffhand(), percent, inclusive));
    }

    private static boolean needsRepair(ItemStack stack, float percent, boolean inclusive) {
        if (stack.isEmpty() || !stack.isDamageable() || stack.getDamage() <= 0
                || EnchantmentHelper.getEnchantmentLevel(Enchantments.MENDING, stack) <= 0) return false;
        double remaining = 100.0D * (stack.getMaxDamage() - stack.getDamage()) / stack.getMaxDamage();
        return inclusive ? remaining <= percent : remaining < percent;
    }
}

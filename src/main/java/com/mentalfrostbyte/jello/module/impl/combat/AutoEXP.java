package com.mentalfrostbyte.jello.module.impl.combat;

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

public class AutoEXP extends Module {

    public static AutoEXP instance;

    private final NumberSetting<Float> delay;
    private final NumberSetting<Float> durability;
    private final BooleanSetting down;
    private final BooleanSetting onlyBroken;
    private final BooleanSetting usingPause;
    private final BooleanSetting onlyGround;

    private final Chronometer timer = new Chronometer(1_000_000L);

    public AutoEXP() {
        super(ModuleCategory.COMBAT, "AutoEXP", "Throws experience bottles to repair gear");

        registerSetting(delay = new NumberSetting<>("Delay", "Milliseconds between throws", 60.0F, 0.0F, 100.0F, 1.0F));
        registerSetting(durability = new NumberSetting<>("Durability", "Throw once the worst mending piece drops below this percent", 20.0F, 1.0F, 100.0F, 1.0F));
        registerSetting(down = new BooleanSetting("Down", "Aim down while throwing", true));
        registerSetting(onlyBroken = new BooleanSetting("OnlyBroken", "Only throw when gear needs repair", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only throw while on ground", true));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null || mc.currentScreen != null || mc.player.isSpectator()) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (onlyGround.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (!timer.hasPassed((long) (float) delay.getCurrentValue())) {
            return;
        }

        int slot = findExpSlot();
        if (slot == -1) {
            return;
        }
        if (onlyBroken.getCurrentValue() && !needsRepair()) {
            return;
        }

        throwExp(slot);
    }

    private void throwExp(int slot) {
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }
        if (down.getCurrentValue()) {
            Rotations.look(mc.player.rotationYaw, 88.0F);
        }
        mc.playerController.processRightClick(mc.player, mc.world, Hand.MAIN_HAND);
        mc.player.swingArm(Hand.MAIN_HAND);
        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }
        timer.reset();
    }

    private boolean needsRepair() {
        float threshold = (float) durability.getCurrentValue();
        for (ItemStack stack : mc.player.inventory.armorInventory) {
            if (stack.isEmpty() || stack.getMaxDamage() == 0) {
                continue;
            }
            if (EnchantmentHelper.getEnchantmentLevel(Enchantments.MENDING, stack) <= 0) {
                continue;
            }
            float remaining = (float) (stack.getMaxDamage() - stack.getDamage()) / (float) stack.getMaxDamage() * 100.0F;
            if (remaining <= threshold) {
                return true;
            }
        }
        return false;
    }

    private int findExpSlot() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == Items.EXPERIENCE_BOTTLE) {
                return i;
            }
        }
        return -1;
    }
}

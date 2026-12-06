package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import team.sdhq.eventBus.annotations.EventTarget;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;


public class AutoTotem extends Module {
    public int previousSlot = -1;
    private int lastEquipTick = Integer.MIN_VALUE;

    public AutoTotem() {
        super(ModuleCategory.ITEM, "AutoTotem", "Automatically equips a totem in your second hand");
    }

    @Override
    public void onEnable() {
        this.lastEquipTick = Integer.MIN_VALUE;
    }

    @Override
    public void onDisable() {
        this.lastEquipTick = Integer.MIN_VALUE;
        this.previousSlot = -1;
    }

    @EventTarget
    public void onWorldChange(com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld event) {
        this.lastEquipTick = Integer.MIN_VALUE;
    }

    @EventTarget
    public void onTick(EventUpdate var1) {
        this.equipTotem();
    }

    @EventTarget
    public void onUpdate(EventMotion var1) {
        if (!var1.isPre()) {
            this.equipTotem();
        }
    }

    @Override
    public String getFormattedName() {
        return this.getName();
    }

    public void equipTotem() {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.playerController == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.abilities.isCreativeMode || mc.player.openContainer != mc.player.container
                || !mc.player.inventory.getItemStack().isEmpty()
                || this.lastEquipTick == mc.player.ticksExisted) {
            return;
        }
        ItemStack offHandItem = mc.player.getItemStackFromSlot(EquipmentSlotType.OFFHAND);
        if (offHandItem.getItem() == Items.TOTEM_OF_UNDYING) {
            return;
        }
        int totemSlot = InvManagerUtil.findItemSlot(Items.TOTEM_OF_UNDYING);
        if (totemSlot < 9 || totemSlot > 44) {
            return;
        }
        // SWAP button 40 is the offhand in 1.16. One transaction leaves the cursor untouched
        // and returns the previous offhand item to the source slot, including a full inventory.
        this.lastEquipTick = mc.player.ticksExisted;
        InvManagerUtil.clickSlot(mc.player.container.windowId, totemSlot, 40, ClickType.SWAP, mc.player, true);
    }
}

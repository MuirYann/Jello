package com.mentalfrostbyte.jello.module.impl.movement.phase;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import net.minecraft.item.Items;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Pearl phase: throws an ender pearl into the block column the player stands in, so the teleport lands inside the
 * wall instead of in front of it. The aim point is the centre of the block below the feet, snapped towards the
 * nearest horizontal cell centre, which is the geometry the original pearl-phase trick relies on.
 */
public class PearlPhase extends Module {

    private final BooleanSetting visual;
    private final NumberSetting<Float> yOffset;

    public PearlPhase() {
        super(ModuleCategory.MOVEMENT, "Pearl", "Throws a pearl into the block under you to clip through walls");

        this.registerSetting(visual = new BooleanSetting("Visual", "Turn the camera towards the throw point", false));
        this.registerSetting(yOffset = new NumberSetting<>("YOffset", "Aim height below the feet", 0.5F, 0.1F, 1.0F, 0.05F));
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || !event.isPre() || mc.player == null || mc.getConnection() == null) {
            return;
        }
        if (this.throwPearl()) {
            this.toggle();
        }
    }

    private boolean throwPearl() {
        double x = mc.player.getPosX();
        double y = mc.player.getPosY();
        double z = mc.player.getPosZ();

        double snappedX = MathHelper.clamp(
                closest(x, Math.floor(x) + 0.241D, Math.floor(x) + 0.759D) - x, -0.2D, 0.2D);
        double snappedZ = MathHelper.clamp(
                closest(z, Math.floor(z) + 0.241D, Math.floor(z) + 0.759D) - z, -0.2D, 0.2D);
        Vector3d aim = new Vector3d(x + snappedX, y - this.yOffset.getCurrentValue(), z + snappedZ);

        int previous = mc.player.inventory.currentItem;
        boolean holding = mc.player.getHeldItemMainhand().getItem() == Items.ENDER_PEARL;
        if (!holding) {
            int hotbar = InventorySwitch.findItem(Items.ENDER_PEARL);
            int container = hotbar == -1 ? InventorySwitch.findItemContainerSlot(Items.ENDER_PEARL) : -1;
            if (hotbar != -1) {
                InventorySwitch.switchToSlot(hotbar);
            } else if (container != -1) {
                InventorySwitch.silentSwap(container, previous);
            } else {
                return false;
            }
        }

        Rotations.look(aim, this.visual.getCurrentValue());
        mc.getConnection().sendPacket(new CPlayerTryUseItemPacket(Hand.MAIN_HAND));

        if (!holding) {
            if (InventorySwitch.isSwapPending()) {
                InventorySwitch.swapBack();
            } else {
                InventorySwitch.switchToSlot(previous);
            }
        }
        return true;
    }

    private static double closest(double value, double low, double high) {
        return value - low < high - value ? low : high;
    }
}

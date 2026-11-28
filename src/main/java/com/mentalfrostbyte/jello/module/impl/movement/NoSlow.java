package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSlowDown;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.util.game.player.combat.CombatUtil;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.util.Hand;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Removes the walk slowdown the client applies while a hand is active.
 *
 * <p>1.16.5 scales the movement input down to 0.2 inside {@code ClientPlayerEntity.livingTick}, which is what
 * {@link EventSlowDown} exposes; cancelling it restores full speed. The modes below only add the packet-level
 * refresh some servers want on top of that, and the sprint flag has to be re-applied because vanilla clears it
 * whenever an item is in use.</p>
 */
public class NoSlow extends Module {

    private final BooleanSetting sprint;
    private final BooleanSetting shields;
    private final BooleanSetting refresh;
    private final BooleanSetting airStrict;

    private boolean blocking;
    private boolean shiftPressed;
    private long lastRefreshAt;

    public NoSlow() {
        super(ModuleCategory.MOVEMENT, "NoSlow", "Removes the slowdown from items, shields and sword blocking");

        this.registerSetting(new ModeSetting("Mode", "NoSlow bypass", 0, "Vanilla", "NCP", "Grim", "None"));
        this.registerSetting(sprint = new BooleanSetting("Sprint", "Keep sprinting while an item is in use", false));
        this.registerSetting(shields = new BooleanSetting("Shields", "Also remove the shield slowdown", true));
        this.registerSetting(refresh = new BooleanSetting("Refresh", "Re-send the held slot while slowed (NCP)", true));
        this.registerSetting(airStrict = new BooleanSetting("AirStrict", "Hold the shift packet while using an item in the air", false));
    }

    @EventTarget
    public void onSlowDown(EventSlowDown event) {
        if (!this.isEnabled() || mc.player == null) {
            return;
        }
        if (this.mode().equals("None")) {
            return;
        }
        if (!this.shields.getCurrentValue() && mc.player.getActiveItemStack().getItem() instanceof ShieldItem) {
            return;
        }
        event.cancelled = true;
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || mc.player == null || mc.getConnection() == null) {
            return;
        }

        boolean using = mc.player.isHandActive();
        boolean ncp = this.mode().equals("NCP");
        boolean grim = this.mode().equals("Grim");
        boolean sword = mc.player.getHeldItemMainhand().getItem() instanceof SwordItem;
        boolean aura = Client.getInstance().moduleManager.getModuleByClass(KillAura.class).isEnabled2();

        if (!event.isPre()) {
            if (this.sprint.getCurrentValue() && using && !mc.player.isSneaking()
                    && mc.player.movementInput.moveForward > 0.0F) {
                mc.player.setSprinting(true);
            }

            if (ncp && this.refresh.getCurrentValue() && using) {
                long now = System.currentTimeMillis();
                if (now - this.lastRefreshAt >= 100L) {
                    this.lastRefreshAt = now;
                    mc.getConnection().sendPacket(new CHeldItemChangePacket(mc.player.inventory.currentItem));
                }
            }

            if (grim && using) {
                mc.getConnection().sendPacket(new CPlayerTryUseItemPacket(Hand.OFF_HAND));
            }

            if (this.airStrict.getCurrentValue()) {
                if (using && !mc.player.isOnGround() && !mc.player.isPassenger() && !this.shiftPressed) {
                    this.shiftPressed = true;
                    mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.PRESS_SHIFT_KEY));
                } else if ((!using || mc.player.isOnGround()) && this.shiftPressed) {
                    this.shiftPressed = false;
                    mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.RELEASE_SHIFT_KEY));
                }
            }
            return;
        }

        // Sword bridging for NCP: block is actually taken so the server sees an active hand, then dropped as soon
        // as the key is released or the aura takes over the hand.
        if (ncp && !aura && sword && mc.gameSettings.keyBindUseItem.isKeyDown()) {
            if (!this.blocking) {
                CombatUtil.block();
                this.blocking = true;
            }
        } else if (this.blocking) {
            CombatUtil.unblock();
            this.blocking = false;
        }
    }

    @Override
    public void onDisable() {
        if (this.blocking) {
            CombatUtil.unblock();
            this.blocking = false;
        }
        if (this.shiftPressed) {
            if (mc.player != null && mc.getConnection() != null) {
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.RELEASE_SHIFT_KEY));
            }
            this.shiftPressed = false;
        }
        this.lastRefreshAt = 0L;
    }

    private String mode() {
        return this.getStringSettingValueByName("Mode");
    }
}

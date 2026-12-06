/*
 * Control/Freeze and basic Boost behavior adapted from LiquidBounce ElytraFlyModeStatic/Boost,
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Bounce and the existing Jello inventory/rocket controls are retained.
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.util.Hand;

import team.sdhq.eventBus.annotations.EventTarget;










public class ElytraFly extends Module {

    private final ModeSetting mode;
    private final BooleanSetting autoStart;
    private final BooleanSetting autoEquip;
    private final BooleanSetting replaceChest;
    private final BooleanSetting onlyAir;
    private final BooleanSetting firework;
    private final NumberSetting<Float> fireworkDelay;
    private final BooleanSetting fireworkPitch;
    private final NumberSetting<Float> speed;
    private final NumberSetting<Float> maxSpeed;
    private final BooleanSetting speedLimit;
    private final NumberSetting<Float> upFactor;
    private final NumberSetting<Float> downFactor;
    private final NumberSetting<Float> boost;
    private final NumberSetting<Float> bouncePitch;
    private final BooleanSetting noDrag;

    private final Chronometer equipTimer = new Chronometer(1_000_000L);
    private final Chronometer startTimer = new Chronometer(1_000_000L);
    private final Chronometer fireworkTimer = new Chronometer(1_000_000L);

    private boolean fireworkPitchTick;
    private boolean toGoControl;
    private float toGoYaw;
    private double toGoDistance;
    private double toGoDeltaY;

    /** Temporary route input; it does not alter the user's flight mode or camera. */
    public void setToGoControl(float yaw, double distance, double deltaY) {
        this.toGoControl = true;
        this.toGoYaw = yaw;
        this.toGoDistance = Math.max(0.0D, distance);
        this.toGoDeltaY = deltaY;
    }

    public void clearToGoControl() {
        this.toGoControl = false;
    }


    private long equipPendingSince;
    private int equipFailures;
    private long equipBlockedUntil;

    public ElytraFly() {
        super(ModuleCategory.MOVEMENT, "ElytraFly", "Elytra flight with real velocity control");

        this.registerSetting(mode = new ModeSetting("Mode", "Flight shape", 0,
                "Control", "Boost", "Bounce", "Freeze"));
        this.registerSetting(autoStart = new BooleanSetting("AutoStart", "Recast flight while falling", true));
        this.registerSetting(autoEquip = new BooleanSetting("AutoEquip", "Wear an elytra from the inventory", true));
        this.registerSetting(replaceChest = new BooleanSetting("ReplaceChest", "Swap out a worn chestplate", true));
        this.registerSetting(onlyAir = new BooleanSetting("OnlyAir", "Only touch the chest slot while airborne", true));
        this.registerSetting(firework = new BooleanSetting("Firework", "Boost with rockets while moving", false));
        this.registerSetting(fireworkDelay = new NumberSetting("FireworkDelay", "Milliseconds between rockets", 1000.0F, 100.0F, 5000.0F, 50.0F));
        this.registerSetting(fireworkPitch = new BooleanSetting("FireworkPitch", "Look up for the rocket tick", true));
        this.registerSetting(speed = new NumberSetting("Speed", "Horizontal target speed", 1.0F, 0.1F, 10.0F, 0.1F));
        this.registerSetting(maxSpeed = new NumberSetting("MaxSpeed", "Horizontal speed cap", 2.5F, 0.1F, 10.0F, 0.1F));
        this.registerSetting(speedLimit = new BooleanSetting("SpeedLimit", "Apply MaxSpeed", true));
        this.registerSetting(upFactor = new NumberSetting("Up", "Vertical speed while jumping", 1.0F, 0.0F, 4.0F, 0.05F));
        this.registerSetting(downFactor = new NumberSetting("Down", "Vertical speed while sneaking", 1.0F, 0.1F, 4.0F, 0.05F));
        this.registerSetting(boost = new NumberSetting("Boost", "Forward push per tick (Boost mode)", 1.0F, 0.1F, 4.0F, 0.1F));
        this.registerSetting(bouncePitch = new NumberSetting("BouncePitch", "Nose angle in Bounce mode", 88.0F, 40.0F, 90.0F, 1.0F));
        this.registerSetting(noDrag = new BooleanSetting("NoDrag", "Skip the vanilla drag term", false));

        this.startTimer.reset();
        this.fireworkTimer.reset();
    }

    @Override
    public void onEnable() {
        if (!this.isEnabled() || mc.player == null) {
            return;
        }
        this.fireworkPitchTick = false;
        this.equipPendingSince = 0L;
        if (this.autoEquip.getCurrentValue()) {
            this.tryEquipElytra(false);
        }
    }

    @Override
    public void onDisable() {
        this.fireworkPitchTick = false;
        this.clearToGoControl();
    }

    @EventTarget
    public void onInput(com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput event) {
        if (this.isEnabled() && this.canOperate() && !this.toGoControl && "Bounce".equals(this.mode.getCurrentValue())) {
            event.jumping = true;
        }
    }



    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }
        if (this.autoEquip.getCurrentValue()) {
            this.tryEquipElytra(false);
        }

        if (!this.canOperate() || this.toGoControl) {
            this.fireworkTimer.reset();
            return;
        }
        if ("Bounce".equals(this.mode.getCurrentValue())) {
            if (!mc.player.isOnGround() && !mc.player.isElytraFlying() && this.startTimer.hasPassed(300L)) {
                this.startTimer.reset();
                this.sendStart();
            }
            return;
        }

        if (!mc.player.isElytraFlying()) {
            this.fireworkTimer.reset();
            if (this.autoStart.getCurrentValue() && this.wearsElytra()
                    && !mc.player.isOnGround() && mc.player.getMotion().y < 0.0D
                    && this.startTimer.hasPassed(500L)) {
                this.startTimer.reset();
                this.sendStart();
            }
            return;
        }

        if (this.firework.getCurrentValue()
                && this.fireworkTimer.hasPassed(this.fireworkDelay.getCurrentValue().longValue())
                && MovementUtil.isMoving()
                && !mc.player.isHandActive()) {
            this.fireworkTimer.reset();
            this.useFirework();
        }
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || mc.player == null || !event.isPre() || this.toGoControl) {
            return;
        }
        if ("Bounce".equals(this.mode.getCurrentValue()) && mc.player.isElytraFlying()) {
            event.setPitch(this.bouncePitch.getCurrentValue());
            return;
        }
        if (this.fireworkPitchTick) {
            this.fireworkPitchTick = false;
            if (this.fireworkPitch.getCurrentValue()) {
                event.setPitch(-90.0F);
            }
        }
    }

    @EventTarget
    public void onMove(EventMove event) {
        if (!this.isEnabled() || !this.canOperate() || !mc.player.isElytraFlying()) {
            return;
        }
        if (this.toGoControl) {
            double horizontalSpeed = Math.min(this.toGoDistance, this.speed.getCurrentValue());
            if (this.speedLimit.getCurrentValue()) horizontalSpeed = Math.min(horizontalSpeed, this.maxSpeed.getCurrentValue());
            double radians = Math.toRadians(this.toGoYaw);
            double x = -Math.sin(radians) * horizontalSpeed;
            double z = Math.cos(radians) * horizontalSpeed;
            double y = Math.max(-this.downFactor.getCurrentValue(), Math.min(this.upFactor.getCurrentValue(), this.toGoDeltaY));
            event.setX(x);
            event.setY(y);
            event.setZ(z);
            mc.player.setMotion(x, y, z);
            return;
        }
        String currentMode = this.mode.getCurrentValue();
        if ("Bounce".equals(currentMode)) {
            return;
        }
        double x = event.getX();
        double y = event.getY();
        double z = event.getZ();
        if ("Boost".equals(currentMode)) {
            if (MovementUtil.isMoving()) {
                // LB Boost steers the current move and adds velocity along the look direction.
                var horizontal = com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.strafe(
                        x, z, mc.player.rotationYaw, mc.player.movementInput.moveForward,
                        mc.player.movementInput.moveStrafe, Math.max(Math.hypot(x, z), this.speed.getCurrentValue()), 1.0);
                double acceleration = this.boost.getCurrentValue() / 100.0;
                var look = mc.player.getLookVec();
                x = horizontal.x() + look.x * acceleration;
                y += look.y * acceleration;
                z = horizontal.z() + look.z * acceleration;
            }
            if (mc.player.movementInput.jump != mc.player.movementInput.sneaking) {
                y += mc.player.movementInput.jump ? this.upFactor.getCurrentValue() : -this.downFactor.getCurrentValue();
            }
        } else {
            // Control and Freeze retain their configuration names and use LB's Static direct movement.
            var horizontal = com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.strafe(
                    x, z, mc.player.rotationYaw, mc.player.movementInput.moveForward,
                    mc.player.movementInput.moveStrafe, this.speed.getCurrentValue(), 1.0);
            x = horizontal.x();
            z = horizontal.z();
            y = com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.vertical(
                    mc.player.movementInput.jump, mc.player.movementInput.sneaking,
                    this.upFactor.getCurrentValue(), this.downFactor.getCurrentValue(), 0.0);
            if ("Freeze".equals(currentMode) && !MovementUtil.isMoving()) {
                x = y = z = 0.0;
            }
        }
        if (this.noDrag.getCurrentValue()) {
            // Vanilla 1.16 applies 0.99/0.98/0.99 before EventMove; compensate each matching axis.
            x /= (double) 0.99F;
            y /= (double) 0.98F;
            z /= (double) 0.99F;
        }
        if (this.speedLimit.getCurrentValue()) {
            var capped = com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.cap(x, z, this.maxSpeed.getCurrentValue());
            x = capped.x();
            z = capped.z();
        }
        event.setX(x);
        event.setY(y);
        event.setZ(z);
        mc.player.setMotion(x, y, z);
    }

    



    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }
        if (!(event.packet instanceof SEntityVelocityPacket)) {
            return;
        }
        SEntityVelocityPacket velocityPacket = (SEntityVelocityPacket) event.packet;
        Entity entity = mc.world.getEntityByID(velocityPacket.getEntityID());
        if (!(entity instanceof FireworkRocketEntity)) {
            return;
        }
        FireworkRocketEntity rocket = (FireworkRocketEntity) entity;
        if (rocket.getBoostedEntity() == null || rocket.getBoostedEntity().getEntityId() != mc.player.getEntityId()) {
            return;
        }
        mc.player.setMotion(
                mc.player.getMotion().x + (double) velocityPacket.motionX / 8000.0D,
                mc.player.getMotion().y + (double) velocityPacket.motionY / 8000.0D,
                mc.player.getMotion().z + (double) velocityPacket.motionZ / 8000.0D);
    }



    private boolean wearsElytra() {
        return mc.player != null && mc.player.inventory.armorInventory.get(2).getItem() == Items.ELYTRA
                && net.minecraft.item.ElytraItem.isUsable(mc.player.inventory.armorInventory.get(2));
    }

    private boolean canOperate() {
        return mc.player != null && this.wearsElytra() && !mc.player.isPassenger()
                && !mc.player.abilities.isFlying && !mc.player.isInWater() && !mc.player.isInLava()
                && !mc.player.isPotionActive(net.minecraft.potion.Effects.LEVITATION);
    }

    private void sendStart() {
        if (!this.isEnabled() || mc.player == null || mc.getConnection() == null) {
            return;
        }
        mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.START_FALL_FLYING));
        mc.player.setFlag(7, true);
    }

    private void useFirework() {
        int slot = InvManagerUtil.getSlotWithMaxItemCount(Items.FIREWORK_ROCKET);
        if (slot < 0 || mc.getConnection() == null) {
            return;
        }
        int previous = mc.player.inventory.currentItem;
        boolean switched = slot != previous;
        if (switched) {
            mc.getConnection().sendPacket(new CHeldItemChangePacket(slot));
        }
        mc.getConnection().sendPacket(new CPlayerTryUseItemPacket(Hand.MAIN_HAND));
        if (switched) {
            mc.getConnection().sendPacket(new CHeldItemChangePacket(previous));
        }
        this.fireworkPitchTick = true;
    }

    









    private void tryEquipElytra(boolean force) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }

        ItemStack chest = mc.player.inventory.armorInventory.get(2);
        if (chest.getItem() == Items.ELYTRA) {
            this.equipPendingSince = 0L;
            this.equipFailures = 0;
            return;
        }

        long now = System.currentTimeMillis();
        if (this.equipPendingSince != 0L) {
            if (now - this.equipPendingSince < 800L) {
                return;
            }
            this.equipPendingSince = 0L;
            this.equipFailures++;
            this.equipBlockedUntil = now + (this.equipFailures >= 3 ? 3000L : 500L);
            return;
        }
        if (now < this.equipBlockedUntil) {
            return;
        }
        if (!force && this.onlyAir.getCurrentValue() && mc.player.isOnGround()) {
            return;
        }
        if (!chest.isEmpty() && !this.replaceChest.getCurrentValue()) {
            return;
        }
        if (!this.equipTimer.hasPassed(400L)) {
            return;
        }

        if (mc.currentScreen != null || mc.player.openContainer.windowId != 0) {
            return;
        }
        if (!mc.player.inventory.getItemStack().isEmpty()) {
            return;
        }

        int elytraSlot = InventorySwitch.findItemContainerSlot(Items.ELYTRA);
        if (elytraSlot == -1) {
            return;
        }
        this.equipTimer.reset();

        int windowId = mc.player.openContainer.windowId;
        int chestSlot = 6;
        mc.playerController.windowClick(windowId, elytraSlot, 0, ClickType.PICKUP, mc.player);
        mc.playerController.windowClick(windowId, chestSlot, 0, ClickType.PICKUP, mc.player);
        mc.playerController.windowClick(windowId, elytraSlot, 0, ClickType.PICKUP, mc.player);

        this.equipPendingSince = now;
    }
}

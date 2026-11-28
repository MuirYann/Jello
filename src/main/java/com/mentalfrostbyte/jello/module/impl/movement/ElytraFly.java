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
import net.minecraft.util.math.MathHelper;

import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Elytra flight in four shapes, all driven from the move event so the server sees one consistent velocity.
 *
 * <p>{@code Control} replaces the old hardcoded {-0.071, 6.3F} lift with a real vector: the horizontal target is
 * the pressed direction at {@code Speed}, blended into the current momentum, then optionally capped by
 * {@code MaxSpeed}. Pitch is left to the player. {@code Boost} adds forward velocity each tick.
 * {@code Bounce} keeps the ground hop alive (jump held, takeoff recast, nose down) for anti-cheat that expects
 * a wingsuit. {@code Freeze} holds altitude and kills drift when nothing is pressed.</p>
 */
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
    private boolean bounceLatch;

    /** Non zero while an equip click sequence is waiting for the server to confirm it. */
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
        if (mc.player == null) {
            return;
        }
        this.fireworkPitchTick = false;
        this.equipPendingSince = 0L;
        this.tryEquipElytra(true);
        if (mc.player.isOnGround()) {
            mc.player.setMotion(mc.player.getMotion().x, 0.3994F, mc.player.getMotion().z);
        }
    }

    @Override
    public void onDisable() {
        this.fireworkPitchTick = false;
        if ("Bounce".equals(this.mode.getCurrentValue())) {
            mc.gameSettings.keyBindJump.setPressed(false);
        }
    }

    // ------------------------------------------------------------------ tick

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (this.autoEquip.getCurrentValue()) {
            this.tryEquipElytra(false);
        }

        if ("Bounce".equals(this.mode.getCurrentValue())) {
            this.bounceLatch = true;
            mc.gameSettings.keyBindJump.setPressed(true);
            if (!mc.player.isElytraFlying() && this.wearsElytra() && this.startTimer.hasPassed(300L)) {
                this.startTimer.reset();
                this.sendStart();
            }
            return;
        }

        // Release the held jump exactly once when leaving Bounce, instead of swallowing normal jumps every tick.
        if (this.bounceLatch) {
            this.bounceLatch = false;
            mc.gameSettings.keyBindJump.setPressed(false);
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
        if (mc.player == null) {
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
        if (mc.player == null) {
            return;
        }
        if (!this.wearsElytra() || !mc.player.isElytraFlying()) {
            return;
        }

        String currentMode = this.mode.getCurrentValue();
        if ("Bounce".equals(currentMode)) {
            return;
        }
        if ("Boost".equals(currentMode)) {
            this.applyBoost();
            return;
        }

        double originalX = event.getX();
        double originalZ = event.getZ();
        double y = 0.0D;

        boolean jumping = mc.player.isJumping;
        boolean sneaking = mc.player.isSneaking() || mc.gameSettings.keyBindSneak.isKeyDown();

        if (jumping) {
            y = this.upFactor.getCurrentValue();
        } else if (sneaking) {
            y = -this.downFactor.getCurrentValue();
        }

        if ("Freeze".equals(currentMode) && !MovementUtil.isMoving()) {
            event.setX(0.0D);
            event.setY(0.0D);
            event.setZ(0.0D);
            return;
        }

        // Horizontal target comes straight from the pressed direction, so no synthetic motion is written here.
        float[] direction = MovementUtil.getDirectionArray();
        float forward = direction[1];
        float side = direction[2];
        double yawRadians = Math.toRadians(direction[0]);
        double cos = Math.cos(yawRadians);
        double sin = Math.sin(yawRadians);
        double targetX = (forward * cos + side * sin) * this.speed.getCurrentValue();
        double targetZ = (forward * sin - side * cos) * this.speed.getCurrentValue();

        double x = originalX + (targetX - originalX) * 0.1D;
        double z = originalZ + (targetZ - originalZ) * 0.1D;

        if (!this.noDrag.getCurrentValue()) {
            y *= 0.9900000095367432D;
            x *= 0.9800000190734863D;
            z *= 0.9900000095367432D;
        }

        if (this.speedLimit.getCurrentValue()) {
            double horizontal = Math.sqrt(x * x + z * z);
            double cap = this.maxSpeed.getCurrentValue();
            if (horizontal > cap) {
                x = x / horizontal * cap;
                z = z / horizontal * cap;
            }
        }

        event.setX(x);
        event.setY(y);
        event.setZ(z);
    }

    /**
     * Firework velocity packets arrive as a single impulse; adding them straight onto the live motion keeps the
     * boost while the next move event replaces it, which is why this is recorded before the move handler runs.
     */
    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (mc.player == null || mc.world == null) {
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

    // ------------------------------------------------------------------ helpers

    private void applyBoost() {
        if (!mc.player.isElytraFlying()) {
            return;
        }
        if (!mc.gameSettings.keyBindForward.isKeyDown()) {
            return;
        }
        float yaw = (float) Math.toRadians(mc.player.rotationYaw);
        double value = this.boost.getCurrentValue() / 10.0D;
        mc.player.addVelocity(-MathHelper.sin(yaw) * value, 0.0D, MathHelper.cos(yaw) * value);
    }

    private boolean wearsElytra() {
        return mc.player != null && mc.player.inventory.armorInventory.get(2).getItem() == Items.ELYTRA;
    }

    private void sendStart() {
        if (mc.player == null || mc.getConnection() == null) {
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

    /**
     * Wears an elytra found in the inventory. Container slot ids are 5 helmet, 6 chest, 7 legs, 8 boots; the
     * three PICKUP clicks move the elytra into the chest slot and put the old chestplate back where the elytra
     * came from, leaving an empty cursor.
     *
     * <p>The sequence is only started from a clean state - no screen, the player inventory as the open container,
     * an empty cursor - and a started sequence is never restarted until the server echo proves it worked or the
     * timeout says it did not. Re-clicking every tick was what turned a failed swap into a visible armour
     * shuffle.</p>
     */
    private void tryEquipElytra(boolean force) {
        if (mc.player == null || mc.world == null) {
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
        // Any real container or a non empty cursor makes the three clicks land on the wrong slots.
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

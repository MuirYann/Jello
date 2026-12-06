/*
 * Combat logic adapted from LiquidBounce ModuleKillAura, TargetTracker and KillAuraAutoBlock.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 * Jello's settings/HUD and its optional prediction block remain integration adapters.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.action.EventStopUseItem;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.*;
import com.mentalfrostbyte.jello.module.impl.combat.support.*;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.rotation.util.RotationUtils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.server.SAnimateHandPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public class KillAura extends Module {
    public static boolean isActive;
    public static Entity targetEntity;
    public static TimedEntity targetData;
    public static int attackCooldown;
    public static AutoBlockController autoBlockController;
    public final HashMap<Entity, Animation> entityAnimation = new HashMap<>();

    private final AttackClock clicker = new AttackClock();
    private final TargetCycle<Entity> targetTracker = new TargetCycle<>();
    private final List<TimedEntity> targets = new ArrayList<>();
    private final ModeSetting rotationMode;
    private final ModeSetting clickMode;
    private AutoBlockController ownedAutoBlockController;
    private PredictionAutoBlock predictionAutoBlock;
    private Rotation currentRotation;
    private Rotation previousRotation;
    private Rotation desiredRotation;
    private boolean returning;
    private boolean skipAttackThisTick;
    private int lastAttackTick = Integer.MIN_VALUE;
    private int attackIndex;

    public KillAura() {
        super(ModuleCategory.COMBAT, "KillAura", "Target tracking, aiming and automatic attacks");
        registerSetting(new ModeSetting("Mode", "Single lock, timed switch, or cycle after each hit", 0, "Single", "Switch", "Multiple", "Multi", "Multi2"));
        registerSetting(new ModeSetting("Autoblock Mode", "Rise 6.9.5 blocking strategies with legacy aliases", 0,
                "None", "Fake", "Vanilla", "NCP", "Legit", "Grim", "Intave", "Old Intave", "Imperfect",
                "ReBlock", "WD 1.12", "New NCP", "Universal", "Watchdog", "Dual Sword", "WD 1.8",
                "Interact", "Packet", "Prediction"));
        registerSetting(new ModeSetting("Sort Mode", "Target priority", 0, "Range", "Health", "Angle", "Armor", "HurtTime", "Prev Range"));
        registerSetting(rotationMode = new ModeSetting("Rotation Mode", "Rise-style rotation choices with legacy aliases", 0,
                "Linear", "Interpolation", "LockView", "None", "NCP", "AAC", "Smooth", "Test", "Test2", "Human", "JelloAI",
                "Legit/Normal", "Snap", "AntiCheat", "Advanced", "Grim"));
        registerSetting(clickMode = new ModeSetting("Click Delay Mode", "Normal timing, hit-select, or 1.9 cooldown timing", "Normal",
                "Normal", "Hit Select", "1.9+", "1.9+ Anim"));
        registerSetting(new NumberSetting<>("Range", "Attack reach measured to the target box", 4F, 1F, 8F, 0.05F));
        registerSetting(new NumberSetting<>("Scan Range", "Additional distance for acquiring and aiming", 1F, 0F, 6F, 0.1F));
        registerSetting(new NumberSetting<>("Wall Range", "Maximum hit distance through a block", 0F, 0F, 8F, 0.05F));
        registerSetting(new NumberSetting<>("FOV", "Full targeting angle in degrees (360 covers all directions)", 360F, 1F, 360F, 1F));
        registerSetting(new NumberSetting<>("Hurt Time", "Maximum target hurt timer", 10F, 0F, 10F, 1F));
        registerSetting(new NumberSetting<>("Switch Ticks", "Ticks to keep a target in Switch mode", 6F, 1F, 40F, 1F));
        registerSetting(new NumberSetting<>("Turn Speed", "Maximum rotation in degrees per tick", 90F, 1F, 180F, 1F));
        registerSetting(new NumberSetting<>("Min CPS", "Minimum attacks per second", 8F, 1F, 20F, 1F).addObserver(value -> resetAttackTiming()));
        registerSetting(new NumberSetting<>("Max CPS", "Maximum attacks per second", 8F, 1F, 20F, 1F).addObserver(value -> resetAttackTiming()));
        registerSetting(new NumberSetting<>("Fail Rate", "Chance to skip an attack", 0F, 0F, 100F, 1F));
        registerSetting(new NumberSetting<>("Reblock Ticks", "Delay after an attack before blocking", 0F, 0F, 3F, 1F));
        registerSetting(new NumberSetting<>("Pause On Unblock", "Pause after releasing a block", 0F, 0F, 3F, 1F));
        registerSetting(new BooleanSetting("Interact autoblock", "Interact with the facing entity before using the block item", true));
        registerSetting(new BooleanSetting("Players", "Target players", true));
        registerSetting(new BooleanSetting("Animals", "Target animals and villagers", false));
        registerSetting(new BooleanSetting("Monsters", "Target hostile mobs", false));
        registerSetting(new BooleanSetting("Invisible", "Target invisible entities", true));
        registerSetting(new BooleanSetting("Raytrace", "Respect intervening entities when attacking", true));
        registerSetting(new BooleanSetting("Only attack when aimed", "Require the current rotation to reach the target", true));
        registerSetting(new NumberSetting<>("Aim tolerance", "Allowed remaining turn when raytrace is disabled", 12F, 1F, 45F, 0.5F));
        registerSetting(new BooleanSetting("Cooldown", "Wait for the vanilla attack cooldown", false));
        registerSetting(new BooleanSetting("Keep Sprint", "Preserve sprint through supported attacks", true));
        registerSetting(new BooleanSetting("No swing", "Omit the swing animation and packet", false));
        registerSetting(new BooleanSetting("Disable on death", "Disable after death or world replacement", true));
        registerSetting(new BooleanSetting("Through walls", "Allow attacks within Wall Range", false));
        registerSetting(new BooleanSetting("Silent", "Apply rotations to the server view", true));
        registerSetting(new BooleanSetting("Ignore Open Inventory", "Continue combat while a screen is open", false));
        registerSetting(new BooleanSetting("ESP", "Render the current target", true));
        registerSetting(new ColorSetting("ESP Color", "Target highlight color", ClientColors.LIGHT_GREYISH_BLUE.getColor()));
    }

    @Override
    public JsonObject initialize(JsonObject config) {
        JsonObject migrated = config.deepCopy();
        JsonArray options = migrated.getAsJsonArray("options");
        if (options != null) {
            for (int i = 0; i < options.size(); i++) {
                JsonObject option = options.get(i).getAsJsonObject();
                if (!option.has("name") || !option.has("value")) continue;
                String name = option.get("name").getAsString();
                String value = option.get("value").getAsString();
                String replacement = switch (name) {
                    case "Autoblock Mode" -> switch (value) {
                        case "Imperfect Vanilla" -> "Imperfect";
                        case "Vanilla ReBlock" -> "ReBlock";
                        case "Watchdog 1.12" -> "WD 1.12";
                        case "Watchdog 1.8" -> "WD 1.8";
                        case "Basic1" -> "Packet";
                        case "Basic2" -> "WD 1.12";
                        case "Basic3" -> "Vanilla";
                        default -> value;
                    };
                    case "Rotation Mode" -> "Autistic AntiCheat".equals(value) ? "AntiCheat" : value;
                    case "Click Delay Mode" -> "1.9+ With 1.8 Animations".equals(value) ? "1.9+ Anim" : value;
                    default -> value;
                };
                option.addProperty("value", replacement);
            }
        }
        return super.initialize(migrated);
    }

    private void ensureControllers() {
        if (ownedAutoBlockController == null) ownedAutoBlockController = new AutoBlockController(this);
        autoBlockController = ownedAutoBlockController;
        if (predictionAutoBlock == null) predictionAutoBlock = new PredictionAutoBlock(this, ownedAutoBlockController);
    }

    @Override
    public void initialize() { ensureControllers(); }

    @Override
    public void onEnable() {
        ensureControllers();
        clearTargets();
        autoBlockController.reset();
        currentRotation = mc.player == null ? null : new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        previousRotation = currentRotation;
        lastAttackTick = Integer.MIN_VALUE;
        attackCooldown = 0;
        resetAttackTiming();
    }

    @Override
    public void onDisable() {
        if (predictionAutoBlock != null) predictionAutoBlock.reset();
        if (autoBlockController != null) { autoBlockController.stopAutoBlock(); autoBlockController.reset(); }
        clearTargets();
        currentRotation = null;
        if (mc.player != null) publishRotation(new Rotation(mc.player.rotationYaw, mc.player.rotationPitch));
    }

    private void clearTargets() {
        targetEntity = null;
        targetData = null;
        targets.clear();
        entityAnimation.clear();
        targetTracker.reset();
        clicker.reset();
        desiredRotation = null;
        isActive = false;
        returning = false;
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        clearTargets();
        currentRotation = null;
        if (predictionAutoBlock != null) predictionAutoBlock.reset();
        if (autoBlockController != null) autoBlockController.reset();
        if (isEnabled() && getBooleanValueFromSettingName("Disable on death")) setState(false);
    }

    private boolean paused() {
        BlockFly scaffold = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
        return mc.player == null || mc.world == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator()
                || scaffold != null && scaffold.isEnabled()
                || mc.currentScreen != null && !getBooleanValueFromSettingName("Ignore Open Inventory");
    }

    private double range() { return CombatTargeting.number(this, "Range", 4); }
    private double wallsRange() {
        return getBooleanValueFromSettingName("Through walls")
                ? Math.min(range(), CombatTargeting.number(this, "Wall Range", 0)) : 0;
    }

    @EventTarget
    @HighestPriority
    public void onUpdate(EventUpdate event) {
        if (!isEnabled()) return;
        ensureControllers();
        isActive = false;
        skipAttackThisTick = attackCooldown > 0;
        if (attackCooldown > 0) attackCooldown--;
        if (paused()) {
            if (predictionAutoBlock != null) predictionAutoBlock.tick(null);
            autoBlockController.stopAutoBlock();
            clearTargets();
            currentRotation = null;
            if (mc.player != null && !mc.player.isAlive() && getBooleanValueFromSettingName("Disable on death")) setState(false);
            return;
        }
        if (currentRotation == null) currentRotation = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        updateTarget();
        autoBlockController.tick(targetEntity != null);
        predictionAutoBlock.tick(targetEntity instanceof LivingEntity living ? living : null);
        previousRotation = new Rotation(currentRotation.yaw, currentRotation.pitch);
        updateRotation();
        // Mounted players do not dispatch EventMotion in the 1.16 base.
        if (mc.player.isPassenger()) runCombatTick();
    }

    private void updateTarget() {
        double attackRange = range();
        double scanRange = attackRange + CombatTargeting.number(this, "Scan Range", 1);
        List<LivingEntity> sorted = CombatTargeting.collect(this, scanRange, getStringSettingValueByName("Sort Mode"), targetEntity);
        sorted.sort(java.util.Comparator.comparingInt(entity -> CombatTargeting.distanceSquared(entity) <= attackRange * attackRange ? 0 : 1));
        Entity previous = targetEntity;
        if (previous != null && CombatTargeting.distanceSquared(previous) > attackRange * attackRange
                && sorted.stream().anyMatch(entity -> CombatTargeting.distanceSquared(entity) <= attackRange * attackRange)) {
            targetTracker.reset();
        }
        List<Entity> candidates = new ArrayList<>(sorted);
        String mode = getStringSettingValueByName("Mode");
        int switchTicks = (int) CombatTargeting.number(this, "Switch Ticks", 6);
        Entity selected = targetTracker.select(candidates, mode, switchTicks);
        CombatTargeting.Aim aim = null;
        // A valid lock costs one successful ray in the usual case. Other candidates are lazy fallbacks.
        while (selected != null) {
            aim = CombatTargeting.findAim(selected, scanRange, wallsRange(), currentRotation);
            if (aim != null) break;
            candidates.remove(selected);
            targetTracker.reset();
            selected = targetTracker.select(candidates, mode, switchTicks);
        }
        targetEntity = selected;
        targets.clear();
        if (targetEntity == null) {
            targetData = null;
            desiredRotation = null;
            returning = previous != null || returning;
            clicker.reset();
            return;
        }
        targetData = new TimedEntity(targetEntity);
        if ("Multiple".equals(mode)) {
            for (LivingEntity candidate : sorted) {
                if (CombatTargeting.distanceSquared(candidate) <= attackRange * attackRange) {
                    targets.add(new TimedEntity(candidate));
                }
            }
        } else {
            targets.add(targetData);
        }
        desiredRotation = aim.rotation();
        returning = false;
    }

    private void updateRotation() {
        if (currentRotation == null || mc.player == null) return;
        boolean noRotation = "None".equals(rotationMode.currentValue);
        Rotation desired = desiredRotation;
        if (noRotation || desired == null && !returning) {
            currentRotation = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        } else {
            if (desired == null) desired = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
            String mode = rotationMode.currentValue;
            boolean snap = "Snap".equals(mode);
            float speed = snap ? 180F : (float) CombatTargeting.number(this, "Turn Speed", 90);
            boolean interpolate = !"Linear".equals(mode) && !"NCP".equals(mode) && !"LockView".equals(mode) && !snap;
            float yawStep = interpolate ? Math.min(speed, Math.max(1F, Math.abs(CombatMath.wrap(desired.yaw - currentRotation.yaw)) * 0.35F)) : speed;
            float pitchStep = interpolate ? Math.min(speed, Math.max(1F, Math.abs(desired.pitch - currentRotation.pitch) * 0.35F)) : speed;
            float yaw = CombatMath.approach(currentRotation.yaw, desired.yaw, yawStep);
            float pitch = (float) CombatMath.clamp(currentRotation.pitch + CombatMath.clamp(desired.pitch - currentRotation.pitch, -pitchStep, pitchStep), -90, 90);
            float[] fixed = RotationUtils.gcdFix(new float[]{yaw, pitch}, new float[]{currentRotation.yaw, currentRotation.pitch});
            currentRotation = new Rotation(fixed[0], fixed[1]);
            if (returning && Math.abs(CombatMath.wrap(currentRotation.yaw - desired.yaw)) < 1
                    && Math.abs(currentRotation.pitch - desired.pitch) < 1) {
                currentRotation = desired;
                returning = false;
            }
        }
        publishRotation(currentRotation);
        if (!noRotation && "LockView".equals(rotationMode.currentValue)) {
            mc.player.rotationYaw = currentRotation.yaw;
            mc.player.rotationPitch = currentRotation.pitch;
        }
    }

    private void publishRotation(Rotation rotation) {
        RotationCore.currentYaw = rotation.yaw;
        RotationCore.currentPitch = rotation.pitch;
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!isEnabled() || paused() || currentRotation == null) return;
        if (event.isPre()) {
            if ((targetEntity != null || returning) && !"None".equals(rotationMode.currentValue)) {
                event.setYaw(currentRotation.yaw);
                event.setPitch(currentRotation.pitch);
            }
        } else {
            // Both protocols use this same tick path. CombatActions owns protocol-specific swing ordering.
            runCombatTick();
        }
    }

    private void runCombatTick() {
        attackCurrentTarget();
        if (targetEntity != null && currentRotation != null && autoBlockController.canAutoBlock()) {
            autoBlockController.performAutoBlock(targetEntity, currentRotation.yaw, currentRotation.pitch);
        }
    }

    private boolean usesCooldownClickTiming() {
        return autoBlockController != null && !autoBlockController.isLegacyProtocol()
                && clickMode.currentValue.startsWith("1.9+");
    }

    private boolean ready() {
        if (skipAttackThisTick || attackCooldown > 0 || mc.player.ticksExisted == lastAttackTick
                || !autoBlockController.canAttackThisTick()
                || !clicker.isReady(System.nanoTime())) return false;

        if (usesCooldownClickTiming()) return mc.player.getCooledAttackStrength(0F) >= 1F;
        String clickTiming = clickMode.currentValue;
        if ("Hit Select".equals(clickTiming) && targetEntity instanceof LivingEntity target) {
            int ping = 0;
            if (mc.getConnection() != null) {
                var playerInfo = mc.getConnection().getPlayerInfo(mc.player.getUniqueID());
                if (playerInfo != null) ping = Math.max(0, playerInfo.getResponseTime());
            }
            int hurtWindow = Math.max(0, ping / 50 - 1);
            if (target.hurtTime > hurtWindow && lastAttackTick != Integer.MIN_VALUE
                    && mc.player.ticksExisted - lastAttackTick < 10) return false;
        }
        return !getBooleanValueFromSettingName("Cooldown") || mc.player.getCooledAttackStrength(0F) >= 1F;
    }

    private long attackIntervalNanos() {
        return usesCooldownClickTiming() ? 250_000_000L : autoBlockController.getAttackIntervalNanos();
    }

    private boolean canHit() {
        if (currentRotation == null || !CombatTargeting.valid(this, targetEntity, range())) return false;
        if (getBooleanValueFromSettingName("Raytrace")) {
            return CombatTargeting.hit(targetEntity, currentRotation, range(), wallsRange(), true) != null;
        }
        if (getBooleanValueFromSettingName("Only attack when aimed") && desiredRotation != null) {
            float tolerance = getNumberValueBySettingName("Aim tolerance");
            if (Math.abs(CombatMath.wrap(desiredRotation.yaw - currentRotation.yaw)) > tolerance
                    || Math.abs(desiredRotation.pitch - currentRotation.pitch) > tolerance) return false;
        }
        return CombatTargeting.findAim(targetEntity, range(), wallsRange(), currentRotation) != null;
    }

    /** The only aura attack entry point, including the old Runnable compatibility adapter. */
    public void attackCurrentTarget() {
        if (!isEnabled() || paused()) return;
        ensureControllers();
        if (!ready() || !canHit() || autoBlockController.shouldPreservePredictionBlock()) return;
        if (!autoBlockController.prepareForAttack()) return;
        boolean failed = ThreadLocalRandom.current().nextDouble(100) < getNumberValueBySettingName("Fail Rate");
        boolean swing = !getBooleanValueFromSettingName("No swing");
        boolean legacy = autoBlockController.isLegacyProtocol();
        boolean swingBeforeAttack = swing && (legacy || "1.9+ Anim".equals(clickMode.currentValue));
        if (!failed) {
            List<TimedEntity> attackTargets = "Multiple".equals(getStringSettingValueByName("Mode"))
                    ? List.copyOf(targets) : List.of(targetData);
            boolean attackedAny = false;
            for (TimedEntity timedTarget : attackTargets) {
                Entity candidate = timedTarget.getEntity();
                if (!CombatTargeting.valid(this, candidate, range())) continue;
                if (candidate != targetEntity && getBooleanValueFromSettingName("Raytrace")
                        && CombatTargeting.hit(candidate, currentRotation, range(), wallsRange(), true) == null) continue;
                if (swingBeforeAttack) mc.player.swingArm(net.minecraft.util.Hand.MAIN_HAND);
                float attackYaw = currentRotation.yaw;
                float attackPitch = currentRotation.pitch;
                if (CombatActions.attack(candidate, swing && !swingBeforeAttack,
                        getBooleanValueFromSettingName("Keep Sprint"),
                        () -> autoBlockController.afterAttack(candidate, attackYaw, attackPitch))) {
                    isActive = true;
                    attackedAny = true;
                    attackIndex++;
                }
            }
            if (attackedAny) {
                targetTracker.attacked(getStringSettingValueByName("Mode"));
                autoBlockController.onAttackCompleted();
            }
        }
        lastAttackTick = mc.player.ticksExisted;
        clicker.consume(System.nanoTime(), attackIntervalNanos());
        autoBlockController.updateCpsTimings();
        if (autoBlockController.canAutoBlock()) autoBlockController.performAutoBlock(targetEntity, currentRotation.yaw, currentRotation.pitch);
    }

    @EventTarget
    public void onStopUsing(EventStopUseItem event) {
        if (isEnabled() && autoBlockController != null && autoBlockController.shouldCancelStopUsingItem()) event.cancelled = true;
    }

    @EventTarget
    @HighestPriority
    public void onSendPacket(EventSendPacket event) {
        if (autoBlockController != null) autoBlockController.onSendPacket(event);
    }

    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (predictionAutoBlock != null && event.packet instanceof SAnimateHandPacket packet
                && (packet.getAnimationType() == 0 || packet.getAnimationType() == 3)) predictionAutoBlock.recordSwing(packet.getEntityID());
    }

    @EventTarget
    public void method16822(com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset event) {
        BlockFly scaffold = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
        if (scaffold != null && scaffold.isEnabled()) return;
        if (isEnabled() && mc.player != null && targetData != null && previousRotation != null && currentRotation != null
                && !getBooleanValueFromSettingName("Silent") && !"None".equals(rotationMode.currentValue)) {
            float partial = mc.getRenderPartialTicks();
            mc.player.rotationYaw = previousRotation.yaw + CombatMath.wrap(currentRotation.yaw - previousRotation.yaw) * partial;
            mc.player.rotationPitch = previousRotation.pitch + (currentRotation.pitch - previousRotation.pitch) * partial;
        }
    }

    /** Public compatibility entry point retained for integrations using the newer descriptive name. */
    public void onRender(EventRender3D event) {
        this.method16823(event);
    }

    @EventTarget
    public void method16823(EventRender3D event) {
        BlockFly scaffold = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
        if (scaffold != null && scaffold.isEnabled()) return;
        if (!isEnabled() || mc.player == null || !getBooleanValueFromSettingName("ESP")) return;
        java.util.Iterator<Map.Entry<Entity, Animation>> animations = this.entityAnimation.entrySet().iterator();
        while (animations.hasNext()) {
            Map.Entry<Entity, Animation> entry = animations.next();
            entry.getValue().changeDirection(Animation.Direction.BACKWARDS);
            if (entry.getValue().calcPercent() == 0.0F) animations.remove();
        }
        for (TimedEntity target : this.targets) {
            if (target == null) continue;
            Animation animation = this.entityAnimation.get(target.getEntity());
            if (animation == null) this.entityAnimation.put(target.getEntity(), new Animation(250, 250));
            else animation.changeDirection(Animation.Direction.FORWARDS);
        }
        for (Entity entity : this.entityAnimation.keySet()) new AuraESP(this).renderEsp(entity);
    }

    private void resetAttackTiming() {
        clicker.reset();
        if (autoBlockController != null) autoBlockController.initializeClickDelayCalculator();
    }

    public boolean isAutoblockActive() { return isEnabled() && autoBlockController != null && autoBlockController.isBlocking(); }
    @Override public boolean isEnabled2() { return isAutoblockActive(); }
    public static Rotation getCurrentRotation(KillAura aura) { return aura.currentRotation; }
    public static List<TimedEntity> getTargets(KillAura aura) { return List.copyOf(aura.targets); }
    public static int getAttackDelay(KillAura aura) { return aura.attackIndex; }
    public static void setAttackDelya(KillAura aura, int value) { aura.attackIndex = value; }
}

/*
 * Damage constraints, target validation and destroy flow adapted from LiquidBounce
 * CrystalAuraDamageOptions and SubmoduleCrystalDestroyer (CCBlueX, 2015-2026).
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Existing 1.16 placement and explosion estimation remain platform adapters.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatActions;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.impl.combat.support.CrystalDamagePolicy;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.combat.ExplosionDamage;
import com.mentalfrostbyte.jello.util.game.network.LatencyTracker;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.game.world.VisibilityUtil;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;












public class AutoCrystal extends Module {

    public static AutoCrystal instance;


    public PlayerEntity displayTarget;

    public float lastDamage;

    public BlockPos crystalPos;

    private final NumberSetting<Float> targetRange;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> wallRange;
    private final NumberSetting<Float> minDamage;
    private final NumberSetting<Float> maxSelf;
    private final NumberSetting<Float> noSuicide;
    private final BooleanSetting smart;
    private final NumberSetting<Float> predictTicks;
    private final NumberSetting<Float> hurtTime;
    private final BooleanSetting eatingPause;
    private final NumberSetting<Float> scanLimit;

    private final BooleanSetting place;
    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> placeCooldown;
    private final NumberSetting<Float> maxPlace;
    private final BooleanSetting afterBreak;

    private final BooleanSetting breakSetting;
    private final NumberSetting<Float> breakDelay;
    private final NumberSetting<Float> maxBreak;
    private final NumberSetting<Float> breakMin;
    private final NumberSetting<Float> breakRetry;

    private final BooleanSetting rotate;
    private final BooleanSetting visual;
    private final BooleanSetting onBreak;
    private final NumberSetting<Float> yOffset;

    private final BooleanSetting render;
    private final ColorSetting boxColor;
    private final BooleanSetting latencyComp;
    private final BooleanSetting multiPoint;
    private final BooleanSetting safety;
    private final NumberSetting<Float> lethalMultiplier;

    private final List<Target> targets = new ArrayList<Target>();
    private final List<BreakOption> breaks = new ArrayList<BreakOption>();

    private long lastPlaceAt;
    private long lastBreakAt;
    private final java.util.Map<Integer, Long> lastAttackPerId = new java.util.HashMap<Integer, Long>();
    private final java.util.Map<BlockPos, Long> placeTimes = new java.util.HashMap<BlockPos, Long>();

    public AutoCrystal() {
        super(ModuleCategory.COMBAT, "AutoCrystal", "Places and breaks end crystals");

        registerSetting(targetRange = new NumberSetting<>("TargetRange", "Enemy search radius", 12.0F, 0.0F, 20.0F, 1.0F));
        registerSetting(range = new NumberSetting<>("Range", "Cell reach", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(wallRange = new NumberSetting<>("WallRange", "Reach through walls", 6.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(minDamage = new NumberSetting<>("Min", "Minimum damage to place", 4.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(maxSelf = new NumberSetting<>("Self", "Maximum self damage", 12.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(noSuicide = new NumberSetting<>("NoSuicide", "Health floor for self damage", 3.0F, 0.0F, 10.0F, 0.1F));
        registerSetting(smart = new BooleanSetting("Smart", "Only take more than the target does", false));
        registerSetting(predictTicks = new NumberSetting<>("Predict", "Ticks of target motion extrapolated", 6.0F, 0.0F, 10.0F, 1.0F));
        registerSetting(hurtTime = new NumberSetting<>("HurtTime", "Skip targets above this hurt time", 10.0F, 0.0F, 10.0F, 1.0F));
        registerSetting(eatingPause = new BooleanSetting("EatingPause", "Do not place while using an item", true));
        registerSetting(scanLimit = new NumberSetting<>("ScanLimit", "Cells scored per tick", 160.0F, 40.0F, 1000.0F, 10.0F));

        registerSetting(place = new BooleanSetting("Place", "Place crystals", true));
        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between placements", 0.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(placeCooldown = new NumberSetting<>("PlaceCooldown", "Milliseconds before the same cell is reused", 100.0F, 0.0F, 1000.0F, 10.0F));
        registerSetting(maxPlace = new NumberSetting<>("MaxPlace", "Cells placed per tick", 2.0F, 1.0F, 4.0F, 1.0F));
        registerSetting(afterBreak = new BooleanSetting("AfterBreak", "Place after a break", true));

        registerSetting(breakSetting = new BooleanSetting("Break", "Break standing crystals", true));
        registerSetting(breakDelay = new NumberSetting<>("BreakDelay", "Milliseconds between breaks", 0.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(maxBreak = new NumberSetting<>("MaxBreak", "Crystals attacked per tick", 3.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(breakMin = new NumberSetting<>("BreakMin", "Minimum damage to break (0 = any)", 0.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(breakRetry = new NumberSetting<>("BreakRetry", "Milliseconds before the same crystal is hit again", 80.0F, 0.0F, 500.0F, 10.0F));

        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before acting", true));
        registerSetting(visual = new BooleanSetting("Visual", "Show that rotation in third person", true));
        registerSetting(onBreak = new BooleanSetting("OnBreak", "Rotate onto the crystal before breaking it", false));
        registerSetting(yOffset = new NumberSetting<>("YOffset", "Aim height above the crystal", 0.05F, 0.0F, 1.0F, 0.01F));

        registerSetting(render = new BooleanSetting("Render", "Draw the crystal cell", true));
        registerSetting(boxColor = new ColorSetting("Box", "Crystal cell colour", 0xFFFFFFFF));

        registerSetting(latencyComp = new BooleanSetting("LatencyComp", "Add measured RTT to placement delay", true));
        registerSetting(multiPoint = new BooleanSetting("MultiPoint", "Eight-corner visibility test", true));
        registerSetting(safety = new BooleanSetting("Safety", "Respect Self and NoSuicide", true));
        registerSetting(lethalMultiplier = new NumberSetting<>("Lethal", "Damage that ignores thresholds, as target health multiple", 1.0F, 0.5F, 3.0F, 0.1F));

        registerSetting(maxFriendDamage = new NumberSetting<>("Friend Damage", "Maximum estimated damage to friends", 4F, 0F, 36F, 0.1F));
        instance = this;
    }

    private final NumberSetting<Float> maxFriendDamage;

    @Override
    public void onEnable() { resetState(); }

    @EventTarget
    public void onWorld(EventLoadWorld event) { resetState(); }

    @Override
    public void onDisable() { resetState(); }

    private void resetState() {
        targets.clear();
        breaks.clear();
        crystalPos = null;
        displayTarget = null;
        lastDamage = 0.0F;
        lastPlaceAt = 0L;
        lastBreakAt = 0L;
        lastAttackPerId.clear();
        placeTimes.clear();
        BlockPlace.visual = false;
    }



    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.currentScreen != null) {
            resetState();
            return;
        }

        boolean manual = mc.gameSettings.keyBindAttack.isKeyDown() || mc.gameSettings.keyBindUseItem.isKeyDown();


        BlockPlace.visual = this.visual.getCurrentValue() && !manual;

        this.collectTargets();
        if (this.targets.isEmpty()) {
            crystalPos = null;
            displayTarget = null;
            return;
        }

        boolean paused = this.eatingPause.getCurrentValue() && mc.player.isHandActive();
        if (manual || paused) return;
        this.breakPass(false);
        if (this.afterBreak.getCurrentValue() || this.breaks.isEmpty()) this.placePass();
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        LatencyTracker.observeSend(event.packet);
    }

    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        LatencyTracker.observeReceive(event.packet);
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.render.getCurrentValue()) {
            return;
        }
        BlockPos pos = this.crystalPos;
        if (pos == null) {
            return;
        }
        BlockPos base = pos.down();
        Vector3d cam = mc.gameRenderer.getActiveRenderInfo().getPos();
        double x = base.getX() - cam.x;
        double y = base.getY() - cam.y;
        double z = base.getZ() - cam.z;

        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        com.mentalfrostbyte.jello.util.game.render.RenderUtil.renderWireframeBox(
                new com.mentalfrostbyte.jello.util.game.world.BoundingBox(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D),
                com.mentalfrostbyte.jello.util.game.render.RenderUtil.applyAlpha(this.boxColor.getCurrentValue(), 0.8F));
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glPopMatrix();
    }



    private void collectTargets() {
        this.targets.clear();
        for (var entity : CombatTargeting.collect(this, this.targetRange.getCurrentValue(), "Health", displayTarget)) {
            if (entity instanceof PlayerEntity player && player.hurtTime <= (int) (float) this.hurtTime.getCurrentValue()) {
                this.targets.add(new Target(player, (int) (float) this.predictTicks.getCurrentValue()));
            }
        }
    }



    private void breakPass(boolean quiet) {
        if (!this.breakSetting.getCurrentValue() || mc.getConnection() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastBreakAt < (long) (float) this.breakDelay.getCurrentValue()) {
            return;
        }

        this.breaks.clear();


        float reach = this.range.getCurrentValue();
        AxisAlignedBB area = mc.player.getBoundingBox().grow(reach);
        Vector3d eye = mc.player.getEyePosition(1.0F);
        float myHealth = effectiveHealth(mc.player);

        for (EnderCrystalEntity crystal : mc.world.getEntitiesWithinAABB(EnderCrystalEntity.class, area, entity -> true)) {
            Vector3d vec = crystal.getPositionVec();
            if (CombatTargeting.distanceSquared(crystal) > reach * reach
                    || CombatTargeting.findAim(crystal, reach, Math.min(reach, wallRange.getCurrentValue()),
                        new Rotation(mc.player.rotationYaw, mc.player.rotationPitch)) == null) {
                continue;
            }

            float selfDamage = this.damage(vec, mc.player);
            float bestDamage = -1.0F;
            PlayerEntity bestTarget = null;
            double bestDistance = Double.MAX_VALUE;
            for (Target target : this.targets) {
                double gap = vec.distanceTo(target.pos);
                float value = this.damage(vec, target, true);

                if (value > bestDamage || (value == bestDamage && gap < bestDistance)) {
                    bestDamage = value;
                    bestTarget = target.player;
                    bestDistance = gap;
                }
            }
            if (bestTarget == null) {
                continue;
            }
            if (bestDamage <= 0.0F) {
                if (bestDistance > 12.0D) {
                    continue;
                }
                bestDamage = 1.0F;
            }
            if (bestDamage < this.breakMin.getCurrentValue()) {
                continue;
            }
            if (!this.breakAllowed(bestDamage, selfDamage, bestTarget, myHealth)) {
                continue;
            }

            this.breaks.add(new BreakOption(crystal, vec, bestDamage, bestTarget));
        }

        this.breaks.sort(new Comparator<BreakOption>() {
            @Override
            public int compare(BreakOption a, BreakOption b) {
                return Float.compare(b.damage, a.damage);
            }
        });

        int attacked = 0;
        for (BreakOption option : this.breaks) {
            if (attacked >= (int) (float) this.maxBreak.getCurrentValue()) {
                break;
            }
            int id = option.crystal.getEntityId();
            Long last = this.lastAttackPerId.get(id);
            if (last != null && now - last < (long) (float) this.breakRetry.getCurrentValue()) {
                continue;
            }

            if (this.rotate.getCurrentValue()) {
                CombatTargeting.Aim aim = CombatTargeting.findAim(option.crystal, reach, Math.min(reach, wallRange.getCurrentValue()),
                        new Rotation(mc.player.rotationYaw, mc.player.rotationPitch));
                if (aim == null) continue;
                Rotations.look(aim.point(), this.visual.getCurrentValue());
            }
            if (!friendDamageAllowed(option.vec) || !breakAllowed(this.damage(option.vec,
                    new Target(option.target, (int) (float) predictTicks.getCurrentValue()), false),
                    this.damage(option.vec, mc.player), option.target, effectiveHealth(mc.player))) continue;
            if (!CombatActions.attack(option.crystal, true)) continue;

            this.lastAttackPerId.put(id, now);
            this.lastBreakAt = now;
            this.crystalPos = new BlockPos(option.vec.x, option.vec.y, option.vec.z);
            this.displayTarget = option.target;
            this.lastDamage = option.damage;
            attacked++;
        }

        this.lastAttackPerId.entrySet().removeIf(entry -> now - entry.getValue() > 5000L);
    }

    private boolean breakAllowed(float damage, float selfDamage, PlayerEntity target, float myHealth) {
        return CrystalDamagePolicy.accepts(damage, selfDamage, myHealth, this.breakMin.getCurrentValue(),
                this.maxSelf.getCurrentValue(), this.noSuicide.getCurrentValue(), this.safety.getCurrentValue(), this.smart.getCurrentValue());
    }



    private void placePass() {
        if (!this.place.getCurrentValue() || mc.getConnection() == null) {
            return;
        }
        if (!this.hasCrystal()) {
            return;
        }

        long now = System.currentTimeMillis();
        long delay = (long) (float) this.placeDelay.getCurrentValue()
                + (this.latencyComp.getCurrentValue() ? this.latency() : 0L);
        if (this.lastPlaceAt != 0L && now - this.lastPlaceAt < delay) {
            return;
        }

        Target self = new Target(mc.player, 0);
        int scored = 0;
        List<PlaceOption> options = new ArrayList<PlaceOption>();

        for (BlockPos base : BlockPlace.getSphere((float) this.range.getCurrentValue() + 1.0F)) {
            if (scored >= (int) (float) this.scanLimit.getCurrentValue()) {
                break;
            }
            double eyeDistance = mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.center(base));
            if (eyeDistance > this.range.getCurrentValue()) {
                continue;
            }
            if (eyeDistance > this.wallRange.getCurrentValue() && !VisibilityUtil.canSeeAny(base)) {
                continue;
            }
            if (!BlockPlace.canPlaceCrystal(base.up())) {
                continue;
            }
            Long lastForBase = this.placeTimes.get(base);
            if (lastForBase != null && now - lastForBase < (long) (float) this.placeCooldown.getCurrentValue()) {
                continue;
            }
            scored++;

            float selfDamage = this.damage(crystalCenter(base), self, true);
            float damage = 0.0F;
            PlayerEntity target = null;
            for (Target candidate : this.targets) {
                float value = this.damage(crystalCenter(base), candidate, true);
                if (value > damage) {
                    damage = value;
                    target = candidate.player;
                }
            }
            if (target == null || !this.placeAllowed(damage, selfDamage, target)) {
                continue;
            }
            options.add(new PlaceOption(base, damage, target));
        }

        if (options.isEmpty()) {
            return;
        }
        options.sort(new Comparator<PlaceOption>() {
            @Override
            public int compare(PlaceOption a, PlaceOption b) {
                return Float.compare(b.damage, a.damage);
            }
        });

        int placed = 0;
        for (PlaceOption option : options) {
            if (placed >= (int) (float) this.maxPlace.getCurrentValue()) {
                break;
            }
            Long lastForBase = this.placeTimes.get(option.base);
            if (lastForBase != null && now - lastForBase < (long) (float) this.placeCooldown.getCurrentValue()) {
                continue;
            }


            float exact = this.damage(crystalCenter(option.base),
                    new Target(option.target, (int) (float) this.predictTicks.getCurrentValue()), false);
            if (!this.placeAllowed(exact, this.damage(crystalCenter(option.base), self, false), option.target)
                    || !friendDamageAllowed(crystalCenter(option.base)) || !BlockPlace.canPlaceCrystal(option.base.up())) {
                continue;
            }

            this.crystalPos = option.base.up();
            this.displayTarget = option.target;
            this.lastDamage = exact;
            this.doPlace(option.base);
            placed++;
        }
    }

    private boolean placeAllowed(float damage, float selfDamage, PlayerEntity target) {
        return CrystalDamagePolicy.accepts(damage, selfDamage, effectiveHealth(mc.player), this.minDamage.getCurrentValue(),
                this.maxSelf.getCurrentValue(), this.noSuicide.getCurrentValue(), this.safety.getCurrentValue(), this.smart.getCurrentValue());
    }

    private boolean friendDamageAllowed(Vector3d source) {
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player != mc.player && player.isAlive()
                    && (Client.getInstance().friendManager.isFriendPure(player) || Teams.isTeammate(player))
                    && this.damage(source, player) > maxFriendDamage.getCurrentValue()) return false;
        }
        return true;
    }

    private void doPlace(BlockPos base) {
        BlockPos crystal = base.up();
        int previous = mc.player.inventory.currentItem;
        boolean hotbarSwap = false;

        if (!isHoldingCrystal()) {
            int slot = InventorySwitch.findItem(Items.END_CRYSTAL);
            if (slot != -1) {
                InventorySwitch.switchToSlot(slot);
                hotbarSwap = true;
            } else {
                int containerSlot = InventorySwitch.findItemContainerSlot(Items.END_CRYSTAL);
                if (containerSlot == -1) {
                    return;
                }


                InventorySwitch.silentSwap(containerSlot, previous);
            }
        }

        boolean placed;
        try {
            placed = BlockPlace.placeCrystal(crystal, this.rotate.getCurrentValue());
        } finally {
            if (hotbarSwap) InventorySwitch.switchToSlot(previous);
            else if (InventorySwitch.isSwapPending()) InventorySwitch.swapBack();
        }

        if (placed) {
            long now = System.currentTimeMillis();
            this.placeTimes.put(base, now);
            this.lastPlaceAt = now;
        }
    }



    



    private float damage(Vector3d source, Target target, boolean fast) {
        float current = ExplosionDamage.calculate(source, target.player, ExplosionDamage.CRYSTAL_POWER,
                true, fast);
        if (!target.predicted) {
            return current;
        }
        float predicted = ExplosionDamage.calculate(source, target.player, ExplosionDamage.CRYSTAL_POWER,
                true, fast, target.box, target.pos);
        return Math.max(current, predicted);
    }


    private float damage(Vector3d source, PlayerEntity entity) {
        return ExplosionDamage.calculate(source, entity, ExplosionDamage.CRYSTAL_POWER, true, false);
    }

    private static Vector3d crystalCenter(BlockPos base) {
        return new Vector3d(base.getX() + 0.5D, base.getY() + 1.0D, base.getZ() + 0.5D);
    }

    private static float effectiveHealth(PlayerEntity player) {
        return player.getHealth() + player.getAbsorptionAmount();
    }

    private long latency() {
        long measured = LatencyTracker.getLatency();
        return measured > 0L ? measured : 50L;
    }

    private boolean hasCrystal() {
        return isHoldingCrystal()
                || InventorySwitch.findItem(Items.END_CRYSTAL) != -1
                || InventorySwitch.findItemContainerSlot(Items.END_CRYSTAL) != -1;
    }

    private static boolean isHoldingCrystal() {
        return mc.player.getHeldItemMainhand().getItem() == Items.END_CRYSTAL
                || mc.player.getHeldItemOffhand().getItem() == Items.END_CRYSTAL;
    }


    private static final class Target {
        final PlayerEntity player;
        final AxisAlignedBB box;
        final Vector3d pos;
        final boolean predicted;

        Target(PlayerEntity player, int ticks) {
            this.player = player;
            this.predicted = ticks > 0;
            if (ticks > 0) {
                Vector3d motion = CombatUtil.getMotionVec(player, ticks);
                this.pos = player.getPositionVec().add(motion);
                this.box = player.getBoundingBox().offset(motion);
            } else {
                this.pos = player.getPositionVec();
                this.box = player.getBoundingBox();
            }
        }
    }

    private static final class PlaceOption {
        final BlockPos base;
        final float damage;
        final PlayerEntity target;

        PlaceOption(BlockPos base, float damage, PlayerEntity target) {
            this.base = base;
            this.damage = damage;
            this.target = target;
        }
    }

    private static final class BreakOption {
        final EnderCrystalEntity crystal;
        final Vector3d vec;
        final float damage;
        final PlayerEntity target;

        BreakOption(EnderCrystalEntity crystal, Vector3d vec, float damage, PlayerEntity target) {
            this.crystal = crystal;
            this.vec = vec;
            this.damage = damage;
            this.target = target;
        }
    }
}

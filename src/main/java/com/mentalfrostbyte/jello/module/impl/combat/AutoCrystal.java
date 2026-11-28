package com.mentalfrostbyte.jello.module.impl.combat;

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

/**
 * End crystal aura, rebuilt from scratch with one scan pass and two simple action passes.
 *
 * <p>Every tick does exactly three things: collect enemies, break the best standing crystal, place the best new
 * one. Nothing is shared between the two paths except the target list, so a placement that fails can never
 * disable the break path again.</p>
 *
 * <p>Damage is always the vanilla explosion formula from {@link ExplosionDamage}; the break path accepts any
 * crystal that deals damage (or sits inside the 12 block blast radius when the exposure grid misses), while the
 * placement path still respects {@code Min}. Safety checks run on both paths.</p>
 */
public class AutoCrystal extends Module {

    public static AutoCrystal instance;

    /** Target currently driving the HUD, or null. */
    public PlayerEntity displayTarget;
    /** Damage of the cell that drove the last decision, for the HUD. */
    public float lastDamage;
    /** Crystal cell being rendered. */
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

        instance = this;
    }

    @Override
    public void onDisable() {
        crystalPos = null;
        displayTarget = null;
        lastDamage = 0.0F;
        lastPlaceAt = 0L;
        lastBreakAt = 0L;
        lastAttackPerId.clear();
        placeTimes.clear();
        BlockPlace.visual = false;
    }

    // ------------------------------------------------------------------ events

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }

        boolean manual = mc.gameSettings.keyBindAttack.isKeyDown() || mc.gameSettings.keyBindUseItem.isKeyDown();
        // Placement clicks must never drag the camera while the player is aiming; the rotation packet still goes
        // out whenever Rotate is on, only the visible turn is suppressed.
        BlockPlace.visual = this.visual.getCurrentValue() && !manual;

        this.collectTargets();
        if (this.targets.isEmpty()) {
            crystalPos = null;
            displayTarget = null;
            return;
        }

        this.breakPass(manual);

        boolean paused = this.eatingPause.getCurrentValue() && mc.player.isHandActive();
        if (!manual && !paused) {
            this.placePass();
        }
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

    // ------------------------------------------------------------------ targets

    private void collectTargets() {
        this.targets.clear();
        for (PlayerEntity player : CombatUtil.getEnemies((float) this.targetRange.getCurrentValue())) {
            if (player.hurtTime <= (int) (float) this.hurtTime.getCurrentValue()) {
                this.targets.add(new Target(player, (int) (float) this.predictTicks.getCurrentValue()));
            }
        }
    }

    // ------------------------------------------------------------------ breaking

    private void breakPass(boolean quiet) {
        if (!this.breakSetting.getCurrentValue() || mc.getConnection() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastBreakAt < (long) (float) this.breakDelay.getCurrentValue()) {
            return;
        }

        this.breaks.clear();
        // Reach decides whether a crystal is a candidate, not profit. The old pass required a damage estimate above
        // zero before it even kept the crystal, so one collapsed estimate silenced the whole break path.
        float reach = Math.min(Math.max((float) this.range.getCurrentValue() + 1.0F, 4.0F), 6.0F);
        AxisAlignedBB area = mc.player.getBoundingBox().grow(reach);
        Vector3d eye = mc.player.getEyePosition(1.0F);
        float myHealth = effectiveHealth(mc.player);

        for (EnderCrystalEntity crystal : mc.world.getEntitiesWithinAABB(EnderCrystalEntity.class, area, entity -> true)) {
            Vector3d vec = crystal.getPositionVec();
            if (eye.distanceTo(vec) > reach) {
                continue;
            }

            float selfDamage = this.damage(vec, mc.player);
            float bestDamage = -1.0F;
            PlayerEntity bestTarget = null;
            double bestDistance = Double.MAX_VALUE;
            for (Target target : this.targets) {
                double gap = vec.distanceTo(target.pos);
                float value = this.damage(vec, target, true);
                // The nearest target wins a tie, so an all-zero estimate still leaves us a target inside the blast.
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
                bestDamage = 1.0F; // zero exposure inside the blast radius is a geometry miss, not a dud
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

            if (!quiet && this.rotate.getCurrentValue() && this.onBreak.getCurrentValue()) {
                Rotations.look(option.vec.add(0.0D, this.yOffset.getCurrentValue(), 0.0D), this.visual.getCurrentValue());
            }

            mc.playerController.attackEntity(mc.player, option.crystal);
            mc.player.resetCooldown();
            mc.player.swingArm(Hand.MAIN_HAND);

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
        boolean lethal = damage >= effectiveHealth(target) * this.lethalMultiplier.getCurrentValue();

        // Trading our life for a hit that changes nothing is the only hard veto.
        if (selfDamage >= myHealth && !lethal) {
            return false;
        }
        if (!this.safety.getCurrentValue() || lethal) {
            return true;
        }
        // Everything below is "refuse only when the exchange actually loses": a big self hit is fine as long as
        // the target eats the same or more, which is what keeps auras working while trading in a hole.
        if (selfDamage > this.maxSelf.getCurrentValue() && selfDamage >= damage) {
            return false;
        }
        if (selfDamage > myHealth - this.noSuicide.getCurrentValue() && selfDamage >= damage) {
            return false;
        }
        if (this.smart.getCurrentValue() && damage < selfDamage) {
            return false;
        }
        return damage > 0.0F;
    }

    // ------------------------------------------------------------------ placing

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
            if (eyeDistance > this.wallRange.getCurrentValue()
                    && this.multiPoint.getCurrentValue() && !VisibilityUtil.canSeeAny(base)) {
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

            // One exact confirmation per cell before spending the packet.
            float exact = this.damage(crystalCenter(option.base),
                    new Target(option.target, (int) (float) this.predictTicks.getCurrentValue()), false);
            if (!this.placeAllowed(exact, this.damage(crystalCenter(option.base), self, false), option.target)) {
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
        boolean lethal = damage >= effectiveHealth(target) * this.lethalMultiplier.getCurrentValue();
        float myHealth = effectiveHealth(mc.player);

        if (selfDamage >= myHealth && !lethal) {
            return false;
        }
        if (this.safety.getCurrentValue() && !lethal) {
            if (selfDamage > this.maxSelf.getCurrentValue() && selfDamage >= damage) {
                return false;
            }
            if (selfDamage > myHealth - this.noSuicide.getCurrentValue() && selfDamage >= damage) {
                return false;
            }
            if (this.smart.getCurrentValue() && damage < selfDamage) {
                return false;
            }
        }
        return lethal || damage >= this.minDamage.getCurrentValue();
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
                // One SWAP click moves the container stack into the selected hotbar slot; it stays there, which is
                // what the next placement wants anyway.
                InventorySwitch.silentSwap(containerSlot, previous);
            }
        }

        boolean placed = BlockPlace.placeCrystal(crystal, this.rotate.getCurrentValue());
        if (hotbarSwap) {
            InventorySwitch.switchToSlot(previous);
        }

        if (placed) {
            long now = System.currentTimeMillis();
            this.placeTimes.put(base, now);
            this.lastPlaceAt = now;
        }
    }

    // ------------------------------------------------------------------ maths

    /**
     * Damage at the crystal spot for the target, taking the better of its current and predicted pose. A moving
     * target otherwise always reads low, which is what kept placements under {@code Min} and breaks at zero.
     */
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

    /** Damage the same blast deals to us, at our real pose. */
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

    /** Target plus its pose a few ticks ahead. */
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

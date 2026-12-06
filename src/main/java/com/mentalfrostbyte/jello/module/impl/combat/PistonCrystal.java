package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.player.PacketMine;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.combat.ExplosionDamage;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PistonCrystal extends Module {

    public static PistonCrystal instance;

    private final BooleanSetting rotate;
    private final BooleanSetting noEating;
    private final BooleanSetting eatingBreak;
    private final BooleanSetting fire;
    private final BooleanSetting onlyGround;
    private final BooleanSetting onlyStatic;
    private final BooleanSetting safety;
    private final BooleanSetting minePower;
    private final BooleanSetting autoMine;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> updateDelay;
    private final BooleanSetting instant;
    private final NumberSetting<Float> posUpdateDelay;
    private final NumberSetting<Float> stageSetting;
    private final NumberSetting<Float> pistonStage;
    private final NumberSetting<Float> pistonMaxStage;
    private final NumberSetting<Float> powerStage;
    private final NumberSetting<Float> powerMaxStage;
    private final NumberSetting<Float> crystalStage;
    private final NumberSetting<Float> crystalMaxStage;
    private final NumberSetting<Float> fireStage;
    private final NumberSetting<Float> fireMaxStage;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Chronometer planTimer = new Chronometer(1_000_000L);
    private final Chronometer retryTimer = new Chronometer();

    private enum Phase {
        IDLE, PLACE_PISTON, WAIT_PISTON, PLACE_CRYSTAL, WAIT_CRYSTAL,
        PLACE_POWER, WAIT_POWER, WAIT_EXTENSION, PLACE_FIRE, WAIT_FIRE, DETONATE, CLEANUP
    }

    private Phase phase = Phase.IDLE;
    private PistonPlanHelper.Plan plan;
    private PlayerEntity target;
    private UUID targetId;
    private net.minecraft.world.World planWorld;
    private BlockPos firePos;
    private int stage;
    private int attempts;
    private boolean placedPower;

    public PistonCrystal() {
        super(ModuleCategory.COMBAT, "PistonCrystal", "Piston-crystal combo");

        registerSetting(rotate = new BooleanSetting("Rotate", "Rotate the placement and piston facing", false));
        registerSetting(noEating = new BooleanSetting("NoEating", "Pause placement and power while using an item", true));
        registerSetting(eatingBreak = new BooleanSetting("EatingBreak", "Allow the planned crystal attack while eating", false));
        registerSetting(fire = new BooleanSetting("Fire", "Use flint and steel on the safely pushed crystal", true));
        registerSetting(onlyGround = new BooleanSetting("SelfGround", "Only work while standing on ground", true));
        registerSetting(onlyStatic = new BooleanSetting("MovingPause", "Pause while moving", true));
        registerSetting(safety = new BooleanSetting("Safety", "Do not trigger a crystal that could kill you", true));
        registerSetting(minePower = new BooleanSetting("MinePower", "Mine our power block after a confirmed push", false));
        registerSetting(autoMine = new BooleanSetting("AutoMine", "Enable PacketMine when MinePower needs it", false));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Placement reach", 5.0F, 1.0F, 8.0F, 0.1F));
        registerSetting(range = new NumberSetting<>("Range", "Target search range", 4.0F, 1.0F, 8.0F, 0.1F));
        registerSetting(updateDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between action attempts", 0.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(instant = new BooleanSetting("Instant", "Skip optional stage-window delays (confirmation is still required)", true));
        registerSetting(posUpdateDelay = new NumberSetting<>("PosUpdateDelay", "Milliseconds before retrying plan search", 500.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(stageSetting = new NumberSetting<>("Stage", "Length of the optional stage cycle", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(pistonStage = new NumberSetting<>("PistonStage", "Stage window that places the piston", 1.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(pistonMaxStage = new NumberSetting<>("PistonMaxStage", "Last piston stage", 1.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(powerStage = new NumberSetting<>("PowerStage", "Stage window that powers the piston", 3.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(powerMaxStage = new NumberSetting<>("PowerMaxStage", "Last power stage", 3.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(crystalStage = new NumberSetting<>("CrystalStage", "Stage window that places the crystal", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(crystalMaxStage = new NumberSetting<>("CrystalMaxStage", "Last crystal stage", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(fireStage = new NumberSetting<>("FireStage", "Stage window that lights the crystal", 2.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(fireMaxStage = new NumberSetting<>("FireMaxStage", "Last fire stage", 2.0F, 1.0F, 10.0F, 1.0F));

        instance = this;
    }

    @Override
    public void onEnable() {
        resetPlan();
        planWorld = mc.world;
        timer.rewind(-1_000_000L);
        planTimer.rewind(-1_000_000L);
    }

    @Override
    public void onDisable() {
        resetPlan();
        planWorld = null;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator()) {
            resetPlan();
            return;
        }
        if (planWorld != mc.world) {
            resetPlan();
            planWorld = mc.world;
        }

        PlayerEntity closest = CombatUtil.getClosestEnemy(range.getCurrentValue());
        if (plan != null && target != null && !target.isAlive()) resetPlan();
        if (plan != null && !mayKeepCurrentTarget(closest)) resetPlan();
        if (plan == null) target = closest;

        if (onlyGround.getCurrentValue() && !mc.player.isOnGround()) return;
        if (onlyStatic.getCurrentValue() && MovementUtil.isMoving()) return;

        updatePending();
        if (plan != null && phase == Phase.DETONATE) {
            EnderCrystalEntity crystal = findPlannedCrystal();
            if (crystal == null) {
                finishPlan();
                return;
            }
            if (safeToDetonate(crystal) && (!mc.player.isHandActive() || !noEating.getCurrentValue() || eatingBreak.getCurrentValue())) {
                CombatUtil.attackCrystal(crystal, rotate.getCurrentValue(), false);
            }
        }

        if (noEating.getCurrentValue() && mc.player.isHandActive()) return;
        if (plan == null) {
            if (closest == null || !planTimer.hasPassed((long) (float) posUpdateDelay.getCurrentValue())) return;
            planTimer.reset();
            plan = PistonPlanHelper.findCrystalPlan(closest, placeRange.getCurrentValue(), rotate.getCurrentValue());
            if (plan == null) return;
            target = closest;
            targetId = closest.getUniqueID();
            planWorld = mc.world;
            attempts = 0;
            stage = 0;
            placedPower = false;
            firePos = null;
            if (PistonPlanHelper.isPiston(plan.pistonPos, plan.facing)
                    && PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)
                    && PistonPlanHelper.isPistonExtended(plan.pistonPos, plan.facing)) {
                phase = Phase.WAIT_EXTENSION;
                retryTimer.reset();
            } else {
                phase = plan.pistonExists ? Phase.PLACE_CRYSTAL : Phase.PLACE_PISTON;
            }
        }

        if (!timer.hasPassed((long) (float) updateDelay.getCurrentValue())) return;
        timer.reset();
        advanceStage();
        processPhase();
    }

    private void updatePending() {
        if (plan == null) return;
        switch (phase) {
            case WAIT_PISTON:
                if (PistonPlanHelper.isPiston(plan.pistonPos, plan.facing)) {
                    attempts = 0;
                    retryTimer.reset();
                    phase = BlockPlace.hasCrystal(plan.crystalPos) ? nextAfterCrystal()
                            : Phase.PLACE_CRYSTAL;
                } else if (retryTimer.hasPassed(500L)) {
                    retryOrReset(Phase.PLACE_PISTON);
                }
                break;
            case WAIT_CRYSTAL:
                if (BlockPlace.hasCrystal(plan.crystalPos)) {
                    attempts = 0;
                    retryTimer.reset();
                    phase = nextAfterCrystal();
                } else if (retryTimer.hasPassed(600L)) {
                    retryOrReset(Phase.PLACE_CRYSTAL);
                }
                break;
            case WAIT_POWER:
                if (BlockPlace.getBlock(plan.powerPos) == Blocks.REDSTONE_BLOCK) {
                    placedPower = true;
                    attempts = 0;
                    retryTimer.reset();
                    phase = Phase.WAIT_EXTENSION;
                } else if (retryTimer.hasPassed(500L)) {
                    retryOrReset(Phase.PLACE_POWER);
                }
                break;
            case WAIT_EXTENSION:
                if (findPlannedCrystal() == null) {
                    finishPlan();
                } else if (PistonPlanHelper.isPistonExtended(plan.pistonPos, plan.facing)) {
                    phase = fire.getCurrentValue() ? Phase.PLACE_FIRE : Phase.DETONATE;
                    attempts = 0;
                    retryTimer.reset();
                } else if (retryTimer.elapsed() > 1600L) {
                    resetPlan();
                }
                break;
            case WAIT_FIRE:
                if (firePos != null && BlockPlace.getBlock(firePos) == Blocks.FIRE) {
                    phase = Phase.DETONATE;
                    retryTimer.reset();
                } else if (findPlannedCrystal() == null) {
                    finishPlan();
                } else if (retryTimer.hasPassed(500L)) {
                    retryOrReset(Phase.PLACE_FIRE);
                }
                break;
            default:
                break;
        }
    }

    private Phase nextAfterCrystal() {
        if (PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)) {
            retryTimer.reset();
            return Phase.WAIT_EXTENSION;
        }
        return Phase.PLACE_POWER;
    }

    private void retryOrReset(Phase retryPhase) {
        if (attempts >= 3) {
            resetPlan();
        } else {
            phase = retryPhase;
        }
    }

    private void advanceStage() {
        int loop = Math.max(1, (int) (float) stageSetting.getCurrentValue());
        stage = stage >= loop ? 1 : stage + 1;
    }

    private boolean stageOpen(NumberSetting<Float> start, NumberSetting<Float> end) {
        if (instant.getCurrentValue()) return true;
        int loop = Math.max(1, (int) (float) stageSetting.getCurrentValue());
        int first = Math.max(1, Math.min(loop, (int) (float) start.getCurrentValue()));
        int last = Math.max(first, Math.min(loop, (int) (float) end.getCurrentValue()));
        return stage >= first && stage <= last;
    }

    private void processPhase() {
        if (plan == null) return;
        switch (phase) {
            case PLACE_PISTON:
                if (stageOpen(pistonStage, pistonMaxStage)) placePiston();
                break;
            case PLACE_CRYSTAL:
                if (stageOpen(crystalStage, crystalMaxStage)) placeCrystal();
                break;
            case PLACE_POWER:
                if (stageOpen(powerStage, powerMaxStage)) placePower();
                break;
            case PLACE_FIRE:
                if (stageOpen(fireStage, fireMaxStage)) placeFireOrAttack();
                break;
            case WAIT_EXTENSION:
                if (PistonPlanHelper.isPistonExtended(plan.pistonPos, plan.facing)) {
                    phase = fire.getCurrentValue() ? Phase.PLACE_FIRE : Phase.DETONATE;
                } else if (PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)
                        && retryTimer.elapsed() > 1600L) {
                    resetPlan();
                }
                break;
            case DETONATE:
                if (findPlannedCrystal() == null) finishPlan();
                break;
            case CLEANUP:
                finishPlan();
                break;
            default:
                break;
        }
    }

    private void placePiston() {
        if (PistonPlanHelper.isPiston(plan.pistonPos, plan.facing)) {
            phase = BlockPlace.hasCrystal(plan.crystalPos) ? nextAfterCrystal() : Phase.PLACE_CRYSTAL;
            return;
        }
        int slot = InventorySwitch.findBlock(Blocks.PISTON);
        if (slot == -1) return;
        int old = mc.player.inventory.currentItem;
        try {
            InventorySwitch.switchToSlot(slot);
            if (rotate.getCurrentValue()) PistonPlanHelper.aimForPiston(plan.facing);
            if (!BlockPlace.tryPlace(plan.pistonPos, false, placeRange.getCurrentValue(), false)) return;
            attempts++;
            retryTimer.reset();
            phase = Phase.WAIT_PISTON;
        } finally {
            if (mc.player != null && old != slot) InventorySwitch.switchToSlot(old);
        }
    }

    private void placeCrystal() {
        if (BlockPlace.hasCrystal(plan.crystalPos)) {
            phase = nextAfterCrystal();
            return;
        }
        if (!BlockPlace.canPlaceCrystal(plan.crystalPos)) {
            resetPlan();
            return;
        }
        int slot = InventorySwitch.findItem(Items.END_CRYSTAL);
        if (slot == -1) return;
        int old = mc.player.inventory.currentItem;
        try {
            InventorySwitch.switchToSlot(slot);
            if (!BlockPlace.placeCrystal(plan.crystalPos, rotate.getCurrentValue())) return;
            attempts++;
            retryTimer.reset();
            phase = Phase.WAIT_CRYSTAL;
        } finally {
            if (mc.player != null && old != slot) InventorySwitch.switchToSlot(old);
        }
    }

    private void placePower() {
        if (BlockPlace.getBlock(plan.powerPos) == Blocks.REDSTONE_BLOCK) {
            phase = Phase.WAIT_EXTENSION;
            retryTimer.reset();
            return;
        }
        if (!safePlannedExplosion()) {
            resetPlan();
            return;
        }
        int slot = InventorySwitch.findBlock(Blocks.REDSTONE_BLOCK);
        if (slot == -1) return;
        int old = mc.player.inventory.currentItem;
        try {
            InventorySwitch.switchToSlot(slot);
            if (!BlockPlace.tryPlace(plan.powerPos, rotate.getCurrentValue(), placeRange.getCurrentValue(), false)) return;
            attempts++;
            retryTimer.reset();
            phase = Phase.WAIT_POWER;
        } finally {
            if (mc.player != null && old != slot) InventorySwitch.switchToSlot(old);
        }
    }

    private void placeFireOrAttack() {
        EnderCrystalEntity crystal = findPlannedCrystal();
        if (crystal == null) {
            finishPlan();
            return;
        }
        if (!safeToDetonate(crystal)) {
            resetPlan();
            return;
        }
        int flint = InventorySwitch.findItem(Items.FLINT_AND_STEEL);
        if (flint == -1) {
            phase = Phase.DETONATE;
            return;
        }
        List<BlockPos> candidates = fireCandidates(crystal);
        int old = mc.player.inventory.currentItem;
        try {
            InventorySwitch.switchToSlot(flint);
            for (BlockPos candidate : candidates) {
                if (!BlockPlace.validPos(candidate) || BlockPlace.getBlock(candidate) == Blocks.FIRE) {
                    if (BlockPlace.getBlock(candidate) == Blocks.FIRE) {
                        firePos = candidate.toImmutable();
                        phase = Phase.DETONATE;
                        return;
                    }
                    continue;
                }
                BlockPos support = candidate.down();
                if (!BlockPlace.canReplace(candidate) || !BlockPlace.canClick(support)
                        || BlockPlace.center(support).distanceTo(mc.player.getEyePosition(1.0F)) > placeRange.getCurrentValue()
                        || !BlockPlace.canSeeWithFilter(support, Direction.UP, false)
                        || !new AxisAlignedBB(candidate).intersects(crystal.getBoundingBox())) {
                    continue;
                }
                if (BlockPlace.clickBlock(support, Direction.UP, rotate.getCurrentValue(), Hand.MAIN_HAND)) {
                    firePos = candidate.toImmutable();
                    attempts++;
                    retryTimer.reset();
                    phase = Phase.WAIT_FIRE;
                    return;
                }
            }
            // If fire cannot be placed safely/legally, use the normal crystal attack path.
            phase = Phase.DETONATE;
        } finally {
            if (mc.player != null && old != flint) InventorySwitch.switchToSlot(old);
        }
    }

    private List<BlockPos> fireCandidates(EnderCrystalEntity crystal) {
        BlockPos center = new BlockPos(crystal.getPosX(), crystal.getPosY(), crystal.getPosZ());
        List<BlockPos> positions = new ArrayList<>();
        positions.add(center);
        positions.add(center.up());
        for (Direction direction : Direction.Plane.HORIZONTAL) positions.add(center.offset(direction));
        for (Direction direction : Direction.Plane.HORIZONTAL) positions.add(center.offset(direction).up());
        return positions;
    }

    private EnderCrystalEntity findPlannedCrystal() {
        if (plan == null || plan.crystalPos == null) return null;
        for (int offset = 0; offset <= 2; offset++) {
            BlockPos cell = plan.crystalPos.offset(plan.facing, offset);
            for (EnderCrystalEntity crystal : BlockPlace.getCrystals(cell)) {
                if (crystal.isAlive()) return crystal;
            }
        }
        return null;
    }

    private boolean safePlannedExplosion() {
        EnderCrystalEntity crystal = findPlannedCrystal();
        if (crystal != null) return safeToDetonate(crystal);
        return safeAt(plan.crystalPos) && safeAt(plan.crystalPos.offset(plan.facing));
    }

    private boolean safeToDetonate(EnderCrystalEntity crystal) {
        if (!safety.getCurrentValue()) return true;
        Vector3d actual = crystal.getPositionVec();
        float currentDamage = ExplosionDamage.crystal(actual, mc.player, false);
        float pushedDamage = ExplosionDamage.crystal(BlockPlace.center(plan.crystalPos.offset(plan.facing)), mc.player, false);
        return Math.max(currentDamage, pushedDamage) < ExplosionDamage.effectiveHealth(mc.player) - 0.5F;
    }

    private boolean safeAt(BlockPos pos) {
        if (!safety.getCurrentValue()) return true;
        float damage = ExplosionDamage.crystal(pos, mc.player, false);
        return damage < ExplosionDamage.effectiveHealth(mc.player) - 0.5F;
    }

    private boolean mayKeepCurrentTarget(PlayerEntity closest) {
        if (target == null || !target.isAlive() || target.world != mc.world || targetId == null
                || !targetId.equals(target.getUniqueID())) return false;
        if (phase == Phase.WAIT_EXTENSION || phase == Phase.PLACE_FIRE || phase == Phase.WAIT_FIRE
                || phase == Phase.DETONATE || phase == Phase.CLEANUP) {
            return true;
        }
        // A submitted power placement is allowed to finish its acknowledgement before retargeting.
        if (phase == Phase.WAIT_POWER) return true;
        return closest != null && targetId.equals(closest.getUniqueID())
                && new AxisAlignedBB(plan.targetCell).intersects(closest.getBoundingBox());
    }

    private void finishPlan() {
        if (minePower.getCurrentValue() && placedPower && plan != null
                && BlockPlace.getBlock(plan.powerPos) == Blocks.REDSTONE_BLOCK) {
            phase = Phase.CLEANUP;
            PacketMine packetMine = PacketMine.instance;
            if (packetMine != null) {
                if (autoMine.getCurrentValue() && !packetMine.isEnabled()) packetMine.setEnabled(true);
                if (packetMine.isEnabled()) {
                    if (!retryTimer.hasPassed(450L)) return;
                    if (attempts >= 3) {
                        resetPlan();
                        planTimer.reset();
                        return;
                    }
                    if (!packetMine.mineAuto(plan.powerPos)) {
                        attempts++;
                        retryTimer.reset();
                        phase = Phase.CLEANUP;
                        return;
                    }
                }
            }
        }
        resetPlan();
        planTimer.reset();
    }

    private void resetPlan() {
        plan = null;
        target = null;
        targetId = null;
        phase = Phase.IDLE;
        firePos = null;
        attempts = 0;
        stage = 0;
    }
}

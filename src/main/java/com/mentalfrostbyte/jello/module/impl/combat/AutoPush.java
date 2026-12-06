package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.player.PacketMine;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.UUID;

public class AutoPush extends Module {

    public static AutoPush instance;

    private final BooleanSetting rotate;
    private final BooleanSetting selfGround;
    private final BooleanSetting onlyGround;
    private final BooleanSetting usingPause;
    private final BooleanSetting autoDisable;
    private final BooleanSetting mine;
    private final BooleanSetting autoMine;
    private final NumberSetting<Float> updateDelay;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> placeRange;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Chronometer retryTimer = new Chronometer();
    private enum Phase { IDLE, PLACE_PISTON, WAIT_PISTON, PLACE_POWER, WAIT_POWER, WAIT_EXTENSION }

    private Phase phase = Phase.IDLE;
    private PistonPlanHelper.Plan plan;
    private UUID targetId;
    private PlayerEntity planTarget;
    private net.minecraft.world.World planWorld;
    private boolean placedPower;
    private int attempts;

    public AutoPush() {
        super(ModuleCategory.COMBAT, "AutoPush", "Pushes enemies out of holes with pistons");

        registerSetting(rotate = new BooleanSetting("Rotation", "Aim so the placed piston faces toward the target", true));
        registerSetting(selfGround = new BooleanSetting("SelfGround", "Only work while standing on ground", true));
        registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only push grounded enemies", false));
        registerSetting(usingPause = new BooleanSetting("EatingPause", "Pause while using an item", true));
        registerSetting(autoDisable = new BooleanSetting("AutoDisable", "Turn off when required materials are missing", true));
        registerSetting(mine = new BooleanSetting("Mine", "Mine the redstone block only after extension is confirmed", true));
        registerSetting(autoMine = new BooleanSetting("AutoMine", "Enable PacketMine when Mine needs it", false));
        registerSetting(updateDelay = new NumberSetting<>("Delay", "Milliseconds between placement attempts", 100.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(range = new NumberSetting<>("Range", "Enemy search range", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Block placement reach", 5.0F, 0.0F, 6.0F, 0.1F));

        instance = this;
    }

    @Override
    public void onEnable() {
        resetPlan();
        planWorld = mc.world;
        timer.rewind(-1_000_000L);
    }

    @Override
    public void onDisable() {
        resetPlan();
        planWorld = null;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null) {
            resetPlan();
            return;
        }
        if (planWorld != mc.world) {
            resetPlan();
            planWorld = mc.world;
        }

        PlayerEntity current = CombatUtil.getClosestEnemy(range.getCurrentValue());
        if (plan != null && (phase == Phase.WAIT_POWER || phase == Phase.WAIT_EXTENSION) && planTarget != null) current = planTarget;
        if (plan != null && !isTargetStillValid(current)) resetPlan();
        if (current == null || onlyGround.getCurrentValue() && !current.isOnGround() || !isBoxedIn(current)) {
            if (plan == null) return;
        }

        if (selfGround.getCurrentValue() && !mc.player.isOnGround()) return;
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) return;
        if (!timer.hasPassed((long) (float) updateDelay.getCurrentValue())) return;
        timer.reset();

        if (plan == null) {
            if (current == null || onlyGround.getCurrentValue() && !current.isOnGround() || !isBoxedIn(current)) return;
            plan = PistonPlanHelper.findPushPlan(current, placeRange.getCurrentValue(), rotate.getCurrentValue());
            if (plan == null) return;
            targetId = current.getUniqueID();
            planTarget = current;
            planWorld = mc.world;
            placedPower = false;
            attempts = 0;
            retryTimer.reset();
            if (plan.pistonExists) {
                phase = PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)
                        ? Phase.WAIT_EXTENSION : Phase.PLACE_POWER;
            } else {
                phase = Phase.PLACE_PISTON;
            }
        }

        confirmPending();
        if (plan == null || isWaiting()) return;
        if (!isTargetStillValid(current)) {
            resetPlan();
            return;
        }

        switch (phase) {
            case PLACE_PISTON:
                placePiston();
                break;
            case PLACE_POWER:
                placePower();
                break;
            case WAIT_EXTENSION:
                if (PistonPlanHelper.isPistonExtended(plan.pistonPos, plan.facing)) finishPush();
                else if (retryTimer.hasPassed(1200L)) resetPlan();
                break;
            default:
                break;
        }
    }

    private void confirmPending() {
        if (plan == null) return;
        switch (phase) {
            case WAIT_PISTON:
                if (PistonPlanHelper.isPiston(plan.pistonPos, plan.facing)) {
                    phase = PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)
                            ? Phase.WAIT_EXTENSION : Phase.PLACE_POWER;
                    attempts = 0;
                    retryTimer.reset();
                } else if (retryTimer.hasPassed(450L)) {
                    retryOrReset(Phase.PLACE_PISTON);
                }
                break;
            case WAIT_POWER:
                if (BlockPlace.getBlock(plan.powerPos) == Blocks.REDSTONE_BLOCK) {
                    placedPower = true;
                    phase = Phase.WAIT_EXTENSION;
                    attempts = 0;
                    retryTimer.reset();
                } else if (retryTimer.hasPassed(450L)) {
                    retryOrReset(Phase.PLACE_POWER);
                }
                break;
            default:
                break;
        }
    }

    private boolean isWaiting() {
        return phase == Phase.WAIT_PISTON || phase == Phase.WAIT_POWER;
    }

    private void retryOrReset(Phase retryPhase) {
        if (attempts >= 3) {
            resetPlan();
        } else {
            phase = retryPhase;
        }
    }

    private void placePiston() {
        if (PistonPlanHelper.isPiston(plan.pistonPos, plan.facing)) {
            phase = PistonPlanHelper.hasPower(plan.pistonPos, plan.facing)
                    ? Phase.WAIT_EXTENSION : Phase.PLACE_POWER;
            return;
        }
        int slot = InventorySwitch.findBlock(Blocks.PISTON);
        if (slot == -1) {
            missingMaterials();
            return;
        }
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

    private void placePower() {
        if (BlockPlace.getBlock(plan.powerPos) == Blocks.REDSTONE_BLOCK) {
            phase = Phase.WAIT_EXTENSION;
            return;
        }
        int slot = InventorySwitch.findBlock(Blocks.REDSTONE_BLOCK);
        if (slot == -1) {
            missingMaterials();
            return;
        }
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

    private void finishPush() {
        if (mine.getCurrentValue() && placedPower) {
            PacketMine packetMine = PacketMine.instance;
            if (packetMine != null) {
                if (autoMine.getCurrentValue() && !packetMine.isEnabled()) packetMine.setEnabled(true);
                if (packetMine.isEnabled()) {
                    if (!retryTimer.hasPassed(450L)) return;
                    if (attempts >= 3) {
                        resetPlan();
                        return;
                    }
                    if (!packetMine.mineAuto(plan.powerPos)) {
                        attempts++;
                        retryTimer.reset();
                        return;
                    }
                }
            }
        }
        resetPlan();
    }

    private void missingMaterials() {
        if (autoDisable.getCurrentValue()) setEnabled(false);
        else resetPlan();
    }

    private boolean isTargetStillValid(PlayerEntity current) {
        if (plan == null || targetId == null || planTarget == null || !planTarget.isAlive()
                || planTarget.world != mc.world || !targetId.equals(planTarget.getUniqueID())) return false;
        if (phase == Phase.WAIT_POWER || phase == Phase.WAIT_EXTENSION) return true;
        return current != null && targetId.equals(current.getUniqueID())
                && new AxisAlignedBB(plan.targetCell).intersects(current.getBoundingBox());
    }

    private boolean isBoxedIn(PlayerEntity enemy) {
        BlockPos feet = new BlockPos(enemy.getPosX(), enemy.getPosY(), enemy.getPosZ());
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (mc.world.getBlockState(feet.offset(direction)).getMaterial().isSolid()) return true;
        }
        return false;
    }

    private void resetPlan() {
        plan = null;
        targetId = null;
        planTarget = null;
        phase = Phase.IDLE;
        placedPower = false;
        attempts = 0;
        retryTimer.reset();
    }
}

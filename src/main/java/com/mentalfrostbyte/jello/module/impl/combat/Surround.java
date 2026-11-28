package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class Surround extends Module {

    public static Surround instance;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting eatPause;
    private final BooleanSetting extend;
    private final BooleanSetting onlySelf;
    private final BooleanSetting enderChest;
    private final BooleanSetting rotate;
    private final BooleanSetting visual;
    private final BooleanSetting usingPause;
    private final BooleanSetting inAir;
    private final BooleanSetting moveDisable;
    private final BooleanSetting jumpDisable;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final List<BlockPos> candidates = new ArrayList<>(10);
    private final List<AxisAlignedBB> bodies = new ArrayList<>(8);
    private final List<Entity> threats = new ArrayList<>(8);
    private final List<EnderCrystalEntity> crystals = new ArrayList<>(4);

    private double startX;
    private double startY;
    private double startZ;
    private int progress;
    private boolean initialized;

    public Surround() {
        super(ModuleCategory.COMBAT, "Surround", "Surrounds your feet with obsidian");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between placement batches", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Blocks placed per batch", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break crystals in the way first", true));
        registerSetting(eatPause = new BooleanSetting("EatingPause", "Do not interrupt eating to break crystals", true));
        registerSetting(extend = new BooleanSetting("Extend", "Also cap the cells grazing your body", true));
        registerSetting(onlySelf = new BooleanSetting("OnlySelf", "Extend only for your own body, not others", false));
        registerSetting(enderChest = new BooleanSetting("EnderChest", "Fall back to ender chest when obsidian runs out", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(visual = new BooleanSetting("Visual", "Turn the camera too, so the rotation is visible", false));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(inAir = new BooleanSetting("InAir", "Keep working while airborne", true));
        registerSetting(moveDisable = new BooleanSetting("MoveDisable", "Turn off when you move too far from the start", true));
        registerSetting(jumpDisable = new BooleanSetting("JumpDisable", "Turn off when you change height", true));

        instance = this;
    }

    @Override
    public void onDisable() {
        initialized = false;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (!initialized) {
            startX = mc.player.getPosX();
            startY = mc.player.getPosY();
            startZ = mc.player.getPosZ();
            initialized = true;
        }
        if (!timer.hasPassed((long) (float) placeDelay.getCurrentValue())) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (!inAir.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (moveDisable.getCurrentValue() && mc.player.getDistanceSq(startX, startY, startZ) > 1.0D) {
            this.setEnabled(false);
            return;
        }
        if (jumpDisable.getCurrentValue() && Math.abs(startY - mc.player.getPosY()) > 0.5D) {
            this.setEnabled(false);
            return;
        }

        timer.reset();

        int slot = findBlockSlot();
        if (slot == -1) {
            this.setEnabled(false);
            return;
        }

        BlockPos feet = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());
        buildBatch(feet);
        if (candidates.isEmpty()) {
            return;
        }

        int limit = Math.max(1, (int) (float) blocksPer.getCurrentValue());
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }

        progress = 0;
        for (BlockPos pos : candidates) {
            if (progress >= limit) {
                break;
            }
            if (placeAt(pos)) {
                progress++;
            }
        }

        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }
    }

    private void buildBatch(BlockPos feet) {
        candidates.clear();
        bodies.clear();
        threats.clear();
        crystals.clear();

        bodies.add(mc.player.getBoundingBox());
        if (!onlySelf.getCurrentValue()) {
            for (PlayerEntity player : mc.world.getPlayers()) {
                if (player != mc.player && player.getDistanceSq(mc.player) < 36.0D) {
                    bodies.add(player.getBoundingBox());
                }
            }
        }

        if (breakCrystal.getCurrentValue()) {
            crystals.addAll(BlockPlace.getEndCrystals(new AxisAlignedBB(feet).grow(2.0D)));
        }

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player != mc.player && player.getDistanceSq(mc.player) < 64.0D) {
                threats.add(player);
            }
        }
        threats.addAll(crystals);

        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        for (Direction direction : sides) {
            BlockPos base = feet.offset(direction);
            candidates.add(base);
            if (extend.getCurrentValue() && intersectsBody(base)) {
                candidates.add(base.up());
            }
        }
        candidates.add(feet.down());

        if (!mc.player.isOnGround()) {
            candidates.sort(Comparator.comparingDouble(pos -> pos.getY() == feet.getY() - 1 ? -1.0D : threat(pos)));
        } else {
            candidates.sort(Comparator.comparingDouble(this::threat));
        }
    }

    private double threat(BlockPos pos) {
        double best = 64.0D;
        for (Entity entity : threats) {
            double dx = entity.getPosX() - (pos.getX() + 0.5D);
            double dy = entity.getPosY() - (pos.getY() + 0.5D);
            double dz = entity.getPosZ() - (pos.getZ() + 0.5D);
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < best) {
                best = distance;
            }
        }
        return best;
    }

    private boolean placeAt(BlockPos pos) {
        Direction side = BlockPlace.getPlaceSide(pos, 6.0D);
        if (side == null || !BlockPlace.canReplace(pos) || BlockPlace.hasEntity(pos, true)) {
            return false;
        }

        if (!crystals.isEmpty()) {
            for (EnderCrystalEntity crystal : crystals) {
                if (crystal.getBoundingBox().intersects(new AxisAlignedBB(pos))) {
                    CombatUtil.attackCrystal(crystal, false, eatPause.getCurrentValue());
                    break;
                }
            }
        }

        if (rotate.getCurrentValue()) {
            Rotations.look(pos.offset(side), side.getOpposite(), visual.getCurrentValue());
        }
        BlockPlace.clickBlock(pos.offset(side), side.getOpposite(), false, Hand.MAIN_HAND);
        return true;
    }

    private int findBlockSlot() {
        int obsidian = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (obsidian != -1) {
            return obsidian;
        }
        if (enderChest.getCurrentValue()) {
            return InventorySwitch.findBlock(Blocks.ENDER_CHEST);
        }
        return -1;
    }

    private boolean intersectsBody(BlockPos pos) {
        AxisAlignedBB box = new AxisAlignedBB(pos);
        for (AxisAlignedBB body : bodies) {
            if (body.intersects(box)) {
                return true;
            }
        }
        return false;
    }
}

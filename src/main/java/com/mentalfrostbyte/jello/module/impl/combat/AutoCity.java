package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.player.PacketMine;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Breaks the obsidian cage around a target so the crystal modules have something to work with.
 *
 * <p>Three layers, cheapest first: the cell the target is standing in (Burrow), the cell at head height
 * (Face), the cell below the feet (Down). If those are already air, it walks the four horizontal neighbours and
 * mines any wall whose upper half is open, which is the block that stops a crystal from reaching the target's
 * side. Every break is handed to {@link PacketMine}, so the city is dug with the same packet timing as a
 * manual packet-mine instead of fighting it for the same click.</p>
 */
public class AutoCity extends Module {

    private final NumberSetting<Float> targetRange;
    private final NumberSetting<Float> range;
    private final BooleanSetting burrow;
    private final BooleanSetting face;
    private final BooleanSetting down;
    private final BooleanSetting surround;

    public AutoCity() {
        super(ModuleCategory.COMBAT, "AutoCity", "Mines the obsidian cage around a target");

        this.registerSetting(targetRange = new NumberSetting<Float>("TargetRange", "Enemy search range", 6.0F, 0.0F, 8.0F, 0.1F));
        this.registerSetting(range = new NumberSetting<Float>("Range", "Break reach", 5.0F, 0.0F, 8.0F, 0.1F));
        this.registerSetting(burrow = new BooleanSetting("Burrow", "Mine the cell the target stands in", true));
        this.registerSetting(face = new BooleanSetting("Face", "Mine the cell at head height", true));
        this.registerSetting(down = new BooleanSetting("Down", "Mine the cell below the feet", false));
        this.registerSetting(surround = new BooleanSetting("Surround", "Mine open-topped walls around the target", true));
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null || PacketMine.instance == null) {
            return;
        }

        PlayerEntity target = CombatUtil.getClosestEnemy(this.targetRange.getCurrentValue());
        if (target == null) {
            return;
        }

        BlockPos center = new BlockPos(target.getPosX(), target.getPosY(), target.getPosZ());
        if (this.isAlreadyDigging(center)) {
            return;
        }

        if (this.breakBodyCells(center)) {
            return;
        }
        if (this.breakSurround(center)) {
            return;
        }
    }

    /** True while PacketMine is already working on a cell within three blocks of the target. */
    private boolean isAlreadyDigging(BlockPos center) {
        BlockPos current = PacketMine.getBreakPos();
        if (current == null) {
            return false;
        }
        double dx = current.getX() - center.getX();
        double dy = current.getY() - center.getY();
        double dz = current.getZ() - center.getZ();
        return dx * dx + dy * dy + dz * dz <= 9.0D;
    }

    private boolean breakBodyCells(BlockPos center) {
        java.util.List<Double> yOffsets = new java.util.ArrayList<>();
        if (this.down.getCurrentValue()) {
            yOffsets.add(-1.0D);
        }
        if (this.burrow.getCurrentValue()) {
            yOffsets.add(0.0D);
        }
        if (this.face.getCurrentValue()) {
            yOffsets.add(1.0D);
        }
        if (yOffsets.isEmpty()) {
            return false;
        }
        double[] xzOffsets = new double[]{0.3D, -0.3D, 0.0D};

        for (double y : yOffsets) {
            for (double x : xzOffsets) {
                for (double z : xzOffsets) {
                    BlockPos pos = new BlockPos(center.getX() + x, center.getY() + y, center.getZ() + z);
                    if (this.canBreak(pos)) {
                        PacketMine.instance.mine(pos);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Walks the four horizontal sides and mines the nearest obsidian wall whose top half is air, so a crystal
     * placed against that wall can see the target instead of being blocked by the cage.
     */
    private boolean breakSurround(BlockPos center) {
        if (!this.surround.getCurrentValue()) {
            return false;
        }

        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        Vector3d eye = mc.player.getEyePosition(1.0F);

        for (Direction direction : Direction.Plane.HORIZONTAL) {
            for (int y = 0; y <= 1; y++) {
                BlockPos wall = center.offset(direction).up(y);
                if (!this.canBreak(wall)) {
                    continue;
                }
                if (!BlockPlace.canReplace(wall.up())) {
                    continue;
                }
                double distance = eye.distanceTo(faceCenter(wall));
                distance *= distance;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = wall;
                }
            }
        }

        if (best != null) {
            PacketMine.instance.mine(best);
            return true;
        }
        return false;
    }

    private boolean canBreak(BlockPos pos) {
        if (!isCityBlock(BlockPlace.getBlock(pos))) {
            return false;
        }
        Vector3d eye = mc.player.getEyePosition(1.0F);
        return eye.distanceTo(faceCenter(pos)) <= this.range.getCurrentValue();
    }

    private static Vector3d faceCenter(BlockPos pos) {
        return new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    /** Blocks a target actually burrows in; bedrock is deliberate so a cage floor is never queued forever. */
    private static boolean isCityBlock(Block block) {
        return block == Blocks.OBSIDIAN
                || block == Blocks.CRYING_OBSIDIAN
                || block == Blocks.ENDER_CHEST
                || block == Blocks.NETHERITE_BLOCK
                || block == Blocks.RESPAWN_ANCHOR;
    }
}

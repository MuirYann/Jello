package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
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
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AutoCity extends Module {
    private final NumberSetting<Float> targetRange, range;
    private final BooleanSetting burrow, face, down, surround, usingPause, autoMine;
    private BlockPos owned;

    public AutoCity() {
        super(ModuleCategory.COMBAT, "AutoCity", "Mines the obsidian cage around a target");
        registerSetting(targetRange = new NumberSetting<>("TargetRange", "Enemy search range", 6.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(range = new NumberSetting<>("Range", "Break reach", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(burrow = new BooleanSetting("Burrow", "Mine the cells the target actually occupies", true));
        registerSetting(face = new BooleanSetting("Face", "Mine cells at head height", true));
        registerSetting(down = new BooleanSetting("Down", "Mine cells below the target", false));
        registerSetting(surround = new BooleanSetting("Surround", "Open the surrounding walls, preferring crystal bases", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(autoMine = new BooleanSetting("AutoMine", "Enable PacketMine when a city target is found", true));
    }

    @Override public void onDisable() { owned = null; }
    @EventTarget public void onWorldChange(EventLoadWorld event) { owned = null; }

    @EventTarget public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.playerController == null || !mc.player.isAlive()
                || mc.player.isSpectator() || mc.currentScreen != null || PacketMine.instance == null
                || (usingPause.getCurrentValue() && mc.player.isHandActive())) return;
        PacketMine miner = PacketMine.instance;
        BlockPos current = PacketMine.getBreakPos();
        if (shouldContinueOwnedMine(current, owned, miner.isEnabled(), current != null && canBreak(current))) return;
        List<BlockPos> choices = new ArrayList<>();
        for (PlayerEntity target : CombatUtil.getEnemies(targetRange.getCurrentValue())) {
            List<BlockPos> targetChoices = candidates(target);
            if (current != null && targetChoices.contains(current) && canBreak(current) && miner.isEnabled()) return;
            choices.addAll(targetChoices);
        }
        // An unrelated manual mine keeps ownership until it finishes.
        if (current != null && !current.equals(owned) && canBreak(current) && miner.isEnabled()) return;
        for (BlockPos pos : choices) {
            if (!canBreak(pos)) continue;
            if (!miner.isEnabled()) {
                if (!autoMine.getCurrentValue()) return;
                miner.setEnabled(true);
            }
            if (miner.mineAuto(pos)) {
                owned = pos.toImmutable();
                return;
            }
        }
        if (current == null || !current.equals(owned) || !canBreak(current)) owned = null;
    }

    static boolean shouldContinueOwnedMine(BlockPos current, BlockPos owned, boolean packetMineEnabled, boolean breakable) {
        return packetMineEnabled && current != null && current.equals(owned) && breakable;
    }

    private List<BlockPos> candidates(PlayerEntity target) {
        Set<BlockPos> feet = footprint(target);
        Set<BlockPos> body = new LinkedHashSet<>();
        if (burrow.getCurrentValue()) body.addAll(feet);
        if (face.getCurrentValue()) for (BlockPos pos : feet) body.add(pos.up());
        if (down.getCurrentValue()) for (BlockPos pos : feet) body.add(pos.down());
        List<BlockPos> result = new ArrayList<>(body);
        result.sort(Comparator.comparingDouble(pos -> mc.player.getEyePosition(1.0F).squareDistanceTo(BlockPlace.center(pos))));
        if (surround.getCurrentValue()) {
            Set<BlockPos> walls = new LinkedHashSet<>();
            for (BlockPos pos : feet) {
                for (Direction direction : Direction.Plane.HORIZONTAL) {
                    BlockPos wall = pos.offset(direction);
                    if (!feet.contains(wall)) {
                        walls.add(wall);
                        if (!BlockPlace.canReplace(wall.up())) walls.add(wall.up());
                    }
                }
            }
            List<BlockPos> sorted = new ArrayList<>(walls);
            sorted.sort(Comparator.comparingDouble(this::cityScore));
            result.addAll(sorted);
        }
        return result;
    }

    private double cityScore(BlockPos pos) {
        Block base = BlockPlace.getBlock(pos.down());
        boolean crystalBase = (base == Blocks.OBSIDIAN || base == Blocks.BEDROCK) && BlockPlace.canReplace(pos.up());
        return (crystalBase ? 0.0D : 100.0D) + mc.player.getEyePosition(1.0F).squareDistanceTo(BlockPlace.center(pos));
    }

    private Set<BlockPos> footprint(PlayerEntity target) {
        AxisAlignedBB box = target.getBoundingBox().shrink(0.001D);
        Set<BlockPos> cells = new LinkedHashSet<>();
        int y = (int) Math.floor(target.getPosY() + 0.1D);
        for (int x = (int) Math.floor(box.minX); x <= (int) Math.floor(box.maxX); x++) {
            for (int z = (int) Math.floor(box.minZ); z <= (int) Math.floor(box.maxZ); z++) cells.add(new BlockPos(x, y, z));
        }
        return cells;
    }

    private boolean canBreak(BlockPos pos) {
        if (!BlockPlace.validPos(pos) || !isCityBlock(BlockPlace.getBlock(pos)) || !PacketMine.inServerRange(pos)) return false;
        return mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.center(pos)) <= range.getCurrentValue()
                && BlockPlace.getClickSideStrict(pos) != null;
    }

    private static boolean isCityBlock(Block block) {
        return block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN || block == Blocks.ENDER_CHEST
                || block == Blocks.NETHERITE_BLOCK || block == Blocks.RESPAWN_ANCHOR;
    }
}

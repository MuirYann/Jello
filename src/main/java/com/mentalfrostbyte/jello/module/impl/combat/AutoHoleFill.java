package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.HashSet;
import java.util.Set;








public class AutoHoleFill extends Module {

    public static AutoHoleFill instance;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> enemyRange;
    private final NumberSetting<Float> holeRange;
    private final NumberSetting<Float> selfRange;
    private final NumberSetting<Float> predictTicks;
    private final BooleanSetting detectMining;
    private final BooleanSetting rotate;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting usingPause;
    private final BooleanSetting inAirPause;
    private final BooleanSetting web;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Set<BlockPos> attempted = new HashSet<>();
    private int progress;

    public AutoHoleFill() {
        super(ModuleCategory.COMBAT, "AutoHoleFill", "Fills holes around enemies");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between bursts", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Maximum blocks per burst", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Place reach", 5.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(enemyRange = new NumberSetting<>("EnemyRange", "Enemy search range", 6.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(holeRange = new NumberSetting<>("HoleRange", "Search radius around each enemy", 2.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(selfRange = new NumberSetting<>("SelfRange", "Do not fill closer than this to you", 2.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(predictTicks = new NumberSetting<>("Predict", "Target movement prediction", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(detectMining = new BooleanSetting("DetectMining", "Skip blocks being mined", false));
        registerSetting(rotate = new BooleanSetting("Rotate", "Silent rotate before placing", true));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break a crystal in the hole first", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(inAirPause = new BooleanSetting("InAirPause", "Pause while airborne", true));
        registerSetting(web = new BooleanSetting("Web", "Prefer cobwebs over obsidian", true));

        instance = this;
    }

    @Override
    public void onDisable() {
        resetState();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        resetState();
    }

    private void resetState() {
        progress = 0;
        attempted.clear();
        timer.reset();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled()) {
            return;
        }
        if (mc.player == null || mc.world == null) {
            resetState();
            return;
        }
        if (mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isCreative()) {
            return;
        }
        if (!timer.hasPassed((long) (float) placeDelay.getCurrentValue())) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (inAirPause.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findBlockSlot() == -1) {
            return;
        }

        progress = 0;
        attempted.clear();
        double self = selfRange.getCurrentValue();

        for (PlayerEntity enemy : CombatUtil.getEnemies(enemyRange.getCurrentValue())) {
            if (progress >= (int) (float) blocksPer.getCurrentValue()) {
                break;
            }
            Vector3d base = CombatUtil.getEntityPosVec(enemy, (int) (float) predictTicks.getCurrentValue());
            for (BlockPos pos : BlockPlace.getSphere(holeRange.getCurrentValue(), base)) {
                if (new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                        .distanceTo(mc.player.getPositionVec()) <= self) {
                    continue;
                }
                if (isHole(pos)) {
                    tryPlace(pos);
                }
            }
        }
    }

    private void tryPlace(BlockPos pos) {
        if (pos == null || !attempted.add(pos) || progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }
        if (detectMining.getCurrentValue() && PacketMine.instance != null && PacketMine.instance.isMining(pos)) {
            return;
        }
        if (!BlockPlace.canReplace(pos) || BlockPlace.hasEntity(pos, true)) {
            return;
        }
        if (breakCrystal.getCurrentValue() && BlockPlace.hasCrystal(pos)) {
            CombatUtil.attackCrystal(pos, rotate.getCurrentValue(), usingPause.getCurrentValue());
            if (BlockPlace.hasCrystal(pos)) {
                return;
            }
        }

        net.minecraft.block.Block block = getBlockToUse();
        if (block == null) {
            return;
        }
        boolean placed = placeBlock(pos, block);
        if (placed) {
            progress++;
            timer.reset();
        }
    }

    private boolean placeBlock(BlockPos pos, net.minecraft.block.Block block) {
        int hotbar = InventorySwitch.findBlock(block);
        if (hotbar >= 0) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = hotbar != old;
            if (swapped) {
                InventorySwitch.switchToSlot(hotbar);
            }
            try {
                return InventorySwitch.isHolding(block.asItem())
                        && BlockPlace.tryPlace(pos, rotate.getCurrentValue(), placeRange.getCurrentValue(), false);
            } finally {
                if (swapped) {
                    InventorySwitch.switchToSlot(old);
                }
            }
        }

        int container = InventorySwitch.findBlockContainerSlot(block);
        if (container < 9 || container > 44 || !InventorySwitch.canSwapInventory() || InventorySwitch.isSwapPending()) {
            return false;
        }
        int selected = mc.player.inventory.currentItem;
        InventorySwitch.silentSwap(container, selected);
        if (!InventorySwitch.isSwapPending() || !InventorySwitch.isHolding(block.asItem())) {
            if (InventorySwitch.isSwapPending()) {
                InventorySwitch.swapBack();
            }
            return false;
        }
        try {
            return BlockPlace.tryPlace(pos, rotate.getCurrentValue(), placeRange.getCurrentValue(), false);
        } finally {
            InventorySwitch.swapBack();
        }
    }

    private boolean isHole(BlockPos pos) {
        if (!hasHeadRoom(pos) || !isBlastResistantBoundary(pos.down())) {
            return false;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (!isBlastResistantBoundary(pos.offset(direction))
                    && !isDoubleHole(pos, direction)) {
                return false;
            }
        }
        return true;
    }

    private boolean isDoubleHole(BlockPos pos, Direction opening) {
        BlockPos second = pos.offset(opening);
        if (!hasHeadRoom(second) || !isBlastResistantBoundary(second.down())) {
            return false;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (direction != opening && !isBlastResistantBoundary(pos.offset(direction))) {
                return false;
            }
            if (direction != opening.getOpposite() && !isBlastResistantBoundary(second.offset(direction))) {
                return false;
            }
        }
        return true;
    }

    private boolean hasHeadRoom(BlockPos pos) {
        return BlockPlace.validPos(pos) && BlockPlace.validPos(pos.up()) && BlockPlace.validPos(pos.up(2))
                && mc.world.getBlockState(pos).isAir()
                && mc.world.getBlockState(pos.up()).isAir()
                && mc.world.getBlockState(pos.up(2)).isAir();
    }

    private boolean isBlastResistantBoundary(BlockPos pos) {
        if (!BlockPlace.validPos(pos)) {
            return false;
        }
        net.minecraft.block.Block block = mc.world.getBlockState(pos).getBlock();
        return block == Blocks.BEDROCK || block == Blocks.OBSIDIAN;
    }

    private net.minecraft.block.Block getBlockToUse() {
        if (web.getCurrentValue() && hasBlock(Blocks.COBWEB)) {
            return Blocks.COBWEB;
        }
        return hasBlock(Blocks.OBSIDIAN) ? Blocks.OBSIDIAN : null;
    }

    private boolean hasBlock(net.minecraft.block.Block block) {
        return InventorySwitch.findBlock(block) >= 0 || InventorySwitch.findBlockContainerSlot(block) >= 0;
    }

    private int findBlockSlot() {
        net.minecraft.block.Block block = getBlockToUse();
        if (block == null) {
            return -1;
        }
        int slot = InventorySwitch.findBlock(block);
        return slot >= 0 ? slot : InventorySwitch.findBlockContainerSlot(block);
    }
}

package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Traps the player in obsidian: a ring at the feet, a ring at chest height and a cap over the head.
 *
 * <p>Structurally the same placement loop as {@link Surround}, plus the head and chest layers.</p>
 */
public class SelfTrap extends Module {

    public static SelfTrap instance;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting eatPause;
    private final BooleanSetting extend;
    private final BooleanSetting enderChest;
    private final BooleanSetting head;
    private final BooleanSetting feet;
    private final BooleanSetting chest;
    private final BooleanSetting rotate;
    private final BooleanSetting usingPause;
    private final BooleanSetting inAir;
    private final BooleanSetting moveDisable;
    private final BooleanSetting jumpDisable;

    private final Chronometer timer = new Chronometer(1_000_000L);

    private double startX;
    private double startY;
    private double startZ;
    private int progress;
    private boolean initialized;

    public SelfTrap() {
        super(ModuleCategory.COMBAT, "SelfTrap", "Wraps you in obsidian: feet, chest and head");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between placement batches", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Blocks placed per batch", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break crystals in the way first", true));
        registerSetting(eatPause = new BooleanSetting("EatingPause", "Do not interrupt eating to break crystals", true));
        registerSetting(extend = new BooleanSetting("Extend", "Also wall the cells grazing your body", true));
        registerSetting(enderChest = new BooleanSetting("EnderChest", "Fall back to ender chest", true));
        registerSetting(head = new BooleanSetting("Head", "Cap over the head", true));
        registerSetting(feet = new BooleanSetting("Feet", "Ring at the feet", true));
        registerSetting(chest = new BooleanSetting("Chest", "Ring at chest height", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(inAir = new BooleanSetting("InAir", "Keep working while airborne", true));
        registerSetting(moveDisable = new BooleanSetting("AutoDisable", "Turn off when you move too far", true));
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
        progress = 0;

        double distanceToStart = Math.sqrt(mc.player.getDistanceSq(startX, startY, startZ));
        if (moveDisable.getCurrentValue() && distanceToStart > 1.0D) {
            this.setEnabled(false);
            return;
        }
        if (jumpDisable.getCurrentValue() && Math.abs(startY - mc.player.getPosY()) > 0.5D) {
            this.setEnabled(false);
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (!inAir.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findBlockSlot() == -1) {
            this.setEnabled(false);
            return;
        }

        BlockPos pos = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());

        if (head.getCurrentValue()) {
            placeAt(pos.up(2));
        }
        if (feet.getCurrentValue()) {
            doRing(pos);
        }
        if (chest.getCurrentValue()) {
            doRing(pos.up());
        }
    }

    private void doRing(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            if (direction == Direction.UP) {
                continue;
            }
            BlockPos target = pos.offset(direction);
            placeAt(target);
            if (extend.getCurrentValue() && selfIntersect(target)) {
                placeAt(target.up());
            }
        }
    }

    private void placeAt(BlockPos pos) {
        if (pos == null || progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }
        if (!BlockPlace.canPlace(pos, 6.0D, true)) {
            return;
        }
        if (breakCrystal.getCurrentValue()) {
            CombatUtil.attackCrystal(pos, false, eatPause.getCurrentValue());
        } else if (BlockPlace.hasEntity(pos, false)) {
            return;
        }
        if (!placeObsidian(pos)) {
            return;
        }
        progress++;
        timer.reset();
    }

    private boolean placeObsidian(BlockPos pos) {
        int hotbar = findBlockSlot();
        if (hotbar != -1) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = hotbar != old;
            if (swapped) {
                InventorySwitch.switchToSlot(hotbar);
            }
            BlockPlace.place(pos, rotate.getCurrentValue());
            if (swapped) {
                InventorySwitch.switchToSlot(old);
            }
            return true;
        }
        int container = InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN);
        if (container == -1) {
            container = enderChest.getCurrentValue()
                    ? InventorySwitch.findBlockContainerSlot(Blocks.ENDER_CHEST) : -1;
        }
        if (container == -1) {
            return false;
        }
        int hb = mc.player.inventory.currentItem;
        InventorySwitch.silentSwap(container, hb);
        BlockPlace.place(pos, rotate.getCurrentValue());
        InventorySwitch.swapBack();
        return true;
    }

    private int findBlockSlot() {
        int obsidian = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (obsidian != -1) {
            return obsidian;
        }
        return enderChest.getCurrentValue() ? InventorySwitch.findBlock(Blocks.ENDER_CHEST) : -1;
    }

    private static boolean selfIntersect(BlockPos pos) {
        return mc.player.getBoundingBox().intersects(new AxisAlignedBB(pos));
    }
}

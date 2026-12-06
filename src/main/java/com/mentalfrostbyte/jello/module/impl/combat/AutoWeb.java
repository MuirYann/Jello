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
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.LinkedHashSet;
import java.util.Set;








public class AutoWeb extends Module {

    public static AutoWeb instance;


    public static net.minecraft.entity.player.PlayerEntity hudTarget;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final NumberSetting<Float> predictTicks;
    private final BooleanSetting feet;
    private final BooleanSetting face;
    private final BooleanSetting down;
    private final NumberSetting<Float> maxWebs;
    private final NumberSetting<Float> offset;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> targetRange;
    private final BooleanSetting detectMining;
    private final BooleanSetting usingPause;
    private final BooleanSetting rotate;
    private final BooleanSetting inventorySwap;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private int progress;

    public AutoWeb() {
        super(ModuleCategory.COMBAT, "AutoWeb", "Places cobwebs on the target");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between bursts", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Maximum webs per burst", 3.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(predictTicks = new NumberSetting<>("PredictTicks", "Target movement prediction", 2.0F, 0.0F, 50.0F, 1.0F));
        registerSetting(feet = new BooleanSetting("Feet", "Cover the feet layer", true));
        registerSetting(face = new BooleanSetting("Face", "Cover the body layer", true));
        registerSetting(down = new BooleanSetting("Down", "Cover the cell below", true));
        registerSetting(maxWebs = new NumberSetting<>("MaxWebs", "Stop after this many webs per target", 4.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(offset = new NumberSetting<>("Offset", "Lattice offset", 0.25F, 0.0F, 0.3F, 0.01F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Place reach", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(targetRange = new NumberSetting<>("TargetRange", "Enemy search range", 8.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(detectMining = new BooleanSetting("DetectMining", "Skip blocks being mined", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Silent rotate before placing", true));
        registerSetting(inventorySwap = new BooleanSetting("InventorySwap", "Allow hotbar switching", true));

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
        hudTarget = null;
        progress = 0;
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
            resetState();
            return;
        }
        if (!timer.hasPassed((long) (float) placeDelay.getCurrentValue())) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (findWebSlot() == -1) {
            return;
        }

        progress = 0;
        hudTarget = null;
        float offsetValue = offset.getCurrentValue();
        int max = (int) (float) maxWebs.getCurrentValue();
        int prediction = (int) (float) predictTicks.getCurrentValue();

        for (PlayerEntity enemy : CombatUtil.getEnemies(targetRange.getCurrentValue())) {
            if (!isValidWebTarget(enemy)) {
                continue;
            }
            hudTarget = enemy;
            Vector3d base = prediction > 0 ? CombatUtil.getEntityPosVec(enemy, prediction) : enemy.getPositionVec();
            AxisAlignedBB predictedBounds = enemy.getBoundingBox().offset(
                    base.x - enemy.getPosX(), base.y - enemy.getPosY(), base.z - enemy.getPosZ());
            Set<BlockPos> candidates = buildCandidates(base, predictedBounds, offsetValue);

            int webs = 0;
            for (BlockPos pos : candidates) {
                if (mc.world.getBlockState(pos).getBlock() == Blocks.COBWEB) {
                    webs++;
                }
            }
            if (webs >= max) {
                continue;
            }

            for (BlockPos pos : candidates) {
                if (webs >= max || progress >= (int) (float) blocksPer.getCurrentValue()) {
                    break;
                }
                if (mc.world.getBlockState(pos).getBlock() == Blocks.COBWEB) {
                    continue;
                }
                if (placeWeb(pos)) {
                    webs++;
                }
            }
        }
    }

    private boolean isValidWebTarget(PlayerEntity target) {
        return target != null && target.isAlive() && !target.isSpectator() && !target.isCreative()
                && CombatUtil.isValid(target, targetRange.getCurrentValue());
    }



    private Set<BlockPos> buildCandidates(Vector3d base, AxisAlignedBB bounds, float offsetValue) {
        Set<BlockPos> candidates = new LinkedHashSet<>();
        if (down.getCurrentValue()) {
            candidates.add(new BlockPos(base.x, base.y, base.z).down());
        }
        if (feet.getCurrentValue()) {
            addLayerCandidates(candidates, base, bounds, offsetValue, 0.0D);
        }
        if (face.getCurrentValue()) {
            addLayerCandidates(candidates, base, bounds, offsetValue, 1.1D);
        }
        return candidates;
    }

    private void addLayerCandidates(Set<BlockPos> candidates, Vector3d base, AxisAlignedBB bounds,
                                    float offsetValue, double dy) {
        float[] offsets = {0.0F, offsetValue, -offsetValue};
        for (float dx : offsets) {
            for (float dz : offsets) {
                BlockPos pos = new BlockPos(base.x + dx, base.y + dy, base.z + dz);
                if (new AxisAlignedBB(pos).intersects(bounds)) {
                    candidates.add(pos);
                }
            }
        }
    }

    private boolean placeWeb(BlockPos pos) {
        if (progress >= (int) (float) blocksPer.getCurrentValue()) {
            return false;
        }
        if (detectMining.getCurrentValue() && PacketMine.instance != null && PacketMine.instance.isMining(pos)) {
            return false;
        }
        if (!BlockPlace.canReplace(pos)
                || BlockPlace.getPlaceSide(pos, placeRange.getCurrentValue()) == null) {
            return false;
        }

        int slot = findWebSlot();
        if (slot == -1) {
            return false;
        }
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }
        boolean placed;
        try {
            placed = BlockPlace.placeRaw(pos, rotate.getCurrentValue());
        } finally {
            if (swapped) {
                InventorySwitch.switchToSlot(old);
            }
        }
        if (placed) {
            progress++;
            timer.reset();
        }
        return placed;
    }

    private int findWebSlot() {
        if (!inventorySwap.getCurrentValue()) {
            return mc.player.inventory.getStackInSlot(mc.player.inventory.currentItem).getItem() == Blocks.COBWEB.asItem()
                    ? mc.player.inventory.currentItem : -1;
        }
        return InventorySwitch.findItem(Blocks.COBWEB.asItem());
    }
}

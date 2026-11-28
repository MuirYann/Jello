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
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * AutoWeb: fills the target's feet, body and lower cell with cobwebs.
 *
 * <p>Port of Alien's {@code AutoWeb}. The 3x3 offset lattice (0 / +offset / -offset on X and Z) is kept, as is
 * the web counter that stops at {@code MaxWebs}. The only shape change is that the silent rotation lives in
 * {@link BlockPlace#place} instead of a separate LookAtEvent.</p>
 */
public class AutoWeb extends Module {

    public static AutoWeb instance;

    /** Last enemy this pass placed against, exposed for TargetHUD. */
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

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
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

        for (PlayerEntity enemy : CombatUtil.getEnemies(targetRange.getCurrentValue())) {
            hudTarget = enemy;
            Vector3d base = (int) (float) predictTicks.getCurrentValue() > 0
                    ? CombatUtil.getEntityPosVec(enemy, (int) (float) predictTicks.getCurrentValue())
                    : enemy.getPositionVec();

            int webs = countWebs(enemy, base, offsetValue);

            // Leg cell first: the target stands inside it, so a single web pins them immediately. The old code
            // targeted y - 0.8, which is the solid floor block they stand on and can never be replaced.
            if (down.getCurrentValue() && placeWeb(new BlockPos(base.x, base.y, base.z))) {
                webs++;
            }

            if (webs >= max) {
                continue;
            }

            if (feet.getCurrentValue()) {
                webs = placeLayer(enemy, base, offsetValue, 0.0D, webs, max);
            }
            if (face.getCurrentValue() && webs < max) {
                placeLayer(enemy, base, offsetValue, 1.1D, webs, max);
            }
        }
    }

    /** Number of existing cobwebs already overlapping the target's cell lattice. */
    private int countWebs(PlayerEntity target, Vector3d base, float offsetValue) {
        int webs = 0;
        for (float x : new float[]{0.0F, offsetValue, -offsetValue}) {
            for (float z : new float[]{0.0F, offsetValue, -offsetValue}) {
                for (float y : new float[]{0.0F, 1.0F, -1.0F}) {
                    BlockPos pos = new BlockPos(base.x + x, base.y + y, base.z + z);
                    if (new AxisAlignedBB(pos).intersects(target.getBoundingBox())
                            && mc.world.getBlockState(pos).getBlock() == Blocks.COBWEB) {
                        webs++;
                    }
                }
            }
        }
        return webs;
    }

    private int placeLayer(PlayerEntity target, Vector3d base, float offsetValue, double dy, int webs, int max) {
        for (float x : new float[]{0.0F, offsetValue, -offsetValue}) {
            for (float z : new float[]{0.0F, offsetValue, -offsetValue}) {
                BlockPos pos = new BlockPos(base.x + x, base.y + dy, base.z + z);
                if (new AxisAlignedBB(pos).intersects(target.getBoundingBox()) && placeWeb(pos)) {
                    webs++;
                    if (webs >= max) {
                        return webs;
                    }
                }
            }
        }
        return webs;
    }

    private boolean placeWeb(BlockPos pos) {
        if (progress >= (int) (float) blocksPer.getCurrentValue()) {
            return false;
        }
        if (detectMining.getCurrentValue() && PacketMine.instance.isMining(pos)) {
            return false;
        }
        if (!mc.world.getBlockState(pos).getMaterial().isReplaceable()) {
            return false;
        }
        // Entity overlap is deliberately not checked: a cobweb in the cell the target occupies is exactly the
        // point, and vanilla accepts that placement.
        if (mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.center(pos)) > placeRange.getCurrentValue()) {
            return false;
        }
        int slot = findWebSlot();
        if (slot == -1) {
            return false;
        }

        int old = mc.player.inventory.currentItem;
        if (slot != old) {
            InventorySwitch.switchToSlot(slot);
        }
        boolean placed = BlockPlace.placeRaw(pos, rotate.getCurrentValue());
        if (slot != old) {
            InventorySwitch.switchToSlot(old);
        }
        if (placed) {
            progress++;
        }
        return placed;
    }

    private int findWebSlot() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == Blocks.COBWEB.asItem()) {
                return i;
            }
        }
        return -1;
    }
}

package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.combat.ExplosionDamage;
import com.mentalfrostbyte.jello.util.game.network.LatencyTracker;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.game.world.VisibilityUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.HashMap;
import java.util.Map;













public class AutoAnchor extends Module {

    public static AutoAnchor instance;

    private final NumberSetting<Float> range;
    private final NumberSetting<Float> targetRange;
    private final NumberSetting<Float> wallRange;
    private final NumberSetting<Float> minDamage;
    private final NumberSetting<Float> maxSelfDamage;
    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> chargeTarget;
    private final ModeSetting mode;
    private final BooleanSetting noSuicide;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting rotate;
    private final BooleanSetting usingPause;
    private final BooleanSetting assist;
    private final BooleanSetting inhibit;
    private final BooleanSetting instant;
    private final BooleanSetting latencyComp;
    private final BooleanSetting visual;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Chronometer calcTimer = new Chronometer(1_000_000L);
    private final Map<Block, Integer> borrowedHotbar = new HashMap<>();
    private final Map<Block, Integer> borrowedContainer = new HashMap<>();

    private BlockPos currentPos;
    public PlayerEntity displayTarget;
    private int placeFails;
    private boolean forceRecalc;

    public AutoAnchor() {
        super(ModuleCategory.COMBAT, "AutoAnchor", "Respawn-anchor aura");

        registerSetting(range = new NumberSetting<>("Range", "Anchor place reach", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(targetRange = new NumberSetting<>("TargetRange", "Enemy search range", 8.0F, 0.1F, 12.0F, 0.1F));
        registerSetting(wallRange = new NumberSetting<>("WallRange", "Reach through walls", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(minDamage = new NumberSetting<>("Min", "Minimum damage to place for", 4.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(maxSelfDamage = new NumberSetting<>("MaxSelf", "Maximum self damage", 8.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(placeDelay = new NumberSetting<>("Delay", "Milliseconds between phases", 0.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(chargeTarget = new NumberSetting<>("Charge", "Glowstone charges before detonating (MaxCharge mode)", 4.0F, 1.0F, 4.0F, 1.0F));

        registerSetting(mode = new ModeSetting("Mode", "Immediate detonates as soon as one charge lands, MaxCharge fills first",
                "Immediate", "Immediate", "MaxCharge"));

        registerSetting(noSuicide = new BooleanSetting("NoSuicide", "Never detonate if it would kill you", true));
        registerSetting(breakCrystal = new BooleanSetting("BreakCrystal", "Break a crystal in the anchor cell", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Silent rotate while interacting", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(assist = new BooleanSetting("Assist", "Charge and detonate anchors you placed by hand", true));
        registerSetting(inhibit = new BooleanSetting("Inhibit", "Clear the cell client-side after detonation", true));
        registerSetting(instant = new BooleanSetting("Instant", "Charge and detonate in the same tick (Immediate mode)", true));
        registerSetting(latencyComp = new BooleanSetting("LatencyComp", "Add the measured RTT to the delay", true));
        registerSetting(visual = new BooleanSetting("Visual", "Walk the camera onto the anchor instead of snapping", true));

        instance = this;
    }

    @Override
    public void onDisable() {
        this.restoreBorrowed();
        BlockPlace.visual = false;
        this.currentPos = null;
        this.displayTarget = null;
        this.forceRecalc = false;
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        LatencyTracker.observeSend(event.packet);
    }


    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        IPacket<?> packet = event.packet;
        LatencyTracker.observeReceive(packet);

        if (packet instanceof SChangeBlockPacket) {
            SChangeBlockPacket change = (SChangeBlockPacket) packet;
            if (this.currentPos != null && change.getPos().equals(this.currentPos)) {
                this.timer.rewind(10_000L);
            }
        }
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (mc.player.isSneaking()) {
            return;
        }
        BlockPlace.visual = this.rotate.getCurrentValue() && this.visual.getCurrentValue();
        if (this.usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }

        if (this.forceRecalc || this.calcTimer.hasPassed(100L)) {
            this.forceRecalc = false;
            this.calcTimer.reset();
            this.refreshTarget();
        }
        if (this.currentPos == null) {
            return;
        }
        if (!this.actionReady()) {
            return;
        }

        BlockState state = mc.world.getBlockState(this.currentPos);
        if (state.getBlock() != Blocks.RESPAWN_ANCHOR) {
            this.placeAnchor();
            return;
        }



        if (RespawnAnchorBlock.doesRespawnAnchorWork(mc.world)) {
            return;
        }

        Direction side = this.clickSide(this.currentPos);
        if (side == null) {
            return;
        }

        int charge = this.charge(this.currentPos);

        if (charge == 0) {
            int slot = this.resolveItem(Blocks.GLOWSTONE, Items.GLOWSTONE);
            if (slot == -1) {
                return;
            }
            this.chargeOnce(side, slot);
            if ("Immediate".equals(this.mode.getCurrentValue()) && this.instant.getCurrentValue()
                    && this.canDetonate()) {
                this.detonate(side);
            }
            return;
        }

        if ("MaxCharge".equals(this.mode.getCurrentValue()) && charge < this.chargeTarget()) {
            int slot = this.resolveItem(Blocks.GLOWSTONE, Items.GLOWSTONE);
            if (slot == -1) {
                return;
            }
            this.chargeOnce(side, slot);
            return;
        }

        if (!this.canDetonate()) {
            return;
        }
        this.detonate(side);
    }

    private long latency() {
        if (!this.latencyComp.getCurrentValue()) {
            return 0L;
        }
        long measured = LatencyTracker.getLatency();
        return measured > 0L ? measured : 50L;
    }

    private boolean actionReady() {
        return this.timer.hasPassed((long) (float) this.placeDelay.getCurrentValue() + this.latency());
    }



    private void refreshTarget() {


        boolean keep = this.currentPos != null
                && mc.world.getBlockState(this.currentPos).getBlock() == Blocks.RESPAWN_ANCHOR;
        if (!keep) {


            BlockPos existing = this.assist.getCurrentValue() ? this.findExistingAnchor() : null;
            if (existing != null) {
                this.currentPos = existing;
                if (this.displayTarget == null) {
                    this.displayTarget = CombatUtil.getClosestEnemy(this.targetRange.getCurrentValue());
                }
            } else {
                this.currentPos = this.findBestPos();
            }
        }
        if (this.displayTarget != null && (!this.displayTarget.isAlive()
                || this.displayTarget.getDistance(mc.player) > this.targetRange.getCurrentValue())) {
            this.displayTarget = null;
        }
    }

    private BlockPos findBestPos() {
        double bestDamage = this.minDamage.getCurrentValue();
        BlockPos bestPos = null;
        this.displayTarget = null;

        for (PlayerEntity enemy : CombatUtil.getEnemies(this.targetRange.getCurrentValue())) {
            for (BlockPos pos : BlockPlace.getSphere(this.range.getCurrentValue())) {
                if (!BlockPlace.canReplace(pos) || !VisibilityUtil.hasExposedFace(pos)) {
                    continue;
                }
                if (BlockPlace.hasEntity(pos, true, true)) {
                    continue;
                }
                if (!VisibilityUtil.visibleOrClose(pos, this.range.getCurrentValue(), this.wallRange.getCurrentValue())) {
                    continue;
                }
                double self = ExplosionDamage.anchor(pos, mc.player);
                if (self > this.maxSelfDamage.getCurrentValue()
                        || (this.noSuicide.getCurrentValue() && self > ExplosionDamage.effectiveHealth(mc.player))) {
                    continue;
                }
                double damage = ExplosionDamage.anchor(pos, enemy);
                if (damage > bestDamage) {
                    bestDamage = damage;
                    bestPos = pos;
                    this.displayTarget = enemy;
                }
            }
        }
        return bestPos;
    }

    

    private BlockPos findExistingAnchor() {
        BlockPos best = null;
        int bestCharge = 0;
        for (BlockPos pos : BlockPlace.getSphere(this.range.getCurrentValue())) {
            if (mc.world.getBlockState(pos).getBlock() != Blocks.RESPAWN_ANCHOR) {
                continue;
            }
            int charge = this.charge(pos);
            if (charge > bestCharge) {
                bestCharge = charge;
                best = pos;
            }
        }
        return best;
    }

    




    private Direction clickSide(BlockPos pos) {
        Vector3d eye = mc.player.getEyePosition(1.0F);
        Direction best = null;
        double bestDistance = Double.MAX_VALUE;

        for (Direction direction : Direction.values()) {
            if (mc.world.getBlockState(pos.offset(direction)).getMaterial().isSolid()) {
                continue;
            }
            double distance = eye.distanceTo(BlockPlace.faceCenter(pos, direction));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = direction;
            }
        }
        return best;
    }



    private void placeAnchor() {
        if (!BlockPlace.canPlace(this.currentPos, this.range.getCurrentValue(), this.breakCrystal.getCurrentValue())) {
            this.onPlaceFail();
            return;
        }
        int slot = this.resolveItem(Blocks.RESPAWN_ANCHOR, Items.RESPAWN_ANCHOR);
        if (slot == -1) {
            return;
        }
        this.placeBlock(this.currentPos, slot);
        this.placeFails = 0;
        this.timer.reset();
    }

    private void chargeOnce(Direction side, int slot) {
        if (this.breakCrystal.getCurrentValue()) {
            CombatUtil.attackCrystal(this.currentPos, this.rotate.getCurrentValue(), false);
        }
        this.useItemOn(this.currentPos, side, slot);
        this.timer.reset();
    }

    private boolean canDetonate() {
        if (this.displayTarget == null || !this.displayTarget.isAlive()) {
            return false;
        }
        if (this.displayTarget.getDistance(mc.player) > this.targetRange.getCurrentValue()) {
            return false;
        }
        double self = ExplosionDamage.anchor(this.currentPos, mc.player);
        if (self > this.maxSelfDamage.getCurrentValue()) {
            return false;
        }
        return !this.noSuicide.getCurrentValue() || self <= ExplosionDamage.effectiveHealth(mc.player);
    }

    private void detonate(Direction side) {


        this.useItemOn(this.currentPos, side, this.detonateSlot());
        this.timer.reset();
        if (this.inhibit.getCurrentValue()) {
            mc.world.setBlockState(this.currentPos, Blocks.AIR.getDefaultState(), 3);
        }

        this.currentPos = null;
        this.forceRecalc = true;
    }


    private int detonateSlot() {
        for (int slot = 0; slot < 9; slot++) {
            if (mc.player.inventory.getStackInSlot(slot).isEmpty()) {
                return slot;
            }
        }
        for (int slot = 0; slot < 9; slot++) {
            Item item = mc.player.inventory.getStackInSlot(slot).getItem();
            if (item != Items.GLOWSTONE && item != Items.RESPAWN_ANCHOR) {
                return slot;
            }
        }
        return -1;
    }


    private void onPlaceFail() {
        this.placeFails++;
        if (this.placeFails >= 3) {
            this.placeFails = 0;
            this.currentPos = null;
            this.forceRecalc = true;
        }
    }




    public int currentCharge() {
        return this.currentPos == null || mc.world == null ? 0 : this.charge(this.currentPos);
    }

    public int chargeTarget() {
        return (int) (float) this.chargeTarget.getCurrentValue();
    }


    public boolean immediateMode() {
        return "Immediate".equals(this.mode.getCurrentValue());
    }


    public int phase() {
        if (this.currentPos == null || mc.world == null
                || mc.world.getBlockState(this.currentPos).getBlock() != Blocks.RESPAWN_ANCHOR) {
            return 0;
        }
        int need = "Immediate".equals(this.mode.getCurrentValue()) ? 1 : this.chargeTarget();
        return this.charge(this.currentPos) >= need ? 2 : 1;
    }

    private int charge(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (state.getBlock() != Blocks.RESPAWN_ANCHOR) {
            return 0;
        }
        return state.get(RespawnAnchorBlock.CHARGES);
    }



    private void placeBlock(BlockPos pos, int slot) {
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }
        BlockPlace.place(pos, this.rotate.getCurrentValue(), Hand.MAIN_HAND);
        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }
    }

    private void useItemOn(BlockPos pos, Direction side, int slot) {
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot >= 0 && slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }
        BlockPlace.interact(pos, side, this.rotate.getCurrentValue(), Hand.MAIN_HAND);
        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }
    }


    private int resolveItem(Block block, Item item) {
        int hotbar = InventorySwitch.findItem(item);
        if (hotbar != -1) {
            return hotbar;
        }
        Integer borrowed = this.borrowedHotbar.get(block);
        if (borrowed != null && mc.player.inventory.getStackInSlot(borrowed).getItem() == item) {
            return borrowed;
        }
        int container = InventorySwitch.findBlockContainerSlot(block);
        if (container == -1) {
            return -1;
        }
        int empty = this.findBorrowSlot();
        if (empty == -1) {
            return -1;
        }
        mc.playerController.windowClick(
                mc.player.openContainer.windowId, container, empty, ClickType.SWAP, mc.player);
        this.borrowedHotbar.put(block, empty);
        this.borrowedContainer.put(block, container);
        return empty;
    }

    



    private int findBorrowSlot() {
        for (int slot = 8; slot >= 0; slot--) {
            if (!this.borrowedHotbar.containsValue(slot) && mc.player.inventory.getStackInSlot(slot).isEmpty()) {
                return slot;
            }
        }
        for (int slot = 8; slot >= 0; slot--) {
            if (!this.borrowedHotbar.containsValue(slot)) {
                return slot;
            }
        }
        return -1;
    }

    private void restoreBorrowed() {
        if (mc.player == null) {
            this.borrowedHotbar.clear();
            this.borrowedContainer.clear();
            return;
        }
        for (Map.Entry<Block, Integer> entry : this.borrowedHotbar.entrySet()) {
            Integer from = this.borrowedContainer.get(entry.getKey());
            if (from == null) {
                continue;
            }
            mc.playerController.windowClick(
                    mc.player.openContainer.windowId, from, entry.getValue(), ClickType.SWAP, mc.player);
        }
        this.borrowedHotbar.clear();
        this.borrowedContainer.clear();
    }
}

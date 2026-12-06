package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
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
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Place/charge/detonate is driven by observed blocks, with bounded retries. */
public class AutoAnchor extends Module {
    public static AutoAnchor instance;
    private final NumberSetting<Float> range, targetRange, wallRange, minDamage, maxSelfDamage, placeDelay, chargeTarget;
    private final ModeSetting mode;
    private final BooleanSetting noSuicide, breakCrystal, rotate, usingPause, assist, inhibit, instant, latencyComp, visual, inventory;
    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Chronometer calcTimer = new Chronometer(1_000_000L);
    private final Map<BlockPos, Long> cooldowns = new HashMap<>();
    private BlockPos currentPos;
    public PlayerEntity displayTarget;
    private int pendingAction; // 0 none, 1 placement, 2 charge, 3 explosion
    private int expectedCharge;
    private long pendingAt;

    public AutoAnchor() {
        super(ModuleCategory.COMBAT, "AutoAnchor", "Respawn-anchor aura");
        registerSetting(range = new NumberSetting<>("Range", "Anchor place reach", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(targetRange = new NumberSetting<>("TargetRange", "Enemy search range", 8.0F, 0.1F, 12.0F, 0.1F));
        registerSetting(wallRange = new NumberSetting<>("WallRange", "Reach through walls, capped by Range", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(minDamage = new NumberSetting<>("Min", "Minimum damage to place or detonate for", 4.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(maxSelfDamage = new NumberSetting<>("MaxSelf", "Maximum self damage", 8.0F, 0.0F, 36.0F, 0.1F));
        registerSetting(placeDelay = new NumberSetting<>("Delay", "Milliseconds between phases", 0.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(chargeTarget = new NumberSetting<>("Charge", "Glowstone charges in MaxCharge mode", 4.0F, 1.0F, 4.0F, 1.0F));
        registerSetting(mode = new ModeSetting("Mode", "Charge once or fill to the configured charge", "Immediate", "Immediate", "MaxCharge"));
        registerSetting(noSuicide = new BooleanSetting("NoSuicide", "Never detonate if it would kill you", true));
        registerSetting(breakCrystal = new BooleanSetting("BreakCrystal", "Clear crystals blocking anchor placement", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Rotate while interacting", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(assist = new BooleanSetting("Assist", "Use existing anchors when damage and range are valid", true));
        registerSetting(inhibit = new BooleanSetting("Inhibit", "Suppress the last exploded position briefly", true));
        registerSetting(instant = new BooleanSetting("Instant", "Send charge and detonation in order in one tick", true));
        registerSetting(latencyComp = new BooleanSetting("LatencyComp", "Account for RTT in action delay and confirmation timeout", true));
        registerSetting(visual = new BooleanSetting("Visual", "Show interaction rotations", true));
        registerSetting(inventory = new BooleanSetting("InventorySwap", "Temporarily borrow materials from inventory", true));
        instance = this;
    }

    @Override public void onEnable() { reset(); timer.rewind(-1_000_000L); calcTimer.rewind(-1_000_000L); }
    @Override public void onDisable() { reset(); }
    @EventTarget public void onWorldChange(EventLoadWorld event) { reset(); }
    private void reset() { currentPos = null; displayTarget = null; pendingAction = 0; cooldowns.clear(); }
    @EventTarget public void onSendPacket(EventSendPacket event) { LatencyTracker.observeSend(event.packet); }
    @EventTarget public void onReceivePacket(EventReceivePacket event) { LatencyTracker.observeReceive(event.packet); }

    @EventTarget public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null || mc.playerController == null) return;
        if (!mc.player.isAlive() || mc.player.isSpectator() || RespawnAnchorBlock.doesRespawnAnchorWork(mc.world)) {
            reset();
            return;
        }
        if (mc.currentScreen != null || mc.player.isSneaking() || mc.player.openContainer != mc.player.container
                || !mc.player.inventory.getItemStack().isEmpty() || (usingPause.getCurrentValue() && mc.player.isHandActive())) return;
        long now = System.currentTimeMillis();
        cooldowns.values().removeIf(until -> until <= now);
        if (pendingAction != 0 && currentPos != null) {
            int charge = charge(currentPos);
            boolean anchor = mc.world.getBlockState(currentPos).getBlock() == Blocks.RESPAWN_ANCHOR;
            boolean confirmed = pendingAction == 1 ? anchor : pendingAction == 2 ? anchor && charge >= expectedCharge : !anchor;
            if (!confirmed && now - pendingAt < confirmationTimeout()) return;
            int action = pendingAction;
            pendingAction = 0;
            if (action == 3 || !confirmed) {
                if (inhibit.getCurrentValue()) cooldowns.put(currentPos, now + 300L);
                currentPos = null;
                displayTarget = null;
            }
        }
        if (currentPos != null && (!BlockPlace.validPos(currentPos) || !reachable(currentPos)
                || !CombatUtil.isValid(displayTarget, targetRange.getCurrentValue()))) {
            currentPos = null;
            displayTarget = null;
        }
        if (currentPos == null || calcTimer.hasPassed(150L)) {
            refreshTarget();
            calcTimer.reset();
        }
        if (currentPos == null || !timer.hasPassed(placeDelay.getCurrentValue().longValue() + latency())) return;
        if (!canDetonate()) { currentPos = null; displayTarget = null; return; }

        if (mc.world.getBlockState(currentPos).getBlock() != Blocks.RESPAWN_ANCHOR) {
            if (BlockPlace.hasCrystal(currentPos)) {
                if (breakCrystal.getCurrentValue()) CombatUtil.attackCrystal(currentPos, rotate.getCurrentValue(), usingPause.getCurrentValue());
                return;
            }
            if (BlockPlace.canPlace(currentPos, range.getCurrentValue(), false)
                    && withItem(Items.RESPAWN_ANCHOR, () -> place())) markPending(1, 0);
            return;
        }
        Direction side = clickSide(currentPos);
        if (side == null) return;
        int charge = charge(currentPos);
        if (charge < requiredCharge()) {
            if (!withItem(Items.GLOWSTONE, () -> click(side, fuelHand()))) return;
            markPending(2, charge + 1);
            if (charge == 0 && instant.getCurrentValue() && immediateMode() && requiredCharge() == 1 && canDetonate()) detonate(side);
            return;
        }
        detonate(side);
    }

    private long latency() {
        if (!latencyComp.getCurrentValue()) return 0L;
        net.minecraft.client.network.play.NetworkPlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUniqueID());
        long measured = info != null ? info.getResponseTime()
                : LatencyTracker.sampleAge() >= 0L && LatencyTracker.sampleAge() < 30_000L ? LatencyTracker.getLatency() : 0L;
        return Math.max(0L, Math.min(1000L, measured));
    }
    private long confirmationTimeout() { return Math.max(500L, latency() * 3L + 200L); }
    private void markPending(int action, int charges) {
        pendingAction = action;
        expectedCharge = charges;
        pendingAt = System.currentTimeMillis();
        timer.reset();
    }

    private void refreshTarget() {
        if (currentPos != null && mc.world.getBlockState(currentPos).getBlock() == Blocks.RESPAWN_ANCHOR && canDetonate()) return;
        List<PlayerEntity> enemies = CombatUtil.getEnemies(targetRange.getCurrentValue());
        double bestScore = -Double.MAX_VALUE;
        BlockPos best = null;
        PlayerEntity bestEnemy = null;
        for (BlockPos pos : BlockPlace.getSphere(range.getCurrentValue())) {
            if (!BlockPlace.validPos(pos) || cooldowns.containsKey(pos) || !reachable(pos)) continue;
            boolean existing = mc.world.getBlockState(pos).getBlock() == Blocks.RESPAWN_ANCHOR;
            if (existing ? !assist.getCurrentValue() && !pos.equals(currentPos)
                    : !BlockPlace.canPlace(pos, range.getCurrentValue(), breakCrystal.getCurrentValue())) continue;
            double self = ExplosionDamage.anchor(pos, mc.player);
            if (!safeSelf(self)) continue;
            for (PlayerEntity enemy : enemies) {
                double damage = ExplosionDamage.anchor(pos, enemy);
                if (!worthDamage(damage, enemy)) continue;
                double score = damage - self * 0.25D + (existing ? 0.15D : 0.0D);
                if (score > bestScore) { bestScore = score; best = pos; bestEnemy = enemy; }
            }
        }
        currentPos = best;
        displayTarget = bestEnemy;
    }

    private boolean safeSelf(double self) {
        return Double.isFinite(self) && self <= maxSelfDamage.getCurrentValue()
                && (!noSuicide.getCurrentValue() || self < ExplosionDamage.effectiveHealth(mc.player));
    }
    private boolean worthDamage(double damage, PlayerEntity enemy) {
        return damage > 0.0D && (damage >= minDamage.getCurrentValue() || damage >= ExplosionDamage.effectiveHealth(enemy));
    }
    private boolean canDetonate() {
        return currentPos != null && CombatUtil.isValid(displayTarget, targetRange.getCurrentValue()) && reachable(currentPos)
                && safeSelf(ExplosionDamage.anchor(currentPos, mc.player))
                && worthDamage(ExplosionDamage.anchor(currentPos, displayTarget), displayTarget);
    }
    private boolean reachable(BlockPos pos) {
        return VisibilityUtil.visibleOrClose(pos, range.getCurrentValue(), Math.min(range.getCurrentValue(), wallRange.getCurrentValue()));
    }
    private Direction clickSide(BlockPos pos) {
        Direction best = null;
        double closest = Double.MAX_VALUE;
        for (Direction face : Direction.values()) {
            double distance = mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.faceCenter(pos, face));
            if (distance > range.getCurrentValue() || (distance > wallRange.getCurrentValue() && !BlockPlace.canSeeWithFilter(pos, face, false))) continue;
            if (distance < closest) { closest = distance; best = face; }
        }
        return best;
    }
    private boolean place() {
        Hand hand = mc.player.getHeldItemOffhand().getItem() == Items.RESPAWN_ANCHOR ? Hand.OFF_HAND : Hand.MAIN_HAND;
        Direction side = BlockPlace.getPlaceSide(currentPos, range.getCurrentValue());
        if (side == null) return false;
        boolean oldVisual = BlockPlace.visual;
        try {
            BlockPlace.visual = visual.getCurrentValue();
            return BlockPlace.clickBlock(currentPos.offset(side), side.getOpposite(), rotate.getCurrentValue(), hand);
        } finally { BlockPlace.visual = oldVisual; }
    }
    private Hand fuelHand() { return mc.player.getHeldItemOffhand().getItem() == Items.GLOWSTONE ? Hand.OFF_HAND : Hand.MAIN_HAND; }
    private boolean click(Direction side, Hand hand) {
        boolean oldVisual = BlockPlace.visual;
        try {
            BlockPlace.visual = visual.getCurrentValue();
            return BlockPlace.interact(currentPos, side, rotate.getCurrentValue(), hand);
        } finally { BlockPlace.visual = oldVisual; }
    }
    private void detonate(Direction side) {
        // A fuel offhand makes main-hand anchor use PASS. Fill then use that offhand, or use a non-fuel hand.
        if (mc.player.getHeldItemOffhand().getItem() == Items.GLOWSTONE) {
            if (charge(currentPos) < 4 || !click(side, Hand.OFF_HAND)) return;
        } else {
            int slot = detonateSlot();
            int old = mc.player.inventory.currentItem;
            try {
                if (slot >= 0) InventorySwitch.switchToSlot(slot);
                if (!click(side, slot >= 0 ? Hand.MAIN_HAND : Hand.OFF_HAND)) return;
            } finally { InventorySwitch.switchToSlot(old); }
        }
        markPending(3, 0);
    }
    private int detonateSlot() {
        for (int slot = 0; slot < 9; slot++) {
            if (mc.player.inventory.getStackInSlot(slot).getItem() != Items.GLOWSTONE) return slot;
        }
        return -1;
    }

    private boolean withItem(Item item, BooleanSupplier action) {
        if (mc.player.getHeldItemOffhand().getItem() == item) return action.getAsBoolean();
        int slot = InventorySwitch.findItem(item), old = mc.player.inventory.currentItem;
        boolean borrowed = false;
        if (slot < 0 && inventory.getCurrentValue() && !InventorySwitch.isSwapPending() && InventorySwitch.canSwapInventory()) {
            int container = InventorySwitch.findItemContainerSlot(item);
            if (container >= 9 && container < 36) {
                InventorySwitch.silentSwap(container, old);
                borrowed = InventorySwitch.isSwapPending();
                if (borrowed) slot = old;
            }
        }
        if (slot < 0) return false;
        try {
            InventorySwitch.switchToSlot(slot);
            return action.getAsBoolean();
        } finally {
            if (borrowed) InventorySwitch.swapBack();
            InventorySwitch.switchToSlot(old);
        }
    }

    public int currentCharge() { return currentPos == null || mc.world == null ? 0 : charge(currentPos); }
    public int chargeTarget() { return Math.max(1, Math.min(4, chargeTarget.getCurrentValue().intValue())); }
    public boolean immediateMode() { return "Immediate".equals(mode.getCurrentValue()); }
    private int requiredCharge() {
        if (mc.player.getHeldItemOffhand().getItem() == Items.GLOWSTONE) return 4;
        return immediateMode() ? 1 : chargeTarget();
    }
    public int phase() {
        if (currentPos == null || mc.world == null || mc.world.getBlockState(currentPos).getBlock() != Blocks.RESPAWN_ANCHOR) return 0;
        return charge(currentPos) >= requiredCharge() ? 2 : 1;
    }
    private int charge(BlockPos pos) {
        return mc.world.getBlockState(pos).getBlock() == Blocks.RESPAWN_ANCHOR
                ? mc.world.getBlockState(pos).get(RespawnAnchorBlock.CHARGES) : 0;
    }
}

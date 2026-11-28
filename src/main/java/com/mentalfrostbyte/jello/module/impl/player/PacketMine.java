package com.mentalfrostbyte.jello.module.impl.player;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.TickCounter;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.game.world.BoundingBox;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SPlayerDiggingPacket;
import net.minecraft.potion.Effects;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.Arrays;
import java.util.List;

/**
 * Packet-driven block mining for 1.16.5.
 *
 * <h2>What the server actually does</h2>
 * ({@code server/management/PlayerInteractionManager}, read line by line)</p>
 * <ul>
 *   <li>{@code START_DESTROY_BLOCK}: records {@code destroyPos} and {@code initialDamage = ticks}. If another
 *       position is currently being destroyed the server aborts that one, so a stray START anywhere else kills
 *       the progress of the real target.</li>
 *   <li>Every tick while {@code isDestroyingBlock}: progress {@code = relativeHardness * (ticks - initialDamage + 1)}.
 *       At {@code >= 1.0} the block breaks by itself. Nothing has to be sent for that.</li>
 *   <li>{@code STOP_DESTROY_BLOCK}: if the same {@code destroyPos} and progress {@code >= 0.7} the block breaks
 *       immediately, otherwise it is parked in {@code receivedFinishDiggingPacket} and re-checked next tick. Either
 *       way the tool that counts is the one held <b>when the server processes the STOP</b>.</li>
 *   <li>Range: the position has to be within 6 blocks of {@code feet + 1.5}, not of the eyes.</li>
 * </ul>
 *
 * <p>Consequences implemented below: the timer measures progress in server ticks, not wall-clock ms; the tool swap
 * wraps the STOP packet; the "second position" of {@code DoubleBreak} is the same position as the first one (so the
 * server keeps its progress instead of aborting it); and the range check mirrors the server formula.</p>
 */
public class PacketMine extends Module {

    public static PacketMine instance;

    /** Position currently being mined, exposed for Surround / Burrow / AutoCity and the HUD. */
    public static BlockPos breakPos;
    /** 0..1 server-side progress estimate, refreshed every tick. */
    public static double progress;
    /** Ticks the server has counted since START. */
    public static int elapsedTicks;

    /** Progress at which the server breaks a block on a STOP packet. */
    private static final float STOP_THRESHOLD = 0.7F;
    /** Progress at which the server breaks a block without any packet. */
    private static final float AUTO_BREAK = 1.0F;

    private static final List<Block> GOD_BLOCKS = Arrays.asList(
            Blocks.BEDROCK, Blocks.BARRIER, Blocks.COMMAND_BLOCK, Blocks.CHAIN_COMMAND_BLOCK,
            Blocks.REPEATING_COMMAND_BLOCK, Blocks.END_PORTAL, Blocks.NETHER_PORTAL, Blocks.END_PORTAL_FRAME,
            Blocks.WATER, Blocks.LAVA);

    // ------------------------------------------------------------------ settings

    private final NumberSetting<Float> delay;
    private final NumberSetting<Float> damage;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> maxBreak;
    private final BooleanSetting instant;
    private final BooleanSetting grim;
    private final BooleanSetting doubleBreak;
    private final BooleanSetting stopPacket;
    private final BooleanSetting setAir;
    private final BooleanSetting switchReset;
    private final BooleanSetting preferWeb;
    private final BooleanSetting preferHead;
    private final BooleanSetting farCancel;
    private final BooleanSetting onlyGround;
    private final BooleanSetting usingPause;
    private final BooleanSetting hotbarSwap;
    private final BooleanSetting swing;

    private final BooleanSetting startRotate;
    private final BooleanSetting endRotate;
    private final BooleanSetting onlyLooking;
    private final NumberSetting<Float> fov;

    private final BooleanSetting crystal;
    private final BooleanSetting onlyCev;
    private final BooleanSetting afterBreak;
    private final BooleanSetting detectProgress;
    private final NumberSetting<Float> crystalDamage;
    private final NumberSetting<Float> placeDelay;
    private final BooleanSetting refill;

    private final BooleanSetting renderBox;
    private final ColorSetting boxColor;
    private final BooleanSetting renderBar;
    private final ColorSetting barColor;

    // ------------------------------------------------------------------ state

    private final Chronometer placeTimer = new Chronometer();

    /** true between our START and the moment the break is confirmed (or given up). */
    private boolean mining;
    /** Creative-mode auto-off is deferred one tick so we never unregister inside the event dispatch. */
    private boolean pendingDisable;
    /** set when our own packets are on the wire so the interceptor ignores them. */
    private boolean selfPacket;
    /** a STOP was sent and the server has not confirmed the break yet. */
    private boolean awaitingConfirm;
    private int breakNumber;
    private int lastSlot = -1;
    private int ticksAtStart;
    /** tick of the last confirmed break, -1 when none happened in this world. Drives the Delay setting. */
    private int lastBreakTick = -1;
    /** progress per server tick for the best tool, fixed at START. */
    private float perTick;

    public PacketMine() {
        super(ModuleCategory.PLAYER, "PacketMine", "Mines blocks by packet, ignoring the vanilla hit delay");

        this.registerSetting(delay = new NumberSetting<>("Delay", "Ticks to wait after a break before the next START", 1.0F, 0.0F, 10.0F, 1.0F));
        this.registerSetting(damage = new NumberSetting<>("Damage", "Progress at which the STOP packet is sent. 0.7 is the server minimum, 1.0 waits for the auto break", 0.7F, 0.7F, 1.0F, 0.01F));
        this.registerSetting(range = new NumberSetting<>("Range", "Maximum target distance from the feet + 1.5, like the server", 5.0F, 3.0F, 6.0F, 0.1F));
        this.registerSetting(maxBreak = new NumberSetting<>("MaxBreak", "Give up after this many attempts on one position, 0 = unlimited", 3.0F, 0.0F, 20.0F, 1.0F));

        this.registerSetting(instant = new BooleanSetting("Instant", "Send STOP on the very first tick after START. Only works on blocks the tool can insta-mine", false));
        this.registerSetting(grim = new BooleanSetting("Grim", "Wrap the START/STOP pair in an abort, Grim's digging check expects that order", false));
        this.registerSetting(doubleBreak = new BooleanSetting("DoubleBreak", "Re-send the START/STOP pair to the same position so the server keeps its progress", true));
        this.registerSetting(stopPacket = new BooleanSetting("StopPacket", "Keep re-sending STOP every tick until the server confirms", true));
        this.registerSetting(setAir = new BooleanSetting("SetAir", "Clear the block on the client as soon as the break is confirmed", false));
        this.registerSetting(switchReset = new BooleanSetting("SwitchReset", "Restart the timer when the held slot changes", false));
        this.registerSetting(preferWeb = new BooleanSetting("PreferWeb", "Finish the cobweb first", true));
        this.registerSetting(preferHead = new BooleanSetting("PreferHead", "Finish the block above the head first", true));
        this.registerSetting(farCancel = new BooleanSetting("FarCancel", "Drop the target when it leaves the range", false));
        this.registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only start while standing on the ground (dig speed is 5x slower in the air)", true));
        this.registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", false));
        this.registerSetting(hotbarSwap = new BooleanSetting("HotbarSwap", "Switch the hotbar slot instead of silently swapping", false));
        this.registerSetting(swing = new BooleanSetting("Swing", "Swing the arm on START", true));

        this.registerSetting(startRotate = new BooleanSetting("StartRotate", "Aim at the block before the START packet", true));
        this.registerSetting(endRotate = new BooleanSetting("EndRotate", "Aim at the block before the STOP packet", true));
        this.registerSetting(onlyLooking = new BooleanSetting("OnlyLooking", "Skip targets outside the fov", true));
        this.registerSetting(fov = new NumberSetting<>("Fov", "Fov used by OnlyLooking", 30.0F, 0.0F, 50.0F, 1.0F));

        this.registerSetting(crystal = new BooleanSetting("Crystal", "Place a crystal on top of the target while it is being mined", false));
        this.registerSetting(onlyCev = new BooleanSetting("OnlyCev", "Only do the crystal step when the target is the head block", true));
        this.registerSetting(afterBreak = new BooleanSetting("AfterBreak", "Attack the crystals next to the broken block", true));
        this.registerSetting(detectProgress = new BooleanSetting("DetectProgress", "Only place the crystal after the configured progress", true));
        this.registerSetting(crystalDamage = new NumberSetting<>("Progress", "Progress threshold before placing the crystal", 0.9F, 0.0F, 1.0F, 0.01F));
        this.registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between two placements", 100.0F, 0.0F, 1000.0F, 1.0F));
        this.registerSetting(refill = new BooleanSetting("Refill", "Place obsidian back into the broken position", false));

        this.registerSetting(renderBox = new BooleanSetting("Box", "Draw a wireframe around the target", true));
        this.registerSetting(boxColor = new ColorSetting("BoxColor", "Wireframe colour", 0xFFFFFFFF));
        this.registerSetting(renderBar = new BooleanSetting("Bar", "Draw a progress bar floating above the target", true));
        this.registerSetting(barColor = new ColorSetting("BarColor", "Progress bar colour", 0xFF40FFFF));

        instance = this;
    }

    // ------------------------------------------------------------------ public api for other modules

    public static BlockPos getBreakPos() {
        return breakPos;
    }

    public boolean isMining() {
        return breakPos != null;
    }

    public boolean isMining(BlockPos pos) {
        return pos != null && pos.equals(breakPos);
    }

    /** Whether a STOP has been sent and the server has not answered yet. */
    public boolean isAwaitingConfirm() {
        return this.awaitingConfirm;
    }

    /** Same as the server: distance from the feet + 1.5, limit 6. */
    public static boolean inServerRange(BlockPos pos) {
        if (mc.player == null || pos == null) {
            return false;
        }
        double dx = mc.player.getPosX() - (pos.getX() + 0.5D);
        double dy = mc.player.getPosY() - (pos.getY() + 0.5D) + 1.5D;
        double dz = mc.player.getPosZ() - (pos.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= 36.0D;
    }

    private boolean inRange(BlockPos pos) {
        if (!inServerRange(pos)) {
            return false;
        }
        double dx = mc.player.getPosX() - (pos.getX() + 0.5D);
        double dy = mc.player.getPosY() - (pos.getY() + 0.5D) + 1.5D;
        double dz = mc.player.getPosZ() - (pos.getZ() + 0.5D);
        double limit = this.range.getCurrentValue();
        return dx * dx + dy * dy + dz * dz <= limit * limit;
    }

    // ------------------------------------------------------------------ events

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (this.pendingDisable) {
            this.pendingDisable = false;
            this.setEnabled(false);
            return;
        }
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            this.reset();
            return;
        }
        // Packet mining is meaningless (and rejected) in creative; turn the module off instead of silently
        // spinning on a break that the server will never confirm.
        if (mc.player.abilities.isCreativeMode) {
            this.reset();
            this.pendingDisable = true;
            return;
        }

        if (breakPos == null) {
            return;
        }

        if (GOD_BLOCKS.contains(mc.world.getBlockState(breakPos).getBlock())) {
            this.reset();
            return;
        }

        if (!this.inRange(breakPos)) {
            if (this.farCancel.getCurrentValue()) {
                this.reset();
            }
            return;
        }

        if (!this.hotbarSwap.getCurrentValue() && mc.currentScreen != null) {
            return;
        }

        // The block is gone on the client: the server broke it. Everything after this is bookkeeping.
        if (this.isAir(breakPos)) {
            this.onBroken();
            return;
        }

        if (this.mining) {
            elapsedTicks = TickCounter.ticks() - this.ticksAtStart;
            // +1 mirrors the server formula: progress = hardness * (ticks - initialDamage + 1)
            progress = Math.min(1.0D, (double) (this.perTick * (float) (elapsedTicks + 1)));

            if (this.usingPause.getCurrentValue() && mc.player.isHandActive()) {
                return;
            }

            this.tryPlaceCrystal();
            this.tryFinish();
            return;
        }

        // Not mining yet: wait for the delay after the previous break, then START.
        if (this.lastBreakTick >= 0
                && TickCounter.ticks() - this.lastBreakTick < (int) (float) this.delay.getCurrentValue()) {
            return;
        }
        if (this.onlyGround.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        this.start();
    }

    /**
     * Takes over vanilla mining. The player's own START is turned into a target change; the original packet never
     * leaves, so the server only ever sees our schedule.
     */
    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (!this.isEnabled() || this.selfPacket || mc.player == null || mc.world == null
                || mc.player.abilities.isCreativeMode) {
            return;
        }

        IPacket<?> packet = event.packet;

        if (packet instanceof CPlayerDiggingPacket) {
            CPlayerDiggingPacket dig = (CPlayerDiggingPacket) packet;
            CPlayerDiggingPacket.Action action = dig.getAction();

            if (action == CPlayerDiggingPacket.Action.START_DESTROY_BLOCK) {
                event.cancelled = true;
                // Undo the local prediction the controller already made, otherwise it keeps sending its own
                // dig packets and breaks the block on the client only.
                PlayerController.isHittingBlock = false;
                PlayerController.curBlockDamageMP = 0.0F;
                this.mine(dig.getPosition());
                return;
            }

            if (action == CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK
                    || action == CPlayerDiggingPacket.Action.ABORT_DESTROY_BLOCK) {
                event.cancelled = true;
            }
            return;
        }

        if (packet instanceof CHeldItemChangePacket) {
            int slot = ((CHeldItemChangePacket) packet).getSlotId();
            if (slot != this.lastSlot) {
                this.lastSlot = slot;
                if (this.switchReset.getCurrentValue() && this.mining) {
                    this.ticksAtStart = TickCounter.ticks();
                    progress = 0.0D;
                }
            }
        }
    }

    /**
     * The server answers every dig packet with {@code SPlayerDiggingPacket}. {@code wasSuccessful()} only means
     * "the packet was accepted", never "the block broke": the START itself is echoed back as successful. A failed
     * echo means the server refused the position (range, protection, lag), so the attempt is dead.
     */
    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        if (!this.isEnabled() || breakPos == null || mc.world == null) {
            return;
        }
        IPacket<?> packet = event.packet;
        if (!(packet instanceof SPlayerDiggingPacket)) {
            return;
        }

        SPlayerDiggingPacket dig = (SPlayerDiggingPacket) packet;
        if (!dig.getPosition().equals(breakPos) || dig.wasSuccessful()) {
            return;
        }

        if (this.mining || this.awaitingConfirm) {
            this.breakNumber = Integer.MAX_VALUE;
            this.abandon();
        }
    }

    // ------------------------------------------------------------------ target control

    /** Entry point for other modules. Validates the position the same way a manual click would be. */
    public void mine(BlockPos pos) {
        if (mc.player == null || mc.world == null || pos == null) {
            return;
        }
        if (mc.player.abilities.isCreativeMode) {
            return;
        }
        if (GOD_BLOCKS.contains(mc.world.getBlockState(pos).getBlock())) {
            return;
        }
        if (pos.equals(breakPos)) {
            return;
        }
        if (breakPos != null && this.preferWeb.getCurrentValue()
                && mc.world.getBlockState(breakPos).getBlock() == Blocks.COBWEB) {
            return;
        }
        if (breakPos != null && this.preferHead.getCurrentValue() && isHeadBlock(breakPos)) {
            return;
        }
        if (this.isAir(pos)) {
            return;
        }
        if (BlockPlace.getClickSideStrict(pos) == null) {
            return;
        }
        if (!this.inRange(pos)) {
            return;
        }
        if (this.onlyLooking.getCurrentValue() && !inFov(pos, (float) this.fov.getCurrentValue())) {
            return;
        }

        this.abandon();
        breakPos = pos.toImmutable();
        this.breakNumber = 0;
        elapsedTicks = 0;
        progress = 0.0D;
        // Do not start here: the next EventUpdate goes through the same gates (delay, onlyGround, fov) as a
        // target set by a module, so manual clicks and module targets cannot diverge in behaviour.
    }

    private void start() {
        if (breakPos == null || this.isAir(breakPos)) {
            return;
        }
        if (this.breakNumber > 0) {
            int max = (int) (float) this.maxBreak.getCurrentValue();
            if (max > 0 && this.breakNumber >= max) {
                this.abandon();
                return;
            }
        }

        Direction side = BlockPlace.getClickSide(breakPos);
        if (side == null) {
            this.abandon();
            return;
        }

        int tool = this.getToolSlot(breakPos);
        ItemStack stack = tool == -1
                ? mc.player.inventory.getCurrentItem()
                : mc.player.inventory.getStackInSlot(tool);
        this.perTick = relativeHardness(mc.world.getBlockState(breakPos), stack);
        if (this.perTick <= 0.0F) {
            // Unbreakable with the current tools. Do not start at all.
            this.abandon();
            return;
        }

        this.ticksAtStart = TickCounter.ticks();
        elapsedTicks = 0;
        progress = 0.0D;
        this.mining = true;
        this.awaitingConfirm = false;

        // Rotation packet goes right before the dig packet; the live view is not touched (silent).
        if (this.startRotate.getCurrentValue()) {
            Rotations.look(breakPos, side);
        }

        if (this.grim.getCurrentValue()) {
            this.sendDig(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, breakPos, side);
            this.sendDig(CPlayerDiggingPacket.Action.ABORT_DESTROY_BLOCK, breakPos, side);
            this.sendDig(CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK, breakPos, side);
            this.sendDig(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, breakPos, side);
        } else if (this.doubleBreak.getCurrentValue()) {
            // Same position twice: the second START re-arms the server timer with a fresh initialDamage, which is
            // what the reference client calls "double break". A different position would abort the real one.
            this.sendDig(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, breakPos, side);
            this.sendDig(CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK, breakPos, side);
            this.sendDig(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, breakPos, side);
        } else {
            this.sendDig(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, breakPos, side);
        }

        if (this.swing.getCurrentValue()) {
            mc.player.swingArm(Hand.MAIN_HAND);
        }

        if (this.instant.getCurrentValue()) {
            // Insta-mine: the server breaks on the first tick if hardness * 1 >= 1, so STOP right away.
            this.finish(side);
        }
    }

    /** Called every tick while mining. Decides whether it is time for the STOP packet. */
    private void tryFinish() {
        float target = this.instant.getCurrentValue() ? STOP_THRESHOLD : (float) this.damage.getCurrentValue();

        if (progress >= (double) target) {
            Direction side = BlockPlace.getClickSide(breakPos);
            this.finish(side == null ? Direction.UP : side);
            return;
        }

        // Below the threshold the server only keeps the progress if it keeps receiving packets; re-send START
        // every tick so a lost packet does not stall the dig. StopPacket off = trust the server timer.
        if (this.stopPacket.getCurrentValue() && this.awaitingConfirm) {
            if (this.endRotate.getCurrentValue()) {
                Rotations.look(breakPos, this.lastSide());
            }
            this.sendDig(CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK, breakPos, this.lastSide());
        }
    }

    private Direction lastSide() {
        Direction side = breakPos == null ? null : BlockPlace.getClickSide(breakPos);
        return side == null ? Direction.UP : side;
    }

    /** Swap to the best tool, send STOP, swap back. The tool held at STOP time is the one the server uses. */
    private void finish(Direction side) {
        if (!this.mining) {
            return;
        }

        int tool = this.getToolSlot(breakPos);
        int hotbar = mc.player.inventory.currentItem;
        boolean swapped = false;
        if (tool != -1 && tool != hotbar) {
            swapped = this.swapTo(tool, hotbar);
        }

        // Rotation right before the STOP so the server resolves it against the target, silent either way.
        if (this.endRotate.getCurrentValue()) {
            Rotations.look(breakPos, side);
        }
        this.sendDig(CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK, breakPos, side);

        if (swapped) {
            this.swapBack(tool, hotbar);
        }

        this.mining = false;
        this.awaitingConfirm = true;
    }

    // ------------------------------------------------------------------ confirmation

    private void onBroken() {
        BlockPos pos = breakPos;
        this.mining = false;
        this.awaitingConfirm = false;
        this.breakNumber++;
        elapsedTicks = 0;
        progress = 0.0D;

        if (pos != null) {
            if (this.refill.getCurrentValue()) {
                this.refillObsidian(pos);
            }
            if (this.afterBreak.getCurrentValue() && this.shouldCrystal(pos)) {
                this.attackNearbyCrystals(pos);
            }
        }

        this.lastBreakTick = TickCounter.ticks();
        breakPos = null;
    }

    /** Drop the current target without counting it as a break. */
    private void abandon() {
        this.mining = false;
        this.awaitingConfirm = false;
        breakPos = null;
        elapsedTicks = 0;
        progress = 0.0D;
    }

    private void reset() {
        this.abandon();
        this.breakNumber = 0;
        this.lastBreakTick = -1;
    }

    // ------------------------------------------------------------------ crystal

    private boolean shouldCrystal(BlockPos pos) {
        return this.crystal.getCurrentValue()
                && (!this.onlyCev.getCurrentValue() || isHeadBlock(pos));
    }

    private void tryPlaceCrystal() {
        if (!this.shouldCrystal(breakPos)) {
            return;
        }
        if (this.detectProgress.getCurrentValue() && progress < (double) (float) this.crystalDamage.getCurrentValue()) {
            return;
        }
        if (!this.placeTimer.hasPassed((long) (float) this.placeDelay.getCurrentValue())) {
            return;
        }

        BlockPos crystalPos = breakPos.up();
        if (!canPlaceCrystal(crystalPos, true)) {
            return;
        }

        int slot = this.findItem(Items.END_CRYSTAL);
        if (slot == -1 || (this.hotbarSwap.getCurrentValue() && slot > 8)) {
            return;
        }

        int hotbar = mc.player.inventory.currentItem;
        boolean swapped = slot != hotbar && this.swapTo(slot, hotbar);
        boolean placed = BlockPlace.placeCrystal(crystalPos, this.startRotate.getCurrentValue());
        if (swapped) {
            this.swapBack(slot, hotbar);
        }
        if (placed) {
            this.placeTimer.reset();
        }
    }

    private void refillObsidian(BlockPos pos) {
        if (this.isAir(pos)) {
            return;
        }
        int slot = this.findBlock(Blocks.OBSIDIAN);
        if (slot == -1 || (this.hotbarSwap.getCurrentValue() && slot > 8)) {
            return;
        }

        int hotbar = mc.player.inventory.currentItem;
        boolean swapped = slot != hotbar && this.swapTo(slot, hotbar);
        BlockPlace.place(pos, this.startRotate.getCurrentValue());
        if (swapped) {
            this.swapBack(slot, hotbar);
        }
    }

    private void attackNearbyCrystals(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            for (EnderCrystalEntity crystal : BlockPlace.getCrystals(pos.offset(direction))) {
                this.sendPacket(new CUseEntityPacket(crystal, true));
            }
        }
    }

    public static boolean canPlaceCrystal(BlockPos crystalPos, boolean ignoreItem) {
        return BlockPlace.canPlaceCrystal(crystalPos) && noEntity(crystalPos, ignoreItem);
    }

    /** Same box the vanilla item uses: one block wide, two blocks tall. */
    public static boolean noEntity(BlockPos pos, boolean ignoreItem) {
        AxisAlignedBB box = new AxisAlignedBB(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 2, pos.getZ() + 1);

        for (Entity entity : mc.world.getEntitiesWithinAABB(Entity.class, box, entity -> entity != null)) {
            if (ignoreItem && entity instanceof ItemEntity) {
                continue;
            }
            return false;
        }
        return true;
    }

    /** Alien's "head block": the block that sits at the player's own head level. */
    public static boolean isHeadBlock(BlockPos pos) {
        if (pos == null || mc.player == null) {
            return false;
        }
        return pos.equals(new BlockPos(mc.player.getPosX(), mc.player.getPosY() + 1.0D, mc.player.getPosZ()));
    }

    // ------------------------------------------------------------------ inventory

    /** Inventory slot 0..35 of the first stack holding {@code item}, or -1. */
    private int findItem(net.minecraft.item.Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.getItem() == item) {
                return slot;
            }
        }
        return -1;
    }

    /** Inventory slot 0..35 of the first stack of {@code block}, or -1. */
    private int findBlock(Block block) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem
                    && ((BlockItem) stack.getItem()).getBlock() == block) {
                return slot;
            }
        }
        return -1;
    }

    /** Best tool as an inventory slot 0..35, or -1 if nothing beats the bare hand. */
    private int getToolSlot(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        int limit = this.hotbarSwap.getCurrentValue() ? 9 : 36;
        int best = -1;
        float bestHardness = relativeHardness(state, ItemStack.EMPTY);

        for (int slot = 0; slot < limit; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            float hardness = relativeHardness(state, stack);
            if (hardness > bestHardness) {
                bestHardness = hardness;
                best = slot;
            }
        }
        return best;
    }

    /** @param slot inventory slot 0..35 */
    private boolean swapTo(int slot, int hotbar) {
        this.selfPacket = true;
        try {
            if (this.hotbarSwap.getCurrentValue()) {
                if (slot > 8) {
                    return false;
                }
                InventorySwitch.switchToSlot(slot);
                return true;
            }
            InventorySwitch.silentSwap(slot < 9 ? slot + 36 : slot, hotbar);
            return InventorySwitch.isSwapPending();
        } finally {
            this.selfPacket = false;
        }
    }

    private void swapBack(int slot, int hotbar) {
        this.selfPacket = true;
        try {
            if (this.hotbarSwap.getCurrentValue()) {
                InventorySwitch.switchToSlot(hotbar);
            } else {
                InventorySwitch.swapBack();
            }
        } finally {
            this.selfPacket = false;
        }
    }

    // ------------------------------------------------------------------ maths

    /**
     * Progress the server books per tick for this block and this stack: the vanilla
     * {@code getPlayerRelativeBlockHardness} divided by the {@code * 10} the client controller applies, i.e. the
     * exact value the server multiplies {@code (ticks - initialDamage + 1)} with.
     */
    public static float relativeHardness(BlockState state, ItemStack stack) {
        // Hardness is a property of the state, but pass the real position in case a block overrides the lookup.
        BlockPos pos = breakPos == null ? BlockPos.ZERO : breakPos;
        float hardness = state.getBlockHardness(mc.world, pos);
        if (hardness < 0.0F) {
            return 0.0F;
        }

        float speed = digSpeed(state, stack);
        if (hardness == 0.0F) {
            return speed <= 0.0F ? 0.0F : 1.0F;
        }

        boolean canHarvest = !state.getRequiresTool() || stack.canHarvestBlock(state);
        float divisor = canHarvest ? 30.0F : 100.0F;
        float perTick = speed / hardness / divisor;
        return perTick <= 0.0F ? 0.0F : perTick;
    }

    /** Vanilla {@code PlayerEntity#getDigSpeed} for an arbitrary stack instead of the held one. */
    private static float digSpeed(BlockState state, ItemStack stack) {
        float speed = stack.isEmpty() ? 1.0F : stack.getDestroySpeed(state);

        if (speed > 1.0F) {
            int efficiency = EnchantmentHelper.getEnchantmentLevel(Enchantments.EFFICIENCY, stack);
            if (efficiency > 0) {
                speed += (float) (efficiency * efficiency + 1);
            }
        }

        if (mc.player.isPotionActive(Effects.HASTE)) {
            speed *= 1.0F + (float) (mc.player.getActivePotionEffect(Effects.HASTE).getAmplifier() + 1) * 0.2F;
        }

        if (mc.player.isPotionActive(Effects.MINING_FATIGUE)) {
            int amplifier = mc.player.getActivePotionEffect(Effects.MINING_FATIGUE).getAmplifier();
            float scale;
            switch (amplifier) {
                case 0:
                    scale = 0.3F;
                    break;
                case 1:
                    scale = 0.09F;
                    break;
                case 2:
                    scale = 0.0027F;
                    break;
                default:
                    scale = 8.1E-4F;
            }
            speed *= scale;
        }

        if (mc.player.areEyesInFluid(FluidTags.WATER) && !EnchantmentHelper.hasAquaAffinity(mc.player)) {
            speed /= 5.0F;
        }
        if (!mc.player.isOnGround()) {
            speed /= 5.0F;
        }
        return speed;
    }

    // ------------------------------------------------------------------ fov

    /** Target gate for OnlyLooking. Compares against the real view, since the view is never spoofed. */
    private static boolean inFov(BlockPos pos, float limit) {
        Vector3d eye = mc.player.getEyePosition(1.0F);
        float[] target = Rotations.toRotation(eye, BlockPlace.center(pos));
        float yawDelta = Math.abs(MathHelper.wrapDegrees(target[0] - mc.player.rotationYaw));
        float pitchDelta = Math.abs(target[1] - mc.player.rotationPitch);
        return yawDelta <= limit && pitchDelta <= limit;
    }

    // ------------------------------------------------------------------ render

    @EventTarget
    public void onRender3D(EventRender3D event) {
        BlockPos pos = breakPos;
        if (pos == null) {
            return;
        }
        boolean box = this.renderBox.getCurrentValue();
        boolean bar = this.renderBar.getCurrentValue();
        if (!box && !bar) {
            return;
        }

        Vector3d cam = mc.gameRenderer.getActiveRenderInfo().getPos();
        double x = pos.getX() - cam.x;
        double y = pos.getY() - cam.y;
        double z = pos.getZ() - cam.z;

        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);

        if (box) {
            RenderUtil.renderWireframeBox(
                    new BoundingBox(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D), this.boxColor.getCurrentValue());
        }

        if (bar) {
            // Flat bar hovering above the block, readable from any angle: track plus fill on the XZ plane.
            float pct = MathHelper.clamp((float) progress, 0.0F, 1.0F);
            double barY = y + 1.08D;
            double z0 = z + 0.42D;
            double z1 = z + 0.58D;
            int track = RenderUtil.applyAlpha(0xFF000000, 0.55F);
            int fill = RenderUtil.applyAlpha(this.barColor.getCurrentValue(), 0.95F);

            RenderUtil.fillQuadXZ(x, barY, z0, x + 1.0D, z1, track);
            if (pct > 0.0F) {
                RenderUtil.fillQuadXZ(x, barY, z0, x + (double) pct, z1, fill);
            }
        }

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glPopMatrix();
    }

    // ------------------------------------------------------------------ small helpers

    private boolean isAir(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) {
            return true;
        }
        // Alien's quirk: fire with a crystal inside counts as air so the dig does not restart on the fire block.
        return state.getBlock() == Blocks.FIRE && BlockPlace.hasCrystal(pos);
    }

    private void sendDig(CPlayerDiggingPacket.Action action, BlockPos pos, Direction side) {
        this.sendPacket(new CPlayerDiggingPacket(action, pos, side));
    }

    private void sendPacket(IPacket<?> packet) {
        if (mc.getConnection() == null) {
            return;
        }
        this.selfPacket = true;
        try {
            mc.getConnection().sendPacket(packet);
        } finally {
            this.selfPacket = false;
        }
    }

    @Override
    public void onDisable() {
        this.reset();
        this.lastSlot = -1;
    }
}

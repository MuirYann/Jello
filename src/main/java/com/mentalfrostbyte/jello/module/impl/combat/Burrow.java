package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.item.ExperienceOrbEntity;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.entity.projectile.AbstractArrowEntity;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class Burrow extends Module {
    public static Burrow instance;
    private final BooleanSetting autoDisable, enderChest, usingPause, down, fakeJump, rotate, breakCrystal;
    private final NumberSetting<Float> delay, blocksPer, lagOffset;
    private final ModeSetting lagMode;
    private final Chronometer timer = new Chronometer(1_000_000L);
    private final List<BlockPos> pending = new ArrayList<>();
    private long attemptTime;
    private volatile boolean corrected;

    public Burrow() {
        super(ModuleCategory.COMBAT, "Burrow", "Seals your feet cell with obsidian");
        registerSetting(autoDisable = new BooleanSetting("Disable", "Turn off after a confirmed burrow", true));
        registerSetting(delay = new NumberSetting<>("Delay", "Milliseconds between burrows", 500.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(enderChest = new BooleanSetting("EnderChest", "Fall back to ender chest", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", false));
        registerSetting(down = new BooleanSetting("Down", "Also seal the cells below", true));
        registerSetting(fakeJump = new BooleanSetting("FakeJump", "Send the complete upward movement sequence", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Rotate before placing", true));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break a crystal sitting in the cell first", true));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Maximum blocks per attempt", 4.0F, 1.0F, 4.0F, 1.0F));
        registerSetting(lagMode = new ModeSetting("LagMode", "Movement after placing the burrow", "Offset", "Offset", "Smart", "None"));
        registerSetting(lagOffset = new NumberSetting<>("LagOffset", "Vertical offset after placing", 3.0F, -10.0F, 10.0F, 0.1F));
        instance = this;
    }

    @Override public void onEnable() { reset(); timer.rewind(-1_000_000L); }
    @Override public void onDisable() { reset(); }
    @EventTarget public void onWorldChange(EventLoadWorld event) { reset(); }
    private void reset() { pending.clear(); attemptTime = 0L; corrected = false; }

    @EventTarget public void onReceive(EventReceivePacket event) {
        if (event.packet instanceof SPlayerPositionLookPacket && attemptTime != 0L) corrected = true;
    }

    @EventTarget public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.playerController == null || !mc.player.isAlive() || mc.player.isSpectator()) return;
        if (attemptTime != 0L) {
            boolean confirmed = pending.stream().anyMatch(pos -> mc.world.getBlockState(pos).getBlock() == Blocks.OBSIDIAN
                    || mc.world.getBlockState(pos).getBlock() == Blocks.ENDER_CHEST);
            if (confirmed) {
                reset();
                if (autoDisable.getCurrentValue()) setEnabled(false);
                return;
            }
            if (!corrected && System.currentTimeMillis() - attemptTime < 1500L) return;
            reset();
            timer.reset();
            return;
        }
        if (mc.currentScreen != null || !mc.player.isOnGround() || mc.player.isPassenger()
                || (usingPause.getCurrentValue() && mc.player.isHandActive())
                || !timer.hasPassed(delay.getCurrentValue().longValue())) return;
        int slot = findBlockSlot();
        if (slot == -1) { setEnabled(false); return; }

        Set<BlockPos> cells = footprint();
        if (down.getCurrentValue()) {
            for (BlockPos pos : new ArrayList<>(cells)) cells.add(pos.down());
        }
        List<BlockPos> plan = new ArrayList<>();
        for (BlockPos pos : cells) {
            if (!BlockPlace.canReplace(pos) || hasOtherEntity(pos)) continue;
            List<EnderCrystalEntity> crystals = BlockPlace.getCrystals(pos);
            if (!crystals.isEmpty()) {
                if (breakCrystal.getCurrentValue()) CombatUtil.attackCrystal(crystals.get(0), rotate.getCurrentValue(), usingPause.getCurrentValue());
                // Wait for the entity removal; an attack packet does not free the cell yet.
                continue;
            }
            if (BlockPlace.getPlaceSide(pos, 5.0D) != null) plan.add(pos);
        }
        if (plan.isEmpty()) return;
        if (fakeJump.getCurrentValue() && !mc.world.hasNoCollisions(mc.player,
                mc.player.getBoundingBox().expand(0.0D, 1.1661092609382138D, 0.0D))) return;

        int old = mc.player.inventory.currentItem;
        double x = mc.player.getPosX(), y = mc.player.getPosY(), z = mc.player.getPosZ();
        boolean ground = mc.player.isOnGround();
        try {
            InventorySwitch.switchToSlot(slot);
            if (fakeJump.getCurrentValue()) {
                for (double offset : new double[]{0.4199999868869781D, 0.7531999805212017D, 0.9999957640154541D, 1.1661092609382138D}) {
                    mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y + offset, z, false));
                }
                mc.player.setOnGround(false);
            }
            int limit = blocksPer.getCurrentValue().intValue();
            for (BlockPos pos : plan) {
                if (pending.size() >= limit) break;
                // Self occupancy is intentional. All other entities were validated above.
                if (BlockPlace.placeRaw(pos, rotate.getCurrentValue())) pending.add(pos.toImmutable());
            }
            if (!pending.isEmpty()) {
                attemptTime = System.currentTimeMillis();
                if (fakeJump.getCurrentValue()) finishMove(x, y, z);
                timer.reset();
            } else if (fakeJump.getCurrentValue()) {
                mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y, z, ground));
            }
        } finally {
            mc.player.setOnGround(ground);
            InventorySwitch.switchToSlot(old);
        }
    }

    private Set<BlockPos> footprint() {
        Set<BlockPos> cells = new LinkedHashSet<>();
        cells.add(new BlockPos(mc.player.getPositionVec()));
        AxisAlignedBB body = mc.player.getBoundingBox().shrink(0.001D);
        int y = new BlockPos(mc.player.getPosX(), mc.player.getPosY() + 0.1D, mc.player.getPosZ()).getY();
        for (int x = (int) Math.floor(body.minX); x <= (int) Math.floor(body.maxX); x++) {
            for (int z = (int) Math.floor(body.minZ); z <= (int) Math.floor(body.maxZ); z++) cells.add(new BlockPos(x, y, z));
        }
        return cells;
    }

    private void finishMove(double x, double y, double z) {
        if ("None".equals(lagMode.getCurrentValue())) {
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y, z, false));
            return;
        }
        double destination = y + lagOffset.getCurrentValue();
        if ("Smart".equals(lagMode.getCurrentValue())) {
            destination = Double.NaN;
            for (int height = 2; height <= 6; height++) {
                AxisAlignedBB moved = mc.player.getBoundingBox().offset(0.0D, height, 0.0D);
                if (BlockPlace.validPos(new BlockPos(x, y + height, z)) && mc.world.hasNoCollisions(mc.player, moved)) {
                    destination = y + height;
                    break;
                }
            }
        }
        if (Double.isFinite(destination) && BlockPlace.validPos(new BlockPos(x, destination, z))) {
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, destination, z, false));
        }
    }

    private boolean hasOtherEntity(BlockPos pos) {
        for (Entity entity : BlockPlace.getEntities(new AxisAlignedBB(pos))) {
            if (entity == mc.player || !entity.isAlive() || entity instanceof ItemEntity
                    || entity instanceof ExperienceOrbEntity || entity instanceof AbstractArrowEntity) continue;
            if (entity instanceof EnderCrystalEntity && breakCrystal.getCurrentValue()) continue;
            return true;
        }
        return false;
    }

    private int findBlockSlot() {
        int slot = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        return slot >= 0 ? slot : enderChest.getCurrentValue() ? InventorySwitch.findBlock(Blocks.ENDER_CHEST) : -1;
    }
}

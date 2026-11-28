package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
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
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.item.ExperienceOrbEntity;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.entity.projectile.AbstractArrowEntity;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;










public class Burrow extends Module {

    public static Burrow instance;

    private final BooleanSetting autoDisable;
    private final NumberSetting<Float> delay;
    private final BooleanSetting enderChest;
    private final BooleanSetting usingPause;
    private final BooleanSetting down;
    private final BooleanSetting fakeJump;
    private final BooleanSetting rotate;
    private final BooleanSetting breakCrystal;
    private final NumberSetting<Float> blocksPer;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private int progress;
    private long attemptTime;
    private boolean pendingDisable;

    public Burrow() {
        super(ModuleCategory.COMBAT, "Burrow", "Seals your feet cell with obsidian");

        registerSetting(autoDisable = new BooleanSetting("Disable", "Turn off after one burrow", true));
        registerSetting(delay = new NumberSetting<>("Delay", "Milliseconds between burrows", 500.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(enderChest = new BooleanSetting("EnderChest", "Fall back to ender chest", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", false));
        registerSetting(down = new BooleanSetting("Down", "Also seal the cell below", true));
        registerSetting(fakeJump = new BooleanSetting("FakeJump", "Send the fake upward movement packets", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break a crystal sitting in the cell first", true));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Maximum blocks per attempt", 4.0F, 1.0F, 4.0F, 1.0F));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (this.pendingDisable) {
            this.pendingDisable = false;
            this.setEnabled(false);
            return;
        }
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (!mc.player.isOnGround()) {
            return;
        }
        if (!timer.hasPassed((long) (float) delay.getCurrentValue())) {
            return;
        }
        if (findBlockSlot() == -1) {
            this.setEnabled(false);
            return;
        }

        BlockPos feet = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());

        progress = 0;
        if (breakCrystal.getCurrentValue()) {
            CombatUtil.attackCrystal(feet, false, false);
            if (down.getCurrentValue()) {
                CombatUtil.attackCrystal(feet.down(), false, false);
            }
        }

        double x = mc.player.getPosX();
        double y = mc.player.getPosY();
        double z = mc.player.getPosZ();
        if (fakeJump.getCurrentValue()) {
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y + 0.4199999868869781D, z, false));
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y + 0.7531999805212017D, z, false));
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y + 0.9999957640154541D, z, false));
        }

        int slot = findBlockSlot();
        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }

        this.attemptTime = System.currentTimeMillis();
        placeAt(feet);
        if (down.getCurrentValue()) {
            placeAt(feet.down());
        }
        if (fakeJump.getCurrentValue()) {


            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y, z, true));
        }

        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }

        timer.reset();
        if (autoDisable.getCurrentValue()) {
            this.setEnabled(false);
        }
    }

    




    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (!(event.packet instanceof SPlayerPositionLookPacket)) {
            return;
        }
        if (this.attemptTime == 0L || System.currentTimeMillis() - this.attemptTime > 1500L) {
            return;
        }
        this.attemptTime = 0L;
        this.pendingDisable = true;
    }

    private void placeAt(BlockPos pos) {
        if (pos == null || progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }
        if (!BlockPlace.canReplace(pos) || hasEntity(pos)) {
            return;
        }
        Direction side = BlockPlace.getPlaceSide(pos);
        if (side == null) {
            return;
        }
        progress++;
        BlockPlace.clickBlock(pos.offset(side), side.getOpposite(), rotate.getCurrentValue(), Hand.MAIN_HAND);
    }


    private boolean hasEntity(BlockPos pos) {
        for (Entity entity : BlockPlace.getEntities(new AxisAlignedBB(pos))) {
            if (entity == mc.player || !entity.isAlive()) {
                continue;
            }
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity
                    || entity instanceof AbstractArrowEntity) {
                continue;
            }
            if (breakCrystal.getCurrentValue() && entity instanceof EnderCrystalEntity) {
                continue;
            }
            return true;
        }
        return false;
    }

    private int findBlockSlot() {
        int obsidian = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (obsidian != -1) {
            return obsidian;
        }
        return enderChest.getCurrentValue() ? InventorySwitch.findBlock(Blocks.ENDER_CHEST) : -1;
    }
}

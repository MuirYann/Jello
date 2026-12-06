package com.mentalfrostbyte.jello.module.impl.world;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.*;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.world.BoundingBox;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import com.mentalfrostbyte.jello.util.game.player.combat.RotationUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;

import net.minecraft.block.*;
import net.minecraft.state.properties.BedPart;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.network.play.client.CAnimateHandPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class Nuker extends Module {
    public BlockPos targetPos;
    public List<BlockPos> blocksToDestroy;

    private int previousSlot = -1;

    public Nuker() {
        super(ModuleCategory.WORLD, "Nuker", "Destroys blocks around you");
        this.registerSetting(new NumberSetting<>("Range", "Range value for nuker", 6.0F, 2.0F, 10.0F, 1.0F));
        this.registerSetting(new ModeSetting("Mode", "Mode", 0, "All", "One hit", "Bed", "Egg", "Hypixel"));
        this.registerSetting(new BooleanSetting("NoSwing", "Removes the swing animation.", false));
        this.registerSetting(new BooleanSetting("AutoTool", "Automatically switches to the best tool while nuking.", false));
        this.registerSetting(new ModeSetting("Inv Mode", "The way it will move tools in your inventory", 0, "Basic", "OpenInv", "FakeInv"));
        this.registerSetting(new BooleanListSetting("Blocks", "Blocks to destroy", true));
        this.registerSetting(new ColorSetting("Color", "The rendered block color", ClientColors.MID_GREY.getColor(), true));
    }

    public static void destroyBlock(BlockPos block) {
        mc.getConnection().sendPacket(new CPlayerDiggingPacket(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, block, Direction.UP));
        mc.getConnection().sendPacket(new CPlayerDiggingPacket(CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK, block, Direction.UP));
        mc.world.setBlockState(block, Blocks.AIR.getDefaultState());
    }

    @Override
    public void onDisable() {
        if (this.previousSlot != -1 && mc.player != null) {
            mc.player.inventory.currentItem = this.previousSlot;
        }
        this.previousSlot = -1;
        this.targetPos = null;
        this.blocksToDestroy = null;
        super.onDisable();
    }

    private boolean isBedTouchingAir(BlockPos bedPos) {
        BlockState bedState = mc.world.getBlockState(bedPos);
        if (!(bedState.getBlock() instanceof BedBlock))
            return false;

        if (hasAdjacentAir(bedPos))
            return true;

        BlockPos otherPartPos = findOtherBedPart(bedPos, bedState);
        return otherPartPos != null && hasAdjacentAir(otherPartPos);
    }

    private BlockPos findOtherBedPart(BlockPos bedPos, BlockState bedState) {
        BedPart otherPart = bedState.get(BedBlock.PART) == BedPart.HEAD ? BedPart.FOOT : BedPart.HEAD;
        for (Direction direction : Direction.values()) {
            if (direction.getAxis().isHorizontal()) {
                BlockPos pos = bedPos.add(direction.getXOffset(), direction.getYOffset(), direction.getZOffset());
                BlockState state = mc.world.getBlockState(pos);
                if (state.getBlock() instanceof BedBlock && state.get(BedBlock.PART) == otherPart) {
                    return pos;
                }
            }
        }
        return null;
    }

    private boolean hasAdjacentAir(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockPos offsetPos = pos.add(direction.getXOffset(), direction.getYOffset(), direction.getZOffset());
            if (mc.world.getBlockState(offsetPos).isAir())
                return true;
        }
        return false;
    }

    private void invokeAutoTool(BlockPos targetBlockPos) {
        if (!this.getBooleanValueFromSettingName("AutoTool") || targetBlockPos == null) return;

        int bestToolSlot = InvManagerUtil.findBestToolFromHotbarSlotForBlock(mc.world.getBlockState(targetBlockPos));
        if (bestToolSlot != -1) {
            if (mc.player.inventory.currentItem != bestToolSlot % 9 && this.previousSlot == -1) {
                this.previousSlot = mc.player.inventory.currentItem;
            }

            if (bestToolSlot >= 36 && bestToolSlot <= 44) {
                mc.player.inventory.currentItem = bestToolSlot % 9;
            } else if (Client.getInstance().playerTracker.getMode() > 1) {
                String invMode = this.getStringSettingValueByName("Inv Mode");
                if (invMode.equals("OpenInv") && !(mc.currentScreen instanceof InventoryScreen)) {
                    return;
                }

                if (invMode.equals("FakeInv") && JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_11_1)) {
                    mc.getConnection().sendPacket(new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY));
                }

                mc.player.inventory.currentItem = InvManagerUtil.swapToolToHotbar(bestToolSlot);
                if (invMode.equals("FakeInv")) {
                    mc.getConnection().sendPacket(new CCloseWindowPacket(-1));
                }
            }
        }
    }

    private void resetAutoTool() {
        if (this.previousSlot != -1) {
            if (mc.player != null) {
                mc.player.inventory.currentItem = this.previousSlot;
            }
            this.previousSlot = -1;
        }
    }

    @EventTarget
    public void onUpdate(EventMotion event) {
        if (!this.isEnabled() || !event.isPre() || mc.player == null || mc.world == null || mc.playerController == null) {
            return;
        }

        this.blocksToDestroy = this.getBlocksToDestroy(this.getNumberValueBySettingName("Range") / 2.0F);
        if (this.blocksToDestroy.isEmpty()) {
            this.targetPos = null;
            this.resetAutoTool();
        } else if (mc.playerController.getCurrentGameType() != GameType.CREATIVE) {
                if (this.targetPos != null) {
                    if (mc.world.getBlockState(this.targetPos).isAir()
                            || Math.sqrt(
                            mc.player
                                    .getDistanceSq(
                                            (double) this.targetPos.getX() + 0.5,
                                            (double) this.targetPos.getY() + 0.5,
                                            (double) this.targetPos.getZ() + 0.5
                                    )
                    ) > 6.0) {

                        BlockPos baseTarget = this.blocksToDestroy.get(0);
                        if (this.getStringSettingValueByName("Mode").equalsIgnoreCase("Hypixel") && !this.isBedTouchingAir(baseTarget)) {
                            this.targetPos = new BlockPos(baseTarget.getX(), baseTarget.getY() + 1, baseTarget.getZ());
                        } else {
                            this.targetPos = baseTarget;
                        }
                    }

                    float[] rotations = RotationUtil.rotationToPos(
                            this.targetPos.getX(), this.targetPos.getZ(), this.targetPos.getY()
                    );
                    event.setYaw(rotations[0]);
                    event.setPitch(rotations[1]);
                    EventKeyPress keyPress = new EventKeyPress(0, false, this.targetPos);
                    EventBus.call(keyPress);
                } else {
                    BlockPos baseTarget = this.blocksToDestroy.get(0);
                    if (this.getStringSettingValueByName("Mode").equalsIgnoreCase("Hypixel") && !this.isBedTouchingAir(baseTarget)) {
                        this.targetPos = new BlockPos(baseTarget.getX(), baseTarget.getY() + 1, baseTarget.getZ());
                    } else {
                        this.targetPos = baseTarget;
                    }

                    float[] var6 = RotationUtil.rotationToPos(
                            (double) this.targetPos.getX() + 0.5, this.targetPos.getZ(), (double) this.targetPos.getY() + 0.5
                    );
                    event.setYaw(var6[0]);
                    event.setPitch(var6[1]);
                    EventKeyPress keyPress = new EventKeyPress(0, false, this.targetPos);
                    EventBus.call(keyPress);
                }

                this.invokeAutoTool(this.targetPos);

                mc.playerController.onPlayerDamageBlock(this.targetPos, BlockUtil.method34580(this.targetPos));
                if (!this.getBooleanValueFromSettingName("NoSwing")) {
                    mc.player.swingArm(Hand.MAIN_HAND);
                } else {
                    mc.getConnection().sendPacket(new CAnimateHandPacket(Hand.MAIN_HAND));
                }
            } else {

                for (BlockPos var9 : this.blocksToDestroy) {
                    BlockPos actualPos = var9;
                    if (this.getStringSettingValueByName("Mode").equalsIgnoreCase("Hypixel") && !this.isBedTouchingAir(var9)) {
                        actualPos = new BlockPos(var9.getX(), var9.getY() + 1, var9.getZ());
                    }
                    mc.getConnection().sendPacket(new CPlayerDiggingPacket(CPlayerDiggingPacket.Action.START_DESTROY_BLOCK, actualPos, BlockUtil.method34580(actualPos)));
                    if (!this.getBooleanValueFromSettingName("NoSwing")) {
                        mc.player.swingArm(Hand.MAIN_HAND);
                    } else {
                        mc.getConnection().sendPacket(new CAnimateHandPacket(Hand.MAIN_HAND));
                    }
                }
            }
        }

    @EventTarget
    public void onRender(EventRender3D var1) {
        if (this.targetPos != null && !mc.world.getBlockState(this.targetPos).isAir()) {
            int var4 = RenderUtil.applyAlpha(this.parseSettingValueToIntBySettingName("Color"), 0.4F);
            GL11.glPushMatrix();
            GL11.glDisable(2929);
            double var5 = (double) this.targetPos.getX() - mc.gameRenderer.getActiveRenderInfo().getPos().getX();
            double var7 = (double) this.targetPos.getY() - mc.gameRenderer.getActiveRenderInfo().getPos().getY();
            double var9 = (double) this.targetPos.getZ() - mc.gameRenderer.getActiveRenderInfo().getPos().getZ();
            AxisAlignedBB var11 = mc.world.getBlockState(this.targetPos).getCollisionShape(mc.world, this.targetPos).getBoundingBox();
            BoundingBox var12 = new BoundingBox(
                    var5 + var11.minX,
                    var7 + var11.minY,
                    var9 + var11.minZ,
                    var5 + var11.maxX,
                    var7 + var11.maxY,
                    var9 + var11.maxZ
            );
            RenderUtil.render3DColoredBox(var12, var4);
            GL11.glEnable(2929);
            GL11.glPopMatrix();
        }
    }

    public boolean isReplaceable(BlockPos pos) {
        Block block = mc.world.getBlockState(pos).getBlock();
        return mc.world.getBlockState(pos).getMaterial().isReplaceable() || block instanceof BushBlock;
    }

    public List<BlockPos> getBlocksToDestroy(float range) {
        ArrayList<BlockPos> blocksToDestroy = new ArrayList<>();

        for (float y = range + 2.0F; y >= -range + 1.0F; y--) {
            for (float x = -range; x <= range; x++) {
                for (float z = -range; z <= range; z++) {
                    BlockPos pos = new BlockPos(
                            mc.player.getPosX() + (double) x,
                            mc.player.getPosY() + (double) y,
                            mc.player.getPosZ() + (double) z
                    );
                    if (!mc.world.getBlockState(pos).isAir()
                            && mc.world.getBlockState(pos).getFluidState().isEmpty()
                            && Math.sqrt(
                            mc.player.getDistanceSq((double) pos.getX() + 0.5, (double) pos.getY() + 0.5, (double) pos.getZ() + 0.5)
                    ) < (double) range) {
                        String mode = this.getStringSettingValueByName("Mode");
                        switch (mode) {
                            case "One hit":
                                if (!this.isReplaceable(pos)) {
                                    continue;
                                }
                                break;
                            case "Bed":
                            case "Hypixel":
                                if (!(mc.world.getBlockState(pos).getBlock() instanceof BedBlock)) {
                                    continue;
                                }
                                break;
                            case "Egg":
                                if (!(mc.world.getBlockState(pos).getBlock() instanceof DragonEggBlock)) {
                                    continue;
                                }
                        }

                        blocksToDestroy.add(pos);
                    }
                }
            }
        }

        return blocksToDestroy;
    }
}
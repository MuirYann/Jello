package com.mentalfrostbyte.jello.util.game.player.tracker;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.util.game.MinecraftUtil;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.CConfirmTeleportPacket;
import net.minecraft.network.play.client.CPickItemPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;























public class PacketOrderTracker implements MinecraftUtil {
    private boolean attacking;
    private boolean interacting;
    private boolean rightClicking;
    private boolean picking;
    private boolean releasing;
    private boolean digging;
    private boolean usedItem;






    private boolean usingItem;

    private volatile long movementGeneration;
    private long lastMovementPacketTime;
    private final SubmittedMovementAccumulator submittedMovement = new SubmittedMovementAccumulator();

    public void init() {
        EventBus.register(this);
    }

    @EventTarget
    @LowestPriority
    public void onSendPacket(EventSendPacket event) {
        if (mc.player == null || mc.world == null) {
            this.reset();
            this.usingItem = false;
            return;
        }

        if (event.cancelled) {
            return;
        }

        IPacket<?> packet = event.packet;


        if (packet instanceof CUseEntityPacket use) {
            if (use.getAction() == CUseEntityPacket.Action.ATTACK) {
                this.attacking = true;
            } else {
                this.interacting = true;
                this.rightClicking = true;
            }
        } else if (packet instanceof CPlayerDiggingPacket dig) {
            switch (dig.getAction()) {
                case RELEASE_USE_ITEM -> {
                    this.releasing = true;
                    this.usingItem = false;
                }
                case START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> this.digging = true;
                default -> { }
            }
        } else if (packet instanceof CPlayerTryUseItemPacket
                || packet instanceof CPlayerTryUseItemOnBlockPacket) {
            this.rightClicking = true;
            this.usedItem = true;
            this.usingItem = true;
        } else if (packet instanceof CPickItemPacket) {
            this.picking = true;
        }
    }

    /** Called on the submitting thread after cancellation/PLAY checks, before queueing movement. */
    public void onMovementPacketDispatched() {
        this.lastMovementPacketTime = System.nanoTime();
        this.movementGeneration++;
        this.reset();
    }

    public long getMovementGeneration() {
        return this.movementGeneration;
    }

    /** Called directly by NetworkManager after final cancellation/PLAY checks. */
    public void onPacketDispatched(NetworkManager connection, IPacket<?> packet, boolean passenger) {
        NetworkManager activeConnection = this.activeConnection();
        if (connection != activeConnection || mc.player == null || mc.world == null) {
            return;
        }
        this.submittedMovement.bind(activeConnection, mc.player);
        if (packet instanceof CConfirmTeleportPacket) {
            // ClientPlayNetHandler applies and records the correction before this ACK.
            this.submittedMovement.seedCorrection(mc.player.lastReportedPosX, mc.player.lastReportedPosY,
                    mc.player.lastReportedPosZ, mc.player.lastReportedYaw, mc.player.lastReportedPitch);
        } else if (packet instanceof CPlayerPacket movement) {
            boolean position = movement instanceof CPlayerPacket.PositionPacket
                    || movement instanceof CPlayerPacket.PositionRotationPacket;
            boolean rotation = movement instanceof CPlayerPacket.RotationPacket
                    || movement instanceof CPlayerPacket.PositionRotationPacket;
            this.submittedMovement.submit(this.movementGeneration,
                    position, movement.getX(0.0D), movement.getY(0.0D), movement.getZ(0.0D),
                    rotation, movement.getYaw(0.0F), movement.getPitch(0.0F), passenger);
        } else if (passenger) {
            this.submittedMovement.reset();
        }
    }

    /** Invalidate immediately on the submitting thread when PLAY movement is rejected. */
    public void resetSubmittedMovement(NetworkManager connection) {
        if (connection == this.activeConnection()) {
            this.submittedMovement.reset();
        }
    }

    public SubmittedMovementAccumulator.Snapshot getSubmittedMovement() {
        NetworkManager connection = this.activeConnection();
        this.submittedMovement.bind(connection, mc.world == null ? null : mc.player);
        return this.submittedMovement.getSnapshot();
    }

    private NetworkManager activeConnection() {
        return mc.getConnection() == null ? null : mc.getConnection().getNetworkManager();
    }

    public void resetFromBoundary() {
        this.reset();
    }

    private void reset() {
        this.attacking = false;
        this.interacting = false;
        this.rightClicking = false;
        this.picking = false;
        this.releasing = false;
        this.digging = false;
        this.usedItem = false;
    }

    public boolean isMovementStalled() {
        return System.nanoTime() - this.lastMovementPacketTime > 60_000_000L;
    }




    public boolean canSendUseItemPacket() {
        return !this.releasing && !this.digging;
    }





    public boolean isIdle() {
        return !this.attacking && !this.rightClicking && !this.picking && !this.releasing && !this.digging;
    }









    public boolean isUseItemOrderValid() {
        return !this.attacking || this.interacting;
    }

    public boolean hasUsedItemThisInterval() {
        return this.usedItem;
    }








    public boolean isUsingItem() {
        return this.usingItem;
    }
}

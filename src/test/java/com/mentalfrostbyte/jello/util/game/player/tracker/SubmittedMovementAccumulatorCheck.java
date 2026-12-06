package com.mentalfrostbyte.jello.util.game.player.tracker;

/** Pure-Java regressions; no Minecraft, Netty, OpenGL context, or server required. */
public final class SubmittedMovementAccumulatorCheck {
    private static int checks;

    public static void main(String[] args) {
        partialPacketsRetainOnlySubmittedFields();
        unsubmittedMovementCannotChangeTheBaseline();
        otherMovementBoundariesDoNotPublishWalkingMovement();
        ownershipChangesDiscardPreviousPlayers();
        correctionAcknowledgementSeedsButDoesNotPublishMovement();
        passengerAndInvalidPacketsCannotBecomeWalkingHistory();
        System.out.println("SubmittedMovementAccumulatorCheck: " + checks + " checks passed");
    }

    private static void partialPacketsRetainOnlySubmittedFields() {
        var history = new SubmittedMovementAccumulator();
        history.bind(new Object(), new Object());
        history.submit(1, true, 10, 64, 20, false, 0, 0, false);
        var position = history.getSnapshot();
        require(position.hasPosition() && !position.hasRotation(), "a position does not invent an initial look");
        history.submit(2, false, 0, 0, 0, true, 90, 82, false);
        var rotation = history.getSnapshot();
        require(rotation.hasPosition() && rotation.hasRotation(), "separate position/look submissions complete the baseline");
        require(rotation.x() == 10 && rotation.y() == 64 && rotation.z() == 20,
                "rotation-only movement retains submitted coordinates");
        require(rotation.yaw() == 90 && rotation.pitch() == 82 && rotation.generation() == 2,
                "rotation-only movement publishes its own look and generation");
        require(position.generation() == 1 && !position.hasRotation(), "previous snapshots remain immutable");
        history.submit(3, true, 11, 65, 21, false, -500, -500, false);
        var moved = history.getSnapshot();
        require(moved.x() == 11 && moved.y() == 65 && moved.z() == 21
                && moved.yaw() == 90 && moved.pitch() == 82, "position-only movement retains submitted look");
        history.submit(4, false, 0, 0, 0, false, 0, 0, false);
        var ground = history.getSnapshot();
        require(ground.generation() == 4 && ground.x() == 11 && ground.pitch() == 82,
                "ground-only walking movement supplies a new boundary without inventing pose fields");
    }

    private static void unsubmittedMovementCannotChangeTheBaseline() {
        var history = new SubmittedMovementAccumulator();
        history.submit(10, true, 1, 64, 2, true, 30, 80, false);
        var beforeCancellation = history.getSnapshot();
        // A canceled/pre-PLAY movement never invokes submit, even if the native
        // ClientPlayerEntity has already advanced its lastReported fields.
        double nativeLastReportedXAfterCancellation = 99;
        float nativeLastReportedYawAfterCancellation = 170;
        require(history.getSnapshot() == beforeCancellation, "a cancellation has no submission snapshot");
        history.submit(11, false, 0, 0, 0, true, 40, 81, false);
        require(history.getSnapshot().x() == 1
                && history.getSnapshot().x() != nativeLastReportedXAfterCancellation,
                "a later look does not inherit coordinates from a canceled movement");
        history.submit(12, true, 2, 64, 3, false, 0, 0, false);
        require(history.getSnapshot().yaw() == 40
                && history.getSnapshot().yaw() != nativeLastReportedYawAfterCancellation,
                "a later position does not inherit look from a canceled movement");
    }

    private static void otherMovementBoundariesDoNotPublishWalkingMovement() {
        var history = new SubmittedMovementAccumulator();
        history.submit(20, true, 1, 64, 2, true, 30, 80, false);
        // CInput/CMoveVehicle still advance PacketOrderTracker's shared generation,
        // but only CPlayer walking packets call this accumulator's submit method.
        long afterVehicleInput = 22;
        require(history.getSnapshot().generation() < afterVehicleInput,
                "input/vehicle movement is not mistaken for new walking movement");
        history.submit(23, false, 0, 0, 0, false, 0, 0, false);
        require(history.getSnapshot().generation() == 23, "the next walking boundary adopts the shared generation");
    }

    private static void ownershipChangesDiscardPreviousPlayers() {
        var history = new SubmittedMovementAccumulator();
        Object firstConnection = new Object();
        Object firstPlayer = new Object();
        history.bind(firstConnection, firstPlayer);
        history.submit(30, true, 1, 64, 2, true, 30, 80, false);
        history.bind(firstConnection, firstPlayer);
        require(history.getSnapshot().hasPosition(), "rebinding the same owners preserves valid history");
        history.bind(firstConnection, new Object());
        require(!history.getSnapshot().hasPosition() && !history.getSnapshot().hasRotation(),
                "respawn/player replacement discards both baseline components");
        history.submit(31, false, 0, 0, 0, true, 50, 83, false);
        require(!history.getSnapshot().hasPosition(), "a new player's look does not inherit the old player's position");
        history.bind(new Object(), firstPlayer);
        require(history.getSnapshot().generation() == -1, "server changes invalidate the published generation");
        history.submit(32, true, 50, 70, 30, true, 80, 82, false);
        history.bind(null, null);
        require(!history.getSnapshot().hasPosition(), "disconnect clears walking history");
    }

    private static void correctionAcknowledgementSeedsButDoesNotPublishMovement() {
        var history = new SubmittedMovementAccumulator();
        history.submit(40, true, 1, 64, 2, true, 30, 80, false);
        history.seedCorrection(100, 75, 200, 120, 70);
        require(history.getSnapshot().generation() == -1, "a teleport ACK is not itself walking movement");
        // Even if the native follow-up full PosLook is canceled, the server's
        // correction is an authoritative baseline for the next partial packet.
        history.submit(41, false, 0, 0, 0, true, 121, 71, false);
        var look = history.getSnapshot();
        require(look.hasPosition() && look.hasRotation() && look.x() == 100 && look.y() == 75 && look.z() == 200,
                "rotation-only movement can resume on the correction baseline");
        require(look.yaw() == 121 && look.pitch() == 71 && look.generation() == 41,
                "correction recovery still requires a new submitted walking generation");
        history.seedCorrection(-10, 80, -20, -90, 82);
        history.submit(42, true, -11, 80, -21, false, 0, 0, false);
        require(history.getSnapshot().yaw() == -90 && history.getSnapshot().pitch() == 82,
                "position-only movement can also resume on the correction baseline");
    }

    private static void passengerAndInvalidPacketsCannotBecomeWalkingHistory() {
        var history = new SubmittedMovementAccumulator();
        history.submit(50, true, 1, 64, 2, true, 30, 80, false);
        history.submit(51, false, 0, 0, 0, true, 40, 82, true);
        require(history.getSnapshot().generation() == -1, "riding look invalidates walking history");
        history.submit(52, false, 0, 0, 0, false, 0, 0, false);
        require(!history.getSnapshot().hasPosition() && !history.getSnapshot().hasRotation(),
                "dismount status cannot resurrect a pre-passenger baseline");
        history.submit(53, true, 0.5, -999, 0.7, true, 40, 82, false);
        require(history.getSnapshot().generation() == -1, "legacy passenger velocity sentinel cannot become a position");
        history.submit(54, true, Double.NaN, 64, 2, true, 30, 80, false);
        require(!history.getSnapshot().hasPosition(), "non-finite coordinates invalidate the whole baseline");
        history.submit(55, true, 1, 64, 2, true, Float.POSITIVE_INFINITY, 80, false);
        require(!history.getSnapshot().hasRotation(), "non-finite rotation invalidates the whole baseline");
        history.seedCorrection(10, Double.NaN, 20, 30, 80);
        history.submit(56, false, 0, 0, 0, true, 40, 82, false);
        require(!history.getSnapshot().hasPosition(), "invalid corrections never seed a fabricated position");
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

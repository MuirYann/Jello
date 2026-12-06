package com.mentalfrostbyte.jello.module.impl.movement.liquidbounce;

import com.mentalfrostbyte.jello.module.impl.movement.compat.JumpCycle;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.impl.movement.compat.TeleportPath;

/** Standalone checks: no game startup, assets, OpenGL context or test framework required. */
public final class MovementBehaviorCheck {
    private static int checks;

    public static void main(String[] args) {
        directionAndSpeed();
        flightControls();
        orbitPlanner();
        longJumpLifecycle();
        teleportSteps();
        System.out.println("MovementBehaviorCheck: " + checks + " checks passed");
    }

    private static void directionAndSpeed() {
        var forward = MovementPhysics.strafe(0.0, 0.0, 0.0F, 1.0F, 0.0F, 0.4, 1.0);
        near(forward.x(), 0.0, "yaw zero forward X");
        near(forward.z(), 0.4, "yaw zero forward Z");
        var left = MovementPhysics.strafe(0.0, 0.0, 0.0F, 0.0F, 1.0F, 0.4, 1.0);
        near(left.x(), 0.4, "left X");
        near(left.z(), 0.0, "left Z");
        var west = MovementPhysics.strafe(0.0, 0.0, 90.0F, 1.0F, 0.0F, 0.4, 1.0);
        near(west.x(), -0.4, "yaw 90 forward X");
        for (int yaw = -180; yaw <= 180; yaw += 45) {
            for (int forwardInput = -1; forwardInput <= 1; forwardInput++) {
                for (int sideways = -1; sideways <= 1; sideways++) {
                    var motion = MovementPhysics.strafe(0.0, 0.0, yaw, forwardInput, sideways, 0.4, 1.0);
                    near(motion.speed(), forwardInput == 0 && sideways == 0 ? 0.0 : 0.4,
                            "diagonal normalization yaw=" + yaw + " input=" + forwardInput + "," + sideways);
                }
            }
        }
        var blend = MovementPhysics.strafe(1.0, 0.0, 0.0F, 1.0F, 0.0F, 1.0, 0.5);
        near(blend.x(), 0.5, "partial strafe retains existing X");
        near(blend.z(), 0.5, "partial strafe adds desired Z");
        var cap = MovementPhysics.cap(3.0, 4.0, 2.0);
        near(cap.x(), 1.2, "horizontal cap preserves X direction");
        near(cap.z(), 1.6, "horizontal cap preserves Z direction");
    }

    private static void flightControls() {
        near(MovementPhysics.vertical(true, false, 0.7, 0.3, -0.01), 0.7, "jump ascends");
        near(MovementPhysics.vertical(false, true, 0.7, 0.3, -0.01), -0.3, "sneak descends");
        near(MovementPhysics.vertical(true, true, 0.7, 0.3, 0.0), 0.0, "opposed vertical inputs cancel");
        near(MovementPhysics.vertical(false, false, 0.7, 0.3, -0.01), -0.01, "idle glide");
    }

    private static void orbitPlanner() {
        var tangent = MovementPhysics.orbit(5.0, 0.0, 0.4, 5.0, 1);
        near(tangent.x(), 0.0, "at-radius orbit has no radial pull");
        near(tangent.z(), 0.4, "at-radius orbit tangent");
        var approach = MovementPhysics.orbit(8.0, 0.0, 0.4, 5.0, 1);
        check(approach.x() > 0.0, "outside radius approaches target");
        near(approach.speed(), 0.4, "approach preserves movement budget");
        var retreat = MovementPhysics.orbit(3.0, 0.0, 0.4, 5.0, 1);
        check(retreat.x() < 0.0, "inside radius retreats");
        var reverse = MovementPhysics.orbit(3.0, 0.0, 0.4, 5.0, -1);
        near(reverse.x(), retreat.x(), "direction flip keeps radial correction");
        near(reverse.z(), -retreat.z(), "direction flip reverses tangent");
        near(MovementPhysics.orbit(0.0, 0.0, 0.4, 5.0, 1).speed(), 0.0,
                "coincident target avoids undefined direction");
    }

    private static void longJumpLifecycle() {
        JumpCycle cycle = new JumpCycle();
        check(!cycle.consumeBoost(), "no boost before jumping");
        cycle.jump();
        check(!cycle.updateGround(true), "initial grounded jump frame is not a landing");
        check(cycle.consumeBoost(), "jump arms a boost");
        check(!cycle.consumeBoost(), "boost is consumed exactly once");
        check(!cycle.updateGround(false), "airborne frame does not finish");
        check(cycle.updateGround(true), "landing completes a boosted jump");
        check(!cycle.hasJumped() && !cycle.consumeBoost(), "landing clears state");
        cycle.jump();
        cycle.reset();
        check(!cycle.hasJumped() && !cycle.consumeBoost(), "disable clears pending boost");
    }

    private static void teleportSteps() {
        var from = new TeleportPath.Point(1.0, 64.0, -3.0);
        var shortEnd = new TeleportPath.Point(1.0, 64.0, -2.0);
        var shortPath = TeleportPath.steps(from, shortEnd, 8.0);
        check(shortPath.size() == 1 && shortPath.get(0).equals(shortEnd), "short teleport includes exact endpoint");
        var end = new TeleportPath.Point(26.0, 70.0, -3.0);
        var path = TeleportPath.steps(from, end, 8.0);
        check(path.size() == 4 && path.get(path.size() - 1).equals(end), "long teleport includes exact endpoint");
        var previous = from;
        for (var point : path) {
            double dx = point.x() - previous.x();
            double dy = point.y() - previous.y();
            double dz = point.z() - previous.z();
            check(Math.sqrt(dx * dx + dy * dy + dz * dz) <= 8.0 + 1.0E-9, "teleport step respects maximum length");
            previous = point;
        }
        check(TeleportPath.steps(from, from, 8.0).get(0).equals(from), "zero distance stays finite");
        boolean rejected = false;
        try {
            TeleportPath.steps(from, new TeleportPath.Point(Double.NaN, 0.0, 0.0), 8.0);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "nonfinite destination rejected");
    }

    private static void near(double actual, double expected, String message) {
        check(Double.isFinite(actual) && Math.abs(actual - expected) < 1.0E-8,
                message + " (expected " + expected + ", got " + actual + ")");
    }

    private static void check(boolean passed, String message) {
        checks++;
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}

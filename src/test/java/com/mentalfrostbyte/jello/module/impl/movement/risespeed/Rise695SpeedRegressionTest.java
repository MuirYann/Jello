package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import java.util.HashSet;
import java.util.List;
import net.minecraft.network.play.client.CPlayerPacket;

/** Standalone scoped checks; run with -ea and target/classes + dependency classpath. */
public final class Rise695SpeedRegressionTest {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private static void near(double actual, double expected, String message) { check(Math.abs(actual - expected) < 1E-7, message + ": " + actual); }
    public static void main(String[] args) {
        List<String> exact = List.of("Vanilla", "Strafe", "WD Prediction", "Vulcan", "Watchdog", "NCP", "MiniBlox", "Verus", "Matrix", "BlocksMC", "MineMenClub", "WD 6 Tick", "KoksCraft", "Legit", "Polar", "Tatako", "Grim", "Grim 2", "NCP Y-Port");
        check(RiseSpeedModes.NAMES.equals(exact), "reference's exact 19-mode registration order");
        check(new HashSet<>(exact).size() == 19, "no duplicated or invented mode");
        for (String name : exact) {
            check(RiseSpeedModes.migrate(name).equals(name), "current name survives migration");
            check(RiseSpeedModes.create(name, null) != null, "every registered mode has a concrete implementation: " + name);
        }
        check(RiseSpeedModes.migrate("UpdatedNCP").equals("NCP"), "NCP legacy alias");
        check(RiseSpeedModes.migrate("Hypixel").equals("Watchdog"), "Hypixel legacy alias");
        check(RiseSpeedModes.migrate("HypixelNew").equals("Watchdog"), "HypixelNew legacy alias");
        check(RiseSpeedModes.migrate("Minemen").equals("MineMenClub"), "Minemen legacy alias");
        check(RiseSpeedModes.migrate("YPort").equals("NCP Y-Port"), "YPort legacy alias");
        check(RiseSpeedModes.migrate("Watchdog Prediction").equals("WD Prediction"), "long Watchdog label migration");
        check(RiseSpeedModes.migrate("Watchdog 6 Tick").equals("WD 6 Tick"), "long Watchdog tick label migration");
        check(RiseSpeedModes.migrate("Old NCP Y-port").equals("NCP Y-Port"), "long NCP label migration");
        check(RiseSpeedModes.canonical("WD Prediction").equals("Watchdog Prediction"), "short label resolves to behavior key");
        check(RiseSpeedModes.migrate("AAC").equals("Vanilla"), "unsupported legacy mode fallback");
        check(RiseSpeedModes.migrate(null).equals("Vanilla"), "missing mode fallback");
        near(RiseSpeedMath.direction(0, 1, 0), 0, "forward yaw");
        near(RiseSpeedMath.direction(0, 1, 1), -45, "forward-left yaw");
        near(RiseSpeedMath.direction(0, -1, 1), 225, "back-left yaw");
        near(RiseSpeedMath.direction(0, 0, -1), 90, "right yaw");
        near(RiseSpeedMath.angleDifference(179, -179), 2, "angle wrap");
        near(RiseSpeedMath.predictedMotion(0.42, 2), ((0.42 - 0.08) * 0.98F - 0.08) * 0.98F, "multi-tick gravity");
        double base = 0.2873;
        double ncp = RiseSpeedMath.bunnySpeed(0, base, 0, 1.75, 0.66);
        double blocks = RiseSpeedMath.bunnySpeed(0, base, 0, 2.15, 0.8);
        check(blocks > ncp, "NCP and BlocksMC ground boosts are distinct");
        near(RiseSpeedMath.bunnySpeed(ncp, base, 1, 1.75, 0.66), ncp - 0.66 * (ncp - base), "NCP slope");
        near(RiseSpeedMath.bunnySpeed(blocks, base, 2, 2.15, 0.8), blocks - blocks / 159.9F, "air decay");
        near(RiseSpeedMath.trim(0.0049), 0, "prediction near-zero trim");
        near(RiseSpeedMath.trim(-0.006), -0.006, "prediction retained motion");
        RiseSpeedFloatLease timer = new RiseSpeedFloatLease();
        near(timer.apply(1, 30), 30, "timer write");
        near(timer.apply(30, 2), 2, "same owner rewrite");
        near(timer.release(2), 1, "disable restores original timer");
        near(timer.release(0.7F), 0.7F, "repeat cleanup preserves current timer");
        timer.apply(1, 30);
        near(timer.release(1.5F), 1.5F, "cleanup must not clobber another module's timer");
        timer.apply(1, 30); timer.apply(1.5F, 2);
        near(timer.release(2), 1.5F, "reacquisition remembers external owner's value");
        RiseSpeedFloatLease step = new RiseSpeedFloatLease(); step.apply(0.6F, 0.2F);
        near(step.release(0.2F), 0.6F, "six-tick step height cleanup");
        CPlayerPacket position = new CPlayerPacket.PositionPacket(12.5, 64, -9.5, false);
        check(position.moving && position.getYaw(123) == 123 && !position.isOnGround(), "native position-only packet semantics");
        near(position.getX(0), 12.5, "position packet x");
        CPlayerPacket rotation = new CPlayerPacket.PositionRotationPacket(1, 2, 3, 45, -20, false);
        check(rotation.moving && rotation.getYaw(123) == 45 && rotation.getPitch(123) == -20, "native Matrix position+rotation packet");
        check(new CPlayerPacket(true).isOnGround() && !new CPlayerPacket(false).isOnGround(), "Grim ground-only true/false pair");
        System.out.println("Rise695SpeedRegressionTest: PASS (" + checks + " checks)");
    }
}

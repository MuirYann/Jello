package com.mentalfrostbyte.jello.module.impl.combat.support;

import java.util.List;

/** Standalone regression checks for the production math and target-lock state machine. */
public final class CombatMathCheck {
    public static void main(String[] args) {
        close(CombatMath.wrap(359), -1, 0, "yaw wrap");
        close(CombatMath.approach(179, -179, 1), 180, 0, "shortest turn across wrap");
        close(CombatMath.approach(20, 23, 30), 23, 0, "no turn overshoot");
        close(CombatMath.boxedDistanceSquared(0, 1.6, 0, 2.7, 0, -0.3, 3.3, 1.8, 0.3), 7.29, 1e-10, "range to box surface");
        close(CombatMath.boxedDistanceSquared(3, 1, 0, 2.7, 0, -0.3, 3.3, 1.8, 0.3), 0, 0, "eyes inside box");
        close(CombatMath.boxedDistanceSquared(0, 3, 0, 2, 0, 2, 3, 1, 3), 12, 0, "three-axis box distance");
        close(CombatMath.bowSpeed(0), 0, 0, "unpulled bow");
        close(CombatMath.bowSpeed(20), 3, 1e-10, "full pull");
        close(CombatMath.bowSpeed(2000), 3, 1e-10, "pull cap");
        check(CombatMath.bowIntercept(1000, 0, 0, 0, 0, 0, 0, 0, 0, 3, false) == null, "unreachable shot rejected");
        check(CombatMath.bowIntercept(20, 0, 0, 0, 0, 0, 0, 0, 0, Double.NaN, true) == null, "invalid speed rejected");
        for (double distance : new double[]{0.2, 1, 4, 10, 30, 60, 90}) {
            checkShot(distance, -0.8, 0, 0, 0, 0, 0, 0, 0, 3, false);
            checkShot(distance, 0.2, 3, 0.12, 0, -0.07, 0.1, 0, 0.02, 3, true);
        }
        checkShot(8, -2, -6, -0.2, 0.04, 0.1, -0.05, 0.08, 0.03, 2, true);
        targetCycle();
        check(!CrystalDamagePolicy.accepts(30, 20, 20, 4, 12, 3, true, false), "lethal enemy damage cannot override anti-suicide");
        check(!CrystalDamagePolicy.accepts(25, 13, 20, 4, 12, 3, true, false), "maximum self damage is absolute");
        check(!CrystalDamagePolicy.accepts(5, 3, 5, 4, 12, 3, true, false), "health floor enforced");
        check(!CrystalDamagePolicy.accepts(4, 4, 20, 4, 12, 3, true, true), "efficient requires strictly higher enemy damage");
        check(CrystalDamagePolicy.accepts(5, 2, 20, 4, 12, 3, true, true), "useful crystal accepted");
        check(!CrystalDamagePolicy.accepts(Float.NaN, 0, 20, 4, 12, 3, true, false), "invalid damage rejected");
        System.out.println("CombatMathCheck passed: box reach, wrapped turns, discrete arrow interception, target lifecycle and crystal policy");
    }

    private static void checkShot(double dx, double dy, double dz, double vx, double vy, double vz,
                                  double ivx, double ivy, double ivz, double speed, boolean predict) {
        double[] solution = CombatMath.bowIntercept(dx, dy, dz, vx, vy, vz, ivx, ivy, ivz, speed, predict);
        check(solution != null, "reachable shot has a solution at " + dx);
        double yaw = Math.toRadians(solution[0]);
        double pitch = Math.toRadians(solution[1]);
        double mx = -Math.sin(yaw) * Math.cos(pitch) * speed + ivx;
        double my = -Math.sin(pitch) * speed + ivy;
        double mz = Math.cos(yaw) * Math.cos(pitch) * speed + ivz;
        double x = 0, y = 0, z = 0;
        int fullTicks = (int) solution[2];
        for (int tick = 0; tick < fullTicks; tick++) {
            x += mx; y += my; z += mz;
            mx *= 0.99; my = my * 0.99 - 0.05; mz *= 0.99;
        }
        double fraction = solution[2] - fullTicks;
        x += mx * fraction; y += my * fraction; z += mz * fraction;
        double lead = predict ? Math.min(solution[2], 20) : 0;
        close(x, dx + vx * lead, 1e-6, "arrow x matches independently replayed movement");
        close(y, dy + vy * lead, 1e-6, "arrow y matches independently replayed movement");
        close(z, dz + vz * lead, 1e-6, "arrow z matches independently replayed movement");
    }

    private static void targetCycle() {
        TargetCycle<String> cycle = new TargetCycle<>();
        check("a".equals(cycle.select(List.of("a", "b"), "Single", 2)), "first target");
        check("a".equals(cycle.select(List.of("b", "a"), "Single", 2)), "lock survives priority reorder");
        check("b".equals(cycle.select(List.of("b"), "Single", 2)), "removed target is replaced immediately");
        check(cycle.select(List.of(), "Single", 2) == null, "empty world clears target");
        check("a".equals(cycle.select(List.of("a", "b"), "Switch", 2)), "switch starts with first");
        check("a".equals(cycle.select(List.of("a", "b"), "Switch", 2)), "switch keeps full window");
        check("b".equals(cycle.select(List.of("a", "b"), "Switch", 2)), "switch advances on deadline");
        check("a".equals(cycle.select(List.of("a", "b"), "Multi", 2)), "mode change clears old lock");
        cycle.attacked("Multi");
        check("b".equals(cycle.select(List.of("a", "b"), "Multi", 2)), "successful multi hit advances one target");
        check("b".equals(cycle.select(List.of("a", "b"), "Multi", 2)), "no extra advance without attack");
        check("a".equals(cycle.select(List.of("a", "b"), "Multiple", 2)), "Rise Multiple mode starts at first target");
        check("a".equals(cycle.select(List.of("a", "b"), "Multiple", 2)), "Rise Multiple mode remains on batch primary target");
        cycle.reset();
        check("x".equals(cycle.select(List.of("x"), "Switch", 0)), "invalid switch delay cannot stall tracker");
    }

    private static void close(double value, double expected, double tolerance, String message) {
        if (!Double.isFinite(value) || Math.abs(value - expected) > tolerance) {
            throw new AssertionError(message + ": " + value + " != " + expected);
        }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

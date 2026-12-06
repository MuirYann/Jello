package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

/** Standalone checks; no Minecraft singleton, server, graphics context or test framework. */
public final class ScaffoldPlacementStateCheck {
    public static void main(String[] args) {
        ScaffoldPlacementState state = new ScaffoldPlacementState();
        state.reset(-0.01D);
        check(state.placementY(-0.01D, 0D, "Off", false) == -2, "negative coordinates must floor, not truncate");
        state.reset(64D);
        state.tick(64D, true);
        state.tick(65.2D, false);
        check(state.placementY(65.2D, 0.1D, "On", true) == 63, "On must retain last grounded height during jumps");
        check(state.placementY(65.2D, 0.1D, "JumpKey", false) == 63, "JumpKey holds while released");
        check(state.placementY(65.2D, 0.1D, "JumpKey", true) == 64, "JumpKey permits a manual ascent");
        check(state.placementY(65.2D, 0.19D, "Falling", false) == 63, "Falling holds near the apex");
        check(state.placementY(65.2D, 0.3D, "Falling", false) == 64, "Falling releases on ascent");
        state.tick(66D, true);
        check(state.placementY(67D, 0.1D, "On", false) == 65, "landing on stairs must update grounded height");
        state.placed(3);
        check(!state.ready(), "prevent two placements in one tick");
        state.tick(66D, true);
        check(!state.ready(), "first delayed tick");
        state.tick(66D, true);
        check(!state.ready(), "second delayed tick");
        state.tick(66D, true);
        check(state.ready(), "delay expires on its tick boundary");
        state.placed(0);
        check(!state.ready(), "zero delay must still prevent duplicate work in one tick");
        state.tick(66D, true);
        check(state.ready(), "zero delay permits the following game tick");
        state.placed(40);
        state.reset(12D);
        check(state.ready(), "a new world must clear pending cooldown");

        double forward = ScaffoldPlacementState.positionScore(0.5D, 63D, 2.5D, 0.5D, 63D, 0.5D, 0D, 1D);
        double sideways = ScaffoldPlacementState.positionScore(1.5D, 63D, 0.5D, 0.5D, 63D, 0.5D, 0D, 1D);
        check(forward < sideways, "prefer the movement line over a closer sideways block");
        double center = ScaffoldPlacementState.positionScore(-0.5D, 63D, -0.5D, -0.5D, 63D, -0.5D, 0D, 0D);
        double neighbor = ScaffoldPlacementState.positionScore(0.5D, 63D, -0.5D, -0.5D, 63D, -0.5D, 0D, 0D);
        check(Double.isFinite(center) && center < neighbor, "standing still must use finite nearest-block priority");
        float[] wrapped = ScaffoldPlacementState.limitRotation(179F, 0F, -179F, 0F, 10F, 0.5D);
        check(wrapped[0] > 179F && wrapped[0] < 182F, "yaw must cross the short side of the 180-degree boundary");
        float[] limited = ScaffoldPlacementState.limitRotation(0F, 0F, 90F, 90F, 10F, 0.5D);
        check(Math.hypot(limited[0], limited[1]) < 10.2D, "combined yaw/pitch speed must be bounded");
        float[] clamped = ScaffoldPlacementState.limitRotation(0F, 89F, 0F, 200F, 180F, 1D);
        check(clamped[1] <= 90F, "pitch never leaves the legal range");
        for (double sensitivity : new double[]{0D, 0.5D, 1D}) {
            float[] fixed = ScaffoldPlacementState.limitRotation(15F, 30F, 123.456F, 67.89F, 180F, sensitivity);
            double step = Math.pow(sensitivity * 0.6D + 0.2D, 3D) * 1.2D;
            double steps = (fixed[0] - 15F) / step;
            check(Math.abs(steps - Math.rint(steps)) < 0.002D, "rotation must be aligned to a real mouse step");
        }
        for (float speed : new float[]{0F, 0.01F, 0.3F, 1F, 10F, 180F}) {
            for (double sensitivity : new double[]{0D, 0.5D, 1D, Double.NaN}) {
                float[] result = ScaffoldPlacementState.limitRotation(12F, 34F, -150F, -70F, speed, sensitivity);
                check(Math.hypot(result[0] - 12F, result[1] - 34F) <= speed + 0.0001D,
                        "quantization must not exceed the configured combined speed");
                check(Float.isFinite(result[0]) && Float.isFinite(result[1]), "rotation remains finite");
            }
        }
        for (float speed : new float[]{-1F, Float.NaN, Float.POSITIVE_INFINITY}) {
            float[] result = ScaffoldPlacementState.limitRotation(12F, 34F, 90F, -70F, speed, 0.5D);
            check(result[0] == 12F && result[1] == 34F, "invalid speeds must preserve the rotation");
        }
        int[][] diagonal = ScaffoldPlacementState.expandPath(0.5D, 0.5D, 45F, 1);
        check(contains(diagonal, -1, 0) && contains(diagonal, 0, 1) && contains(diagonal, -1, 1),
                "one-block diagonal expansion includes both horizontal corner supports and its diagonal cell");
        int[][] shallow = ScaffoldPlacementState.expandPath(0.99D, 0.1D, -10F, 1);
        check(contains(shallow, 1, 0), "fractional origins preserve a horizontal cell crossed before the next axis");
        for (float angle = -180F; angle <= 180F; angle += 15F) {
            for (double x : new double[]{-1.99D, -0.01D, 0D, 0.5D, 0.99D}) {
                for (double z : new double[]{-0.99D, 0D, 0.5D, 0.99D}) {
                    int[][] path = ScaffoldPlacementState.expandPath(x, z, angle, 4);
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (int i = 0; i < path.length; ++i) {
                        int[] cell = path[i];
                        check(seen.add(cell[0] + ":" + cell[1]), "expanded cells are unique");
                        boolean connected = i == 0;
                        for (int previous = 0; previous < i; ++previous) {
                            connected |= Math.abs(path[previous][0] - cell[0]) + Math.abs(path[previous][1] - cell[1]) == 1;
                        }
                        check(connected, "every expanded cell has a preceding horizontal support, for yaw " + angle);
                    }
                    double radians = Math.toRadians(angle);
                    int endX = (int) Math.floor(x - Math.sin(radians) * 4D);
                    int endZ = (int) Math.floor(z + Math.cos(radians) * 4D);
                    // Cardinal angles are snapped at numerical zero rather than leaking across a block boundary.
                    if (Math.abs(Math.sin(radians)) < 1.0E-10D) endX = (int) Math.floor(x);
                    if (Math.abs(Math.cos(radians)) < 1.0E-10D) endZ = (int) Math.floor(z);
                    check(contains(path, endX, endZ), "expansion reaches the actual world-space endpoint");
                }
            }
        }
        int[][] forwardPath = ScaffoldPlacementState.expandPath(0.5D, 0.5D, 0F, 4);
        check(forwardPath.length == 5 && contains(forwardPath, 0, 4), "standing still expands four blocks along camera forward");
        int[][] strafePath = ScaffoldPlacementState.expandPath(0.5D, 0.5D, 1D, 0D, 3);
        check(contains(strafePath, 3, 0) && !contains(strafePath, 0, 3),
                "Expand follows the actual movement vector when it differs from camera yaw");
        check(ScaffoldPlacementState.expandPath(-0.01D, -0.01D, Float.NaN, 4).length == 1,
                "invalid yaw cannot create an unbounded expansion search");
        System.out.println("ScaffoldPlacementStateCheck: all checks passed");
    }

    private static boolean contains(int[][] cells, int x, int z) {
        for (int[] cell : cells) if (cell[0] == x && cell[1] == z) return true;
        return false;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

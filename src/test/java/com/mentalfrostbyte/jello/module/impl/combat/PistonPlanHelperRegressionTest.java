package com.mentalfrostbyte.jello.module.impl.combat;

import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;

/** Standalone regression checks for piston orientation and close-range vertical dominance. */
public final class PistonPlanHelperRegressionTest {
    private PistonPlanHelperRegressionTest() {
    }

    public static void main(String[] args) {
        testPositionRelativeFacing();
        testNearVerticalDominance();
        testYawSelection();
        System.out.println("PistonPlanHelperRegressionTest: PASS");
    }

    private static void testPositionRelativeFacing() {
        BlockPos piston = new BlockPos(0, 64, 0);
        check(PistonPlanHelper.pistonFacingFromEntity(piston, 5.5D, 65.1D, 0.5D) == Direction.WEST,
                "placer east of piston makes native facing point west");
        check(PistonPlanHelper.pistonFacingFromEntity(piston, -4.5D, 65.1D, 0.5D) == Direction.EAST,
                "placer west of piston makes native facing point east");
        check(PistonPlanHelper.pistonFacingFromEntity(piston, 0.5D, 65.1D, 5.5D) == Direction.NORTH,
                "placer south of piston makes native facing point north");
        check(PistonPlanHelper.pistonFacingFromEntity(piston, 0.5D, 65.1D, -4.5D) == Direction.SOUTH,
                "placer north of piston makes native facing point south");
    }

    private static void testNearVerticalDominance() {
        BlockPos piston = new BlockPos(0, 64, 0);
        Direction facing = PistonPlanHelper.pistonFacingFromEntity(piston, 0.7D, 65.0D, 0.5D);
        check(facing == Direction.DOWN,
                "nearby elevated placer selects vertical native facing despite a nominal horizontal aim");
        check(facing.getAxis().isVertical(), "vertical result must reject a horizontal piston plan");
    }

    private static void testYawSelection() {
        for (Direction facing : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            float yaw = PistonPlanHelper.yawForLook(facing.getOpposite());
            check(PistonPlanHelper.pistonFacingFromRotation(yaw, 0.0F) == facing,
                    "rotation helper compensates for the piston block's opposite-look rule: " + facing);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

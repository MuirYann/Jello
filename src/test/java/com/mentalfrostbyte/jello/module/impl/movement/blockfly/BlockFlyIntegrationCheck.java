package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.CorrectMovement;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.tracker.PacketOrderTracker;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.MovementInput;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.border.WorldBorder;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/** Production target/motion boundaries and config migration, without a window, world tick or socket. */
public final class BlockFlyIntegrationCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(), "block data initializes before block constants");
        Fixture fixture = new Fixture();
        configIsFlatAndMigratesAliases(fixture);
        submittedMovementControlsPlacement(fixture);
        targetsAreRecheckedAfterMovement(fixture);
        normalDoesNotFillNearbyCells(fixture);
        normalStraightPathsStayOneColumn(fixture);
        rotationModesTakeEffectImmediately(fixture);
        idleRotationHoldsOnlySubmittedLook(fixture);
        expandUsesHorizontalFacesAndUnderfootFallback(fixture);
        everyTechniqueRequiresTheActualRay(fixture);
        rotationsFollowSubmittedMovement(fixture);
        movementUsesOneRotationSnapshot(fixture);
        worldChangesDiscardPendingPlacement(fixture);
        rotationLifecycleClearsBeforeMovement(fixture);
        lifecycleAndMovementFeatures(fixture);
        System.out.println("BlockFlyIntegrationCheck: " + checks + " checks passed");
    }

    private static void configIsFlatAndMigratesAliases(Fixture fixture) {
        check(BlockFly.class.getSuperclass() == Module.class, "BlockFly must be a direct module");
        for (String alias : new String[]{"Scaffold", "LiquidBounce", "BlockFly"}) {
            BlockFly module = new BlockFly();
            JsonObject config = config();
            JsonObject groups = new JsonObject();
            JsonArray nested = new JsonArray();
            nested.add(option("Technique", "Expand"));
            nested.add(option("Prediction", 2F));
            groups.add(alias, nested);
            config.add("sub-options", groups);
            config.getAsJsonArray("options").add(option("Type", alias));
            config.getAsJsonArray("options").add(option("Prediction", 3F));
            String original = config.toString();
            module.initialize(config);
            check("Expand".equals(module.getStringSettingValueByName("Technique")), alias + " settings migrate to the body");
            check(module.getNumberValueBySettingName("Prediction") == 3F, "explicit flat settings win over old nested values");
            check(config.toString().equals(original), "loading a profile does not rewrite its source tree");
            check(!module.getSettingMap().containsKey("Type"), "no legacy strategy selector is registered");
            check("BlockFly".equals(module.getName()) && "BlockFly".equals(module.getFormattedName()), "module identity remains BlockFly");
            JsonObject saved = module.buildUpModuleData(new JsonObject());
            check(!saved.has("sub-options"), "saved profiles contain no nested module data");
            check(saved.getAsJsonArray("options").size() == module.getSettingMap().size(), "all settings serialize exactly once");
            BlockFly loaded = new BlockFly();
            loaded.initialize(saved);
            check(loaded.buildUpModuleData(new JsonObject()).equals(saved), "flat save/load is stable");
        }
        BlockFly module = new BlockFly();
        JsonObject invalid = config();
        invalid.getAsJsonArray("options").add(option("Expand Length", 10000F));
        invalid.getAsJsonArray("options").add(option("Delay Min", -1F));
        invalid.getAsJsonArray("options").add(option("Tower Mode", "NCP"));
        module.initialize(invalid);
        check(module.getNumberValueBySettingName("Expand Length")
                        == ((NumberSetting<?>) module.getSettingMap().get("Expand Length")).getMax(),
                "loaded search lengths are bounded by the declared maximum");
        check(module.getNumberValueBySettingName("Delay Min") == 0F, "loaded negative delays are bounded");
        check("None".equals(module.getStringSettingValueByName("Tower Mode")), "removed tower hacks fall back to the default");
        fixture.start(false);
    }

    private static JsonObject config() {
        JsonObject object = new JsonObject();
        object.addProperty("enabled", false);
        object.addProperty("allowed", true);
        object.add("options", new JsonArray());
        return object;
    }

    private static JsonObject option(String name, String value) {
        JsonObject object = new JsonObject();
        object.addProperty("name", name);
        object.addProperty("value", value);
        return object;
    }

    private static JsonObject option(String name, float value) {
        JsonObject object = new JsonObject();
        object.addProperty("name", name);
        object.addProperty("value", value);
        return object;
    }

    private static void submittedMovementControlsPlacement(Fixture fixture) throws Exception {
        fixture.start(false);
        EventMotion motion = fixture.pre();
        check(fixture.hasPending(), "normal placement finds a ray-traceable support face");
        fixture.post(motion);
        check(fixture.module.placements == 0, "motion POST without an accepted movement cannot place");

        fixture.start(false);
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionPacket(0.5D, 64D, 0.5D, true));
        fixture.post(motion);
        check(fixture.module.placements == 0, "position-only movement without a rotation baseline cannot place");

        fixture.start(false);
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), 0F, true));
        fixture.post(motion);
        check(fixture.module.placements == 0, "a submitted look which misses the support cannot place");

        fixture.start(false);
        motion = fixture.pre();
        fixture.minecraft.player.lastReportedPosX = 100D;
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.post(motion);
        check(fixture.module.placements == 1, "accepted submitted position/rotation, not lastReported fields, authorize placement");
        fixture.module.onMotion(motion);
        check(fixture.module.placements == 1, "a pending target is consumed only once");
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.post(motion);
        check(fixture.module.placements == 1, "zero delay still prevents duplicate placements in the same tick");
    }

    private static void targetsAreRecheckedAfterMovement(Fixture fixture) throws Exception {
        for (int mutation = 0; mutation < 4; ++mutation) {
            fixture.start(false);
            EventMotion motion = fixture.pre();
            check(fixture.hasPending(), "test starts with a prepared placement");
            fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
            switch (mutation) {
                case 0 -> fixture.world.blocks.clear();
                case 1 -> fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
                case 2 -> fixture.module.usable = false;
                case 3 -> fixture.minecraft.player.ticksExisted++;
            }
            fixture.post(motion);
            check(fixture.module.placements == 0, "support, destination, context and tick are rechecked before use: " + mutation);
        }
        fixture.start(false);
        EventMotion motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(100D, 64D, 100D, motion.getYaw(), motion.getPitch(), true));
        fixture.post(motion);
        check(fixture.module.placements == 0, "post validation uses the submitted eye position and reach");
    }

    private static void normalDoesNotFillNearbyCells(Fixture fixture) throws Exception {
        for (String mode : new String[]{"Stabilized", "Center", "Nearest Rotation"}) {
            fixture.start(false);
            fixture.module.setSetting("Rotation Mode", mode);
            fixture.minecraft.player.setOnGround(true);
            for (int x = -1; x <= 1; ++x) {
                for (int z = -1; z <= 1; ++z) {
                    fixture.world.blocks.put(new BlockPos(x, 62, z), Blocks.STONE.getDefaultState());
                }
            }
            fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
            for (int tick = 0; tick < 3; ++tick) {
                fixture.minecraft.player.ticksExisted++;
                fixture.module.onUpdate(new EventUpdate());
                EventMotion motion = fixture.pre();
                check(!fixture.hasPending(), "standing on a completed block must not fill neighboring lower supports in " + mode);
                fixture.submit(new CPlayerPacket.PositionRotationPacket(motion.getX(), motion.getY(), motion.getZ(),
                        motion.getYaw(), motion.getPitch(), true));
                fixture.post(motion);
            }
            check(fixture.module.placements == 0, "stationary Normal creates no additional blocks in " + mode);
        }

        fixture.start(false);
        fixture.module.getSettingMap().get("Prediction").setCurrentValue(0F);
        fixture.module.getSettingMap().get("Expand Length").setCurrentValue(6F);
        fixture.minecraft.gameSettings.keyBindForward.setPressed(true);
        fixture.minecraft.player.setMotion(0D, 0D, 0.6D);
        fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
        fixture.world.blocks.put(new BlockPos(0, 62, 1), Blocks.STONE.getDefaultState());
        fixture.pre(0.5D, 64D, 0.6D);
        check(!fixture.hasPending(), "Normal with Prediction=0 does not extend ahead because of movement input, motion or Expand Length");
        fixture.module.getSettingMap().get("Prediction").setCurrentValue(1F);
        EventMotion predicted = fixture.pre(0.5D, 64D, 0.6D);
        check(fixture.hasPending(), "real motion prediction can prepare the next covered cell in Normal");
        BlockRayTraceResult ray = fixture.ray(predicted);
        check(ray.getPos().offset(ray.getFace()).equals(new BlockPos(0, 63, 1)),
                "Normal prediction reaches the actual forward support rather than an unrelated neighbor");

        for (int sign : new int[]{1, -1}) {
            fixture.start(false);
            fixture.world.blocks.clear();
            fixture.world.blocks.put(sign > 0 ? new BlockPos(2, 63, 0) : new BlockPos(-3, 63, -1),
                    Blocks.STONE.getDefaultState());
            fixture.minecraft.player.setMotion(sign * 0.8D, 0D, sign * 0.8D);
            fixture.pre(sign * 0.1D, 64D, sign * 0.9D);
            check(!fixture.hasPending(),
                    "diagonal prediction excludes a connector touched only by the path's enclosing rectangle: " + sign);
        }
    }

    private static void normalStraightPathsStayOneColumn(Fixture fixture) throws Exception {
        for (boolean alongX : new boolean[]{false, true}) {
            for (int direction : new int[]{-1, 1}) {
                for (double lane : new double[]{0.5D, -0.5D, 0.01D, -0.01D, 0D}) {
                    fixture.start(false);
                    String context = "Normal " + (alongX ? "X" : "Z") + " direction=" + direction + " lane=" + lane;
                    int laneCell = net.minecraft.util.math.MathHelper.floor(lane);
                    fixture.world.blocks.clear();
                    // A lower platform makes all side cells ray-traceable, exposing accidental ring filling.
                    for (int travel = -8; travel <= 8; ++travel) {
                        for (int across = laneCell - 2; across <= laneCell + 2; ++across) {
                            fixture.world.blocks.put(new BlockPos(alongX ? travel : across, 62, alongX ? across : travel),
                                    Blocks.STONE.getDefaultState());
                        }
                    }
                    fixture.world.blocks.put(new BlockPos(alongX ? 0 : laneCell, 63, alongX ? laneCell : 0),
                            Blocks.STONE.getDefaultState());
                    fixture.minecraft.player.setMotion(alongX ? direction * 0.5D : 0D, 0D, alongX ? 0D : direction * 0.5D);
                    double start = direction > 0 ? 0.55D : 0.45D;
                    for (int sample = 0; sample <= 8; ++sample) {
                        double travel = start + direction * sample * 0.5D;
                        double x = alongX ? travel : lane;
                        double z = alongX ? lane : travel;
                        for (int dwell = 0; dwell < 3; ++dwell) {
                            fixture.minecraft.player.ticksExisted++;
                            fixture.module.onUpdate(new EventUpdate());
                            int before = fixture.module.placements;
                            EventMotion motion = fixture.pre(x, 64D, z);
                            fixture.submit(new CPlayerPacket.PositionRotationPacket(x, 64D, z,
                                    motion.getYaw(), motion.getPitch(), true));
                            fixture.post(motion);
                            if (fixture.module.placements != before) {
                                check(fixture.module.placements == before + 1, context + " places at most once per tick");
                                BlockPos placed = fixture.module.lastHit.getPos().offset(fixture.module.lastHit.getFace());
                                check(placed.getY() == 63 && (alongX ? placed.getZ() : placed.getX()) == laneCell,
                                        context + " stays in one column at the bridge height: " + placed);
                                int actual = net.minecraft.util.math.MathHelper.floor(travel);
                                int predicted = net.minecraft.util.math.MathHelper.floor(travel + direction * 0.5D);
                                int placedTravel = alongX ? placed.getX() : placed.getZ();
                                check(placedTravel >= Math.min(actual, predicted) && placedTravel <= Math.max(actual, predicted),
                                        context + " only fills the actual or motion-predicted cell: " + placed);
                                check(fixture.world.getBlockState(placed).getMaterial().isReplaceable(),
                                        context + " completes a new cell rather than clicking an already placed block");
                                // Realize only this scenario's recorded placement; other checks keep the original recorder semantics.
                                fixture.world.blocks.put(placed, Blocks.STONE.getDefaultState());
                            }
                        }
                        check(fixture.world.getBlockState(new BlockPos(x, 63D, z)).getBlock() == Blocks.STONE,
                                context + " completes the required underfoot cell at sample " + sample);
                    }
                    check(fixture.module.placements >= 4, context + " actually builds a continuous path across several cells");
                }
            }
        }
    }

    private static void rotationModesTakeEffectImmediately(Fixture fixture) throws Exception {
        for (float acceptedPitch : new float[]{85F, 0F}) {
            fixture.start(false);
            float acceptedYaw = 45F;
            fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, acceptedYaw, acceptedPitch, true));
            fixture.module.setSetting("Rotation Mode", "Center");
            EventMotion center = fixture.pre();
            check(fixture.hasPending(), "Center can prepare the underfoot support from the submitted look");
            BlockRayTraceResult centerRay = fixture.ray(center);
            check(centerRay.getPos().equals(new BlockPos(0, 62, 0)) && centerRay.getFace() == Direction.UP
                            && centerRay.getHitVec().squareDistanceTo(new Vector3d(0.5D, 63D, 0.5D)) < 0.0001D,
                    "Center re-aims at the face center even when the submitted look already hits elsewhere");

            fixture.module.setSetting("Rotation Mode", "Stabilized");
            check(!fixture.hasPending(), "switching to Stabilized immediately discards the Center plan");
            EventMotion stabilized = fixture.pre();
            check(fixture.hasPending() && stabilized.getYaw() == acceptedYaw,
                    "Stabilized preserves a usable submitted yaw instead of turning toward the center");
            BlockRayTraceResult stableRay = fixture.ray(stabilized);
            check(stableRay.getPos().equals(new BlockPos(0, 62, 0)) && stableRay.getFace() == Direction.UP,
                    "Stabilized's held yaw still reaches the actual support face");
            if (acceptedPitch == 85F) {
                check(stabilized.getPitch() == acceptedPitch, "Stabilized retains the complete accepted non-sample ray when it is valid");
            } else {
                check(stabilized.getPitch() > 60F, "Stabilized can retain yaw while adjusting only pitch to reach the support");
            }
            check(turn(center.getYaw(), center.getPitch(), stabilized.getYaw(), stabilized.getPitch()) > 30D,
                    "Center and Stabilized take effect immediately within the same submitted movement snapshot");

            fixture.module.setSetting("Rotation Mode", "Nearest Rotation");
            check(!fixture.hasPending(), "switching to Nearest Rotation immediately discards the retained plan");
            EventMotion nearest = fixture.pre();
            check(fixture.hasPending() && fixture.ray(nearest).getPos().equals(new BlockPos(0, 62, 0)),
                    "Nearest Rotation selects a real support-face sample");
            check(turn(acceptedYaw, acceptedPitch, nearest.getYaw(), nearest.getPitch())
                            < turn(acceptedYaw, acceptedPitch, center.getYaw(), center.getPitch()),
                    "Nearest Rotation selects a smaller turn than the center in this geometry");
            if (acceptedPitch == 85F) {
                check(turn(stabilized.getYaw(), stabilized.getPitch(), nearest.getYaw(), nearest.getPitch()) > 1D,
                        "Nearest Rotation reselects a sample instead of short-circuiting on Stabilized's valid non-sample ray");
            }

            fixture.module.setSetting("Rotation Mode", "Center");
            check(!fixture.hasPending(), "switching back to Center immediately discards the sampled plan");
            EventMotion centeredAgain = fixture.pre();
            check(fixture.hasPending() && centeredAgain.getYaw() == center.getYaw() && centeredAgain.getPitch() == center.getPitch(),
                    "switching back to Center re-aims immediately without a new tick or accepted packet");
        }
    }

    private static void idleRotationHoldsOnlySubmittedLook(Fixture fixture) throws Exception {
        fixture.start(false);
        fixture.module.setSetting("Rotation Mode", "Center");
        EventMotion first = fixture.pre();
        check(fixture.hasPending(), "idle rotation scenario begins with a real underfoot placement");
        fixture.submit(new CPlayerPacket.PositionRotationPacket(first.getX(), first.getY(), first.getZ(),
                first.getYaw(), first.getPitch(), true));
        fixture.post(first);
        check(fixture.module.placements == 1, "idle rotation scenario completes its first placement");
        BlockPos placed = fixture.module.lastHit.getPos().offset(fixture.module.lastHit.getFace());
        fixture.world.blocks.put(placed, Blocks.STONE.getDefaultState());
        for (int tick = 0; tick < 3; ++tick) {
            fixture.minecraft.player.ticksExisted++;
            fixture.module.onUpdate(new EventUpdate());
            EventMotion idle = new EventMotion(0.5D, 64D, 0.5D, 120F + tick * 10F, -20F, true);
            fixture.module.onMotion(idle);
            check(!fixture.hasPending(), "completed Normal support leaves no pending side placement while idle");
            check(idle.getYaw() == first.getYaw() && idle.getPitch() == first.getPitch()
                            && RotationCore.currentYaw == first.getYaw() && RotationCore.currentPitch == first.getPitch(),
                    "an active target gap keeps the committed scaffold look instead of snapping back to the camera");
            fixture.submit(new CPlayerPacket.PositionRotationPacket(idle.getX(), idle.getY(), idle.getZ(),
                    idle.getYaw(), idle.getPitch(), true));
            fixture.post(idle);
        }
        check(fixture.module.placements == 1, "holding the committed look during a target gap does not place additional blocks");

        fixture.module.getSettingMap().get("Rotation Speed").setCurrentValue(5F);
        fixture.module.getSettingMap().get("Prediction").setCurrentValue(0F);
        fixture.minecraft.player.ticksExisted++;
        fixture.module.onUpdate(new EventUpdate());
        EventMotion next = fixture.pre(0.5D, 64D, 1.1D);
        double change = turn(first.getYaw(), first.getPitch(), next.getYaw(), next.getPitch());
        check(change > 0D && change <= 5.0001D,
                "a new target after an idle gap limits its turn from the last accepted look");
        EventMotion retry = fixture.pre(0.5D, 64D, 1.1D);
        check(next.getYaw() == retry.getYaw() && next.getPitch() == retry.getPitch(),
                "a new target cannot accumulate a second turn before its requested look is submitted");

        fixture.start(false);
        fixture.pre();
        fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
        EventMotion unsent = new EventMotion(0.5D, 64D, 0.5D, 60F, 5F, true);
        fixture.module.onMotion(unsent);
        check(!fixture.hasPending() && unsent.getYaw() == 60F && unsent.getPitch() == 5F
                        && !Float.isFinite((float) get(BlockFly.class, fixture.module, "yaw")),
                "a disappearing target cannot retain a requested look which was never submitted");
    }

    private static void expandUsesHorizontalFacesAndUnderfootFallback(Fixture fixture) throws Exception {
        for (String mode : new String[]{"Stabilized", "Center", "Nearest Rotation"}) {
            for (Direction face : Direction.Plane.HORIZONTAL) {
                fixture.start(true);
                fixture.module.setSetting("Rotation Mode", mode);
                fixture.world.blocks.clear();
                BlockPos placed = new BlockPos(0, 63, 0);
                BlockPos support = placed.offset(face.getOpposite());
                fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());
                EventMotion motion = fixture.pre();
                if (!fixture.hasPending()) {
                    // Looking backward and down can exceed the combined 180-degree tick budget.
                    fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
                    fixture.minecraft.player.ticksExisted++;
                    fixture.module.onUpdate(new EventUpdate());
                    motion = fixture.pre();
                }
                check(fixture.hasPending(), "Expand aims at the actual support face in " + mode + ": " + face);
                BlockRayTraceResult ray = fixture.ray(motion);
                check(ray.getPos().equals(support) && ray.getFace() == face,
                        "requested rotation reaches the intended support and face, not the empty destination center");
                fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
                fixture.post(motion);
                check(fixture.module.placements == 1 && fixture.module.lastHit.getPos().equals(ray.getPos())
                                && fixture.module.lastHit.getFace() == ray.getFace()
                                && fixture.module.lastHit.getHitVec().squareDistanceTo(ray.getHitVec()) < 1.0E-10D,
                        "placement uses exactly the ray of the submitted rotation");
            }
        }

        fixture.start(true);
        fixture.module.getSettingMap().get("Expand Length").setCurrentValue(1F);
        fixture.minecraft.player.rotationYaw = 45F;
        fixture.world.blocks.clear();
        fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
        fixture.world.blocks.put(new BlockPos(-1, 62, 0), Blocks.STONE.getDefaultState());
        EventMotion diagonal = fixture.pre();
        check(fixture.hasPending(), "one-block diagonal Expand finds a horizontal side cell before the diagonal");
        check(fixture.ray(diagonal).getPos().up().equals(new BlockPos(-1, 63, 0)),
                "diagonal Expand preserves the requested bridge height");

        fixture.start(true);
        fixture.world.blocks.clear();
        fixture.world.blocks.put(new BlockPos(-1, 62, -1), Blocks.STONE.getDefaultState());
        fixture.minecraft.player.setMotion(0.8D, 0D, 0.8D);
        EventMotion fallback = fixture.pre(-0.01D, 64D, -0.01D);
        check(fixture.hasPending(), "prediction ahead cannot skip the actual underfoot block at negative coordinates");
        BlockRayTraceResult underfoot = fixture.ray(fallback);
        check(underfoot.getPos().offset(underfoot.getFace()).equals(new BlockPos(-1, 63, -1)),
                "underfoot fallback floors actual coordinates before applying prediction");

        fixture.start(true);
        fixture.world.blocks.clear();
        fixture.world.blocks.put(new BlockPos(-1, 62, 0), Blocks.STONE.getDefaultState());
        EventMotion nearby = fixture.pre();
        check(fixture.hasPending() && fixture.ray(nearby).getPos().up().equals(new BlockPos(-1, 63, 0)),
                "Expand falls back to a reachable neighboring support when its forward corridor is empty");

        fixture.start(true);
        fixture.world.blocks.clear();
        fixture.module.getSettingMap().get("Expand Length").setCurrentValue(2F);
        fixture.minecraft.gameSettings.keyBindLeft.setPressed(true);
        // Camera yaw remains forward (+Z), while the actual input moves right (+X).
        fixture.world.blocks.put(new BlockPos(2, 62, 0), Blocks.STONE.getDefaultState());
        EventMotion strafeExpand = fixture.pre();
        check(fixture.hasPending() && fixture.ray(strafeExpand).getPos().equals(new BlockPos(2, 62, 0))
                        && fixture.ray(strafeExpand).getFace() == Direction.UP,
                "Expand follows a lateral movement corridor instead of extending along camera yaw");

        fixture.start(true);
        fixture.world.blocks.clear();
        fixture.world.blocks.put(new BlockPos(0, 61, 0), Blocks.STONE.getDefaultState());
        fixture.pre();
        check(!fixture.hasPending(), "horizontal Expand must not drop a layer while looking for a fallback");
    }

    private static void everyTechniqueRequiresTheActualRay(Fixture fixture) throws Exception {
        for (int technique = 0; technique < 3; ++technique) {
            fixture.start(technique == 1);
            if (technique == 2) {
                ((BooleanSetting) fixture.module.getSettingMap().get("Down")).setCurrentValue(true);
                fixture.minecraft.gameSettings.keyBindSneak.setPressed(true);
                fixture.world.blocks.clear();
                fixture.world.blocks.put(new BlockPos(0, 61, 0), Blocks.STONE.getDefaultState());
            }
            fixture.world.forceMiss = true;
            fixture.pre();
            check(!fixture.hasPending(), "Normal/Expand/Down cannot fabricate a planned hit after a ray miss: " + technique);
            fixture.world.forceMiss = false;
            EventMotion motion = fixture.pre();
            check(fixture.hasPending(), "each technique can prepare a genuinely visible support: " + technique);
            fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), 0F, true));
            fixture.post(motion);
            check(fixture.module.placements == 0, "submitted rotation which misses rejects every technique: " + technique);
        }

        fixture.start(true);
        EventMotion motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.world.forceMiss = true;
        fixture.post(motion);
        check(fixture.module.placements == 0, "a ray miss after PRE invalidates Expand in POST");

        fixture.start(true);
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.world.blocks.put(new BlockPos(0, 64, 0), Blocks.STONE.getDefaultState());
        fixture.post(motion);
        check(fixture.module.placements == 0, "a real voxel obstruction after PRE cannot be bypassed by Expand");

        fixture.start(true);
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(100D, 64D, 100D, motion.getYaw(), motion.getPitch(), true));
        fixture.post(motion);
        check(fixture.module.placements == 0, "Expand cannot bypass reach after submitted movement");
    }

    private static void rotationsFollowSubmittedMovement(Fixture fixture) throws Exception {
        fixture.start(true);
        fixture.module.getSettingMap().get("Rotation Speed").setCurrentValue(5F);
        EventMotion first = fixture.pre();
        check(!fixture.hasPending(), "limited rotation cannot place before it actually reaches the target face");
        EventMotion retry = fixture.pre();
        check(first.getYaw() == retry.getYaw() && first.getPitch() == retry.getPitch(),
                "cancelled movement requests cannot accumulate unsent turns");
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, first.getYaw(), first.getPitch(), true));
        fixture.minecraft.player.ticksExisted++;
        fixture.module.onUpdate(new EventUpdate());
        EventMotion next = fixture.pre();
        check(turn(first.getYaw(), first.getPitch(), next.getYaw(), next.getPitch()) <= 5.0001D
                        && next.getPitch() > first.getPitch(),
                "accepted movement advances the next limited rotation from the submitted baseline");

        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, 120F, 0F, true));
        set(BlockFly.class, fixture.module, "yaw", -120F);
        set(BlockFly.class, fixture.module, "pitch", 80F);
        fixture.minecraft.player.ticksExisted++;
        EventMotion replaced = fixture.pre();
        check(turn(120F, 0F, replaced.getYaw(), replaced.getPitch()) <= 5.0001D,
                "external accepted rotations replace the local request for speed limits and mouse-step alignment");

        fixture.start(true);
        fixture.module.getSettingMap().get("Min Dist").setCurrentValue(0.25F);
        fixture.world.blocks.clear();
        fixture.world.blocks.put(new BlockPos(1, 63, 0), Blocks.STONE.getDefaultState());
        fixture.pre(0.9D, 64D, 0.5D);
        check(!fixture.hasPending(), "horizontal support hits still enforce Min Dist");

        fixture.start(true);
        set(BlockFly.class, fixture.module, "yaw", 999F);
        set(BlockFly.class, fixture.module, "pitch", 70F);
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, 999F, 70F, true));
        fixture.module.onUpdate(new EventUpdate());
        check(RotationCore.currentYaw == 999F && (boolean) get(BlockFly.class, fixture.module, "correctingMovement"),
                "a legitimate accumulated yaw of 999 degrees cannot be mistaken for missing rotation");
    }

    private static double turn(float fromYaw, float fromPitch, float toYaw, float toPitch) {
        return Math.hypot(net.minecraft.util.math.MathHelper.wrapDegrees(toYaw - fromYaw), toPitch - fromPitch);
    }

    private static void movementUsesOneRotationSnapshot(Fixture fixture) throws Exception {
        for (boolean global : new boolean[]{false, true}) {
            fixture.start(false);
            set(BlockFly.class, fixture.module, "yaw", 120F);
            set(BlockFly.class, fixture.module, "pitch", 10F);
            fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, 90F, 70F, true));
            fixture.module.onUpdate(new EventUpdate());
            check(RotationCore.currentYaw == 90F, "movement correction republishes the submitted rotation before input");
            CorrectMovement fix = new CorrectMovement();
            fix.enabled = global;
            Client.getInstance().moduleManager.getModuleMap().put(CorrectMovement.class, fix);
            EventMoveInput input = new EventMoveInput(1F, 0F, false, false, 0.3F);
            if (global) fix.onInput(input);
            fixture.module.onInput(input);
            // Motion PRE may select another look; physics must continue using its captured input yaw.
            fixture.pre();
            EventMoveFlying flying = new EventMoveFlying(0F, 0F, 1F, 0.1F);
            if (global) fix.onStrafe(flying);
            fixture.module.onFlying(flying);
            check(flying.yaw == 90F, "input and flying agree even after another look is selected");
            double direction = MovementUtil.direction(flying.yaw, input.forward, input.strafe);
            check(Math.abs(Math.sin(direction)) < 0.001D && Math.cos(direction) > 0.99D,
                    "movement correction preserves the camera-forward world direction exactly once");
        }
    }

    private static void worldChangesDiscardPendingPlacement(Fixture fixture) throws Exception {
        fixture.start(false);
        EventMotion motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.module.onWorld(new EventLoadWorld());
        fixture.post(motion);
        check(fixture.module.placements == 0 && !fixture.hasPending(), "world events clear prepared placement and cooldown state");
        fixture.start(false);
        motion = fixture.pre();
        fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
        fixture.minecraft.world = null;
        fixture.post(motion);
        check(fixture.module.placements == 0, "disconnect cannot place a target from the old world");
    }

    private static void rotationLifecycleClearsBeforeMovement(Fixture fixture) throws Exception {
        for (int mutation = 0; mutation < 6; ++mutation) {
            fixture.start(true);
            EventMotion motion = fixture.pre();
            fixture.submit(new CPlayerPacket.PositionRotationPacket(0.5D, 64D, 0.5D, motion.getYaw(), motion.getPitch(), true));
            fixture.module.onUpdate(new EventUpdate());
            check(fixture.hasPending(), "lifecycle test starts with an accepted rotation and prepared target");
            switch (mutation) {
                case 0 -> {
                    fixture.minecraft.currentScreen = (net.minecraft.client.gui.screen.inventory.InventoryScreen)
                            unsafe().allocateInstance(net.minecraft.client.gui.screen.inventory.InventoryScreen.class);
                    fixture.module.onInput(new EventMoveInput(1F, 0F, false, false, 0.3F));
                }
                case 1 -> {
                    fixture.module.blocksAvailable = false;
                    fixture.module.onFlying(new EventMoveFlying(0F, 0F, 1F, 0.1F));
                }
                case 2 -> {
                    fixture.minecraft.world = (ClientWorld) unsafe().allocateInstance(ClientWorld.class);
                    fixture.module.onJump(new com.mentalfrostbyte.jello.event.impl.player.movement.EventJump(Vector3d.ZERO, 0F));
                }
                case 3 -> fixture.module.onDisable();
                case 4 -> fixture.module.onWorld(new EventLoadWorld());
                case 5 -> {
                    fixture.tracker.resetSubmittedMovement(fixture.network);
                    fixture.module.onUpdate(new EventUpdate());
                }
            }
            check(!fixture.hasPending() && (int) get(BlockFly.class, fixture.module, "preparedTick") == -1
                            && (long) get(BlockFly.class, fixture.module, "preparedGeneration") == -1L,
                    "lifecycle cleanup discards target and movement-generation evidence: " + mutation);
            check(!(boolean) get(BlockFly.class, fixture.module, "correctingMovement")
                            && (float) get(BlockFly.class, fixture.module, "movementYaw") == 0F
                            && (float) get(BlockFly.class, fixture.module, "pitch") == 0F,
                    "lifecycle cleanup discards the previous movement/rotation snapshot: " + mutation);
            fixture.post(motion);
            check(fixture.module.placements == 0, "a cleared lifecycle cannot place the previous target: " + mutation);
        }
        fixture.start(true);
        fixture.pre();
        RotationCore.currentYaw = 33F;
        RotationCore.currentPitch = 44F;
        fixture.module.onDisable();
        check(RotationCore.currentYaw == 33F && RotationCore.currentPitch == 44F,
                "clearing scaffold rotation preserves a newer rotation owned by another module");
    }

    private static void lifecycleAndMovementFeatures(Fixture fixture) throws Exception {
        fixture.start(false);
        set(BlockFly.class, fixture.module, "activeSpoofMode", "Spoof");
        set(BlockFly.class, fixture.module, "pendingRestoreHotbarSlot", 0);
        fixture.module.lastSpoofedSlot = fixture.module.serverSideHotbarSlot = 8;
        int before = fixture.network.changes;
        fixture.minecraft.world = (ClientWorld) unsafe().allocateInstance(ClientWorld.class);
        fixture.module.onWorld(new EventLoadWorld());
        check(fixture.network.changes == before + 1, "same-player/connection world changes restore the old silent slot");
        check(fixture.module.serverSideHotbarSlot == -1, "world changes leave the server slot unknown");
        before = fixture.network.changes;
        check(fixture.module.sendHeldItemChange(0) && fixture.network.changes == before + 1,
                "the first selection after a world change cannot be falsely deduplicated");

        fixture.start(false);
        net.minecraft.util.Timer timer = new net.minecraft.util.Timer(20F, 1L);
        set(Minecraft.class, fixture.minecraft, "timer", timer);
        timer.timerSpeed = 1.25F;
        fixture.module.getSettingMap().get("Timer").setCurrentValue(1.8F);
        fixture.module.onUpdate(new EventUpdate());
        check(timer.timerSpeed == 1.8F, "active scaffold applies its configured timer");
        fixture.minecraft.currentScreen = (net.minecraft.client.gui.screen.inventory.InventoryScreen)
                unsafe().allocateInstance(net.minecraft.client.gui.screen.inventory.InventoryScreen.class);
        fixture.module.onUpdate(new EventUpdate());
        check(timer.timerSpeed == 1.25F, "opening inventory restores the previous timer");
        fixture.minecraft.currentScreen = null;
        fixture.module.onUpdate(new EventUpdate());
        timer.timerSpeed = 2.2F;
        fixture.module.onDisable();
        check(timer.timerSpeed == 2.2F, "disable preserves a timer value changed by another owner");
        fixture.module.getSettingMap().get("Timer").setCurrentValue(1F);

        fixture.start(false);
        fixture.minecraft.player.setOnGround(true);
        com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk walk =
                new com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk(false);
        fixture.module.onSafeWalk(walk);
        check(walk.getSituation() == com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk.Situation.SAFE, "safe walk engages on the ground");
        ((BooleanSetting) fixture.module.getSettingMap().get("Down")).setCurrentValue(true);
        fixture.minecraft.gameSettings.keyBindSneak.setPressed(true);
        fixture.module.onSafeWalk(walk);
        EventMoveInput input = new EventMoveInput(1F, 0F, false, true, 0.3F);
        fixture.module.onInput(input);
        check(walk.getSituation() == com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk.Situation.PLAYER && !input.sneaking, "down releases safe walk and sneak when a lower support is present");
        fixture.minecraft.gameSettings.keyBindSneak.setPressed(false);
        ((BooleanSetting) fixture.module.getSettingMap().get("Down")).setCurrentValue(false);

        fixture.start(false);
        fixture.module.setSetting("Tower Mode", "Pulldown");
        fixture.minecraft.gameSettings.keyBindJump.setPressed(true);
        fixture.minecraft.player.setOnGround(false);
        fixture.world.supported = true;
        fixture.module.onJump(new com.mentalfrostbyte.jello.event.impl.player.movement.EventJump(new Vector3d(0D, 0.42D, 0D), 0F));
        com.mentalfrostbyte.jello.event.impl.player.movement.EventMove move =
                new com.mentalfrostbyte.jello.event.impl.player.movement.EventMove(new Vector3d(0D, 0.05D, 0D));
        fixture.module.onMove(move);
        check(move.getY() == -1D, "Pulldown pulls toward a block only after a tracked jump");
        move.setY(0.05D);
        fixture.module.onMove(move);
        check(move.getY() == 0.05D, "Pulldown executes once per jump");
        fixture.minecraft.gameSettings.keyBindJump.setPressed(false);
        fixture.module.setSetting("Tower Mode", "None");

        fixture.start(false);
        fixture.module.setSetting("Tower Mode", "Motion");
        ((BooleanSetting) fixture.module.getSettingMap().get("Tower while moving")).setCurrentValue(true);
        fixture.minecraft.gameSettings.keyBindJump.setPressed(true);
        fixture.minecraft.gameSettings.keyBindForward.setPressed(true);
        fixture.minecraft.player.setOnGround(false);
        fixture.world.supported = true;
        fixture.module.onJump(new com.mentalfrostbyte.jello.event.impl.player.movement.EventJump(new Vector3d(0D, 0.42D, 0D), 0F));
        fixture.minecraft.player.setPosition(0.5D, 64.84D, 0.5D);
        com.mentalfrostbyte.jello.event.impl.player.movement.EventMove movingTower =
                new com.mentalfrostbyte.jello.event.impl.player.movement.EventMove(new Vector3d(0D, 0.1D, 0.2D));
        fixture.module.onMove(movingTower);
        check(Math.abs(fixture.minecraft.player.getPosY() - 65D) < 1.0E-6D && movingTower.getY() == 0.42D,
                "Motion Tower advances to the next block layer while horizontal input is held");
        fixture.world.blocks.put(new BlockPos(0, 63, 0), Blocks.STONE.getDefaultState());
        EventMotion raisedTarget = fixture.pre(0.5D, 65D, 0.5D);
        check(fixture.hasPending() && fixture.ray(raisedTarget).getPos().equals(new BlockPos(0, 63, 0))
                        && fixture.ray(raisedTarget).getFace() == Direction.UP,
                "moving Tower keeps a valid placement target beneath its next layer");

        fixture.start(false);
        fixture.module.setSetting("Tower Mode", "Motion");
        ((BooleanSetting) fixture.module.getSettingMap().get("Tower while moving")).setCurrentValue(true);
        fixture.minecraft.gameSettings.keyBindJump.setPressed(true);
        fixture.minecraft.gameSettings.keyBindForward.setPressed(true);
        fixture.minecraft.player.setOnGround(false);
        fixture.world.supported = true;
        fixture.world.supportedUntilX = 1D;
        fixture.module.onJump(new com.mentalfrostbyte.jello.event.impl.player.movement.EventJump(new Vector3d(0D, 0.42D, 0D), 0F));
        fixture.minecraft.player.setPosition(0.5D, 64.84D, 0.5D);
        com.mentalfrostbyte.jello.event.impl.player.movement.EventMove unsupportedDestination =
                new com.mentalfrostbyte.jello.event.impl.player.movement.EventMove(new Vector3d(1D, 0.1D, 0D));
        fixture.module.onMove(unsupportedDestination);
        check(Math.abs(fixture.minecraft.player.getPosY() - 64.84D) < 1.0E-6D && unsupportedDestination.getY() == 0.1D,
                "moving Tower does not chain a vertical step over an unsupported horizontal destination");

        fixture.minecraft.gameSettings.keyBindJump.setPressed(false);
        fixture.minecraft.gameSettings.keyBindForward.setPressed(false);
        fixture.module.setSetting("Tower Mode", "None");
        ((BooleanSetting) fixture.module.getSettingMap().get("No Sprint")).setCurrentValue(true);
        check(fixture.module.isEnabled2(), "AutoSprint sees BlockFly's sprint suppression");
        fixture.module.enabled = false;
        check(!fixture.module.isEnabled2(), "disabled BlockFly cannot suppress sprint");
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestWorld world;
        final TestNetwork network;
        final TestModule module;
        PacketOrderTracker tracker;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            ClientPlayerEntity player = (ClientPlayerEntity) unsafe.allocateInstance(ClientPlayerEntity.class);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(Entity.class, player, "positionVec", new Vector3d(0.5D, 64D, 0.5D));
            set(Entity.class, player, "position", new BlockPos(0, 64, 0));
            set(Entity.class, player, "eyeHeight", 1.62F);
            player.setMotion(Vector3d.ZERO);
            player.movementInput = new MovementInput();
            player.setBoundingBox(new AxisAlignedBB(0.2D, 64D, 0.2D, 0.8D, 65.8D, 0.8D));
            network = new TestNetwork();
            ClientPlayNetHandler connection = (ClientPlayNetHandler) unsafe.allocateInstance(ClientPlayNetHandler.class);
            set(ClientPlayNetHandler.class, connection, "netManager", network);
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.player = player;
            minecraft.playerController = (TestController) unsafe.allocateInstance(TestController.class);
            GameSettings settings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
            settings.mouseSensitivity = 0.5D;
            for (String name : new String[]{"Forward", "Back", "Left", "Right", "Jump", "Sneak"}) {
                set(GameSettings.class, settings, "keyBind" + name, new KeyBinding("scaffold.test." + name, 0, "key.categories.movement"));
            }
            set(Minecraft.class, minecraft, "gameSettings", settings);
            world = (TestWorld) unsafe.allocateInstance(TestWorld.class);
            world.blocks = new HashMap<>();
            world.border = new WorldBorder();
            minecraft.world = world;
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().moduleManager = new ModuleManager();
            module = new TestModule();
        }

        void start(boolean expand) {
            minecraft.world = world;
            minecraft.currentScreen = null;
            minecraft.player.ticksExisted = 100;
            minecraft.player.rotationYaw = minecraft.player.rotationPitch = 0F;
            minecraft.player.setMotion(Vector3d.ZERO);
            minecraft.player.setOnGround(false);
            for (KeyBinding key : new KeyBinding[]{minecraft.gameSettings.keyBindForward, minecraft.gameSettings.keyBindBack,
                    minecraft.gameSettings.keyBindLeft, minecraft.gameSettings.keyBindRight,
                    minecraft.gameSettings.keyBindJump, minecraft.gameSettings.keyBindSneak}) key.setPressed(false);
            world.blocks.clear();
            world.blocks.put(new BlockPos(0, 62, 0), Blocks.STONE.getDefaultState());
            world.forceMiss = world.supported = false;
            world.supportedUntilX = Double.POSITIVE_INFINITY;
            tracker = new PacketOrderTracker();
            Client.getInstance().packetOrderTracker = tracker;
            module.placements = 0;
            module.lastHit = null;
            module.usable = module.blocksAvailable = true;
            Client.getInstance().moduleManager.getModuleMap().clear();
            module.enabled = true;
            module.getSettingMap().values().forEach(setting -> setting.setCurrentValue(setting.getDefaultValue()));
            module.setSetting("Technique", expand ? "Expand" : "Normal");
            module.onEnable();
        }

        EventMotion pre() {
            return pre(0.5D, 64D, 0.5D);
        }

        EventMotion pre(double x, double y, double z) {
            EventMotion motion = new EventMotion(x, y, z, 0F, 0F, true);
            module.onMotion(motion);
            return motion;
        }

        BlockRayTraceResult ray(EventMotion motion) {
            Vector3d eye = new Vector3d(motion.getX(), motion.getY() + minecraft.player.getEyeHeight(), motion.getZ());
            return world.rayTraceBlocks(new RayTraceContext(eye,
                    eye.add(Vector3d.fromPitchYaw(motion.getPitch(), motion.getYaw()).scale(minecraft.playerController.getBlockReachDistance())),
                    RayTraceContext.BlockMode.OUTLINE, RayTraceContext.FluidMode.NONE, minecraft.player));
        }

        void post(EventMotion motion) {
            motion.postUpdate();
            module.onMotion(motion);
        }

        void submit(CPlayerPacket packet) {
            tracker.onMovementPacketDispatched();
            tracker.onPacketDispatched(network, packet, false);
        }

        boolean hasPending() throws Exception {
            Field field = BlockFly.class.getDeclaredField("pending");
            field.setAccessible(true);
            return field.get(module) != null;
        }
    }

    private static final class TestModule extends BlockFly {
        int placements;
        boolean usable = true, blocksAvailable = true;
        BlockRayTraceResult lastHit;
        @Override public boolean isEnabled() { return enabled; }
        @Override public void refillHotbar() { }
        @Override public int getValidHotbarItemSlot() { return 0; }
        @Override public int getValidItemCount() { return 64; }
        @Override public boolean canPlaceItem(Hand hand) { return blocksAvailable && hand == Hand.MAIN_HAND; }
        @Override public boolean isPlacementUsable(Hand hand, BlockRayTraceResult hit) { return usable; }
        @Override public ActionResultType placeBlockWithSpoof(Hand hand, BlockRayTraceResult hit) {
            placements++;
            lastHit = hit;
            return ActionResultType.SUCCESS;
        }
    }

    private static final class TestController extends PlayerController {
        private TestController() { super(null, null); }
        @Override public float getBlockReachDistance() { return 4.5F; }
    }

    private static final class TestNetwork extends NetworkManager {
        int changes;
        TestNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public void sendNoEventPacket(net.minecraft.network.IPacket<?> packet) {
            if (packet instanceof net.minecraft.network.play.client.CHeldItemChangePacket) changes++;
        }
    }

    private static final class TestWorld extends ClientWorld {
        Map<BlockPos, BlockState> blocks;
        WorldBorder border;
        boolean forceMiss, supported;
        double supportedUntilX;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0L); }
        @Override public java.util.stream.Stream<net.minecraft.util.math.shapes.VoxelShape> getCollisionShapes(Entity entity, AxisAlignedBB box) {
            return supported && box.minX < supportedUntilX
                    ? java.util.stream.Stream.of(net.minecraft.util.math.shapes.VoxelShapes.fullCube())
                    : java.util.stream.Stream.empty();
        }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public BlockRayTraceResult rayTraceBlocks(RayTraceContext context) {
            return forceMiss ? BlockRayTraceResult.createMiss(context.getEndVec(), Direction.UP, new BlockPos(context.getEndVec()))
                    : super.rayTraceBlocks(context);
        }
    }

    private static Object get(Class<?> owner, Object instance, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static void set(Class<?> owner, Object instance, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

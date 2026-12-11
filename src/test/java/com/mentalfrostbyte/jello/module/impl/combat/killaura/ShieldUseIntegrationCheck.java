package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.action.EventStopUseItem;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.movement.NoSlow;
import com.mentalfrostbyte.jello.module.impl.player.OldHitting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import io.netty.buffer.Unpooled;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Pose;
import net.minecraft.entity.monster.ZombieEntity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.potion.Effect;
import net.minecraft.util.CooldownTracker;
import net.minecraft.util.Direction;
import net.minecraft.util.FoodStats;
import net.minecraft.util.Hand;
import net.minecraft.util.MovementInputFromOptions;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.World;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Exercises production keyboard -> livingTick -> EventSlowDown, native shield activation,
 * AutoBlock ownership and KillAura release/attack/reblock without a window or a socket.
 * Packets are serialized and read back before recording. This does not exercise Via translation.
 */
public final class ShieldUseIntegrationCheck {
    private static int checks;
    private static final RuntimeException INPUT_COMPLETE = new RuntimeException("input stage complete");

    public static void main(String[] args) {
        int exit = 0;
        try {
            net.minecraft.util.SharedConstants.useDatafixers = false;
            check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "items initialize");
            Fixture f = new Fixture();
            noSlowInput(f);
            noSlowPackets(f);
            autoBlockInput(f);
            shieldHoldAndPacketOrder(f);
            ownershipAndRecovery(f);
            legacyAndFake(f);
            blockingVisuals(f);
            System.out.println("ShieldUseIntegrationCheck: " + checks + " assertions passed");
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void noSlowInput(Fixture f) {
        for (ProtocolVersion protocol : List.of(ProtocolVersion.v1_9, ProtocolVersion.v1_12_2,
                ProtocolVersion.v1_16_4, ProtocolVersion.v1_20, ProtocolVersion.v1_21_5)) {
            for (Hand hand : Hand.values()) {
                f.start(protocol, "Vanilla", hand);
                f.player.setActiveHand(hand);
                f.noSlow.enabled = false;
                near(f.input(), 0.2F, protocol + " " + hand + ": disabled retains native item slowdown");
                f.noSlow.enabled = true;
                flag(f.noSlow, "Blocking", false);
                near(f.input(), 1F, protocol + " " + hand + ": Shields works independently of Blocking");
                flag(f.noSlow, "Shields", false);
                flag(f.noSlow, "Blocking", true);
                near(f.input(), 0.2F, "Blocking cannot override disabled Shields");
                flag(f.noSlow, "Shields", true);
                f.noSlow.setSetting("Mode", "None");
                near(f.input(), 0.2F, "None retains shield slowdown");
                f.noSlow.setSetting("Mode", "Vanilla");
                f.player.passenger = true;
                near(f.input(), 1F, "passengers retain the native no-item-multiplier path");
                f.player.passenger = false;
                f.player.resetActiveHand();
                near(f.input(), 1F, "an idle shield does not invent item slowdown");
            }
        }
        f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
        for (var item : List.of(Items.APPLE, Items.POTION, Items.BOW, Items.CROSSBOW, Items.TRIDENT)) {
            f.player.resetActiveHand();
            f.player.setHeldItem(Hand.MAIN_HAND, new ItemStack(item));
            f.player.setActiveHand(Hand.MAIN_HAND);
            String option = item == Items.APPLE || item == Items.POTION ? "Consume" : "Bow";
            flag(f.noSlow, option, false);
            near(f.input(), 0.2F, option + " off retains active " + item + " slowdown despite held shield");
            flag(f.noSlow, option, true);
            near(f.input(), 1F, option + " on removes active " + item + " slowdown");
        }
        f.start(ProtocolVersion.v1_8, "None", null);
        f.minecraft.playerController.processRightClick(f.player, f.world, Hand.MAIN_HAND);
        check(f.player.isHandActive(), "manual legacy right click activates the sword");
        near(f.input(), 1F, "NoSlow handles native legacy sword use");
        flag(f.noSlow, "Blocking", false);
        near(f.input(), 0.2F, "legacy sword respects Blocking");
        f.noSlow.enabled = false;
        near(f.input(), 0.2F, "manual legacy sword slows with NoSlow disabled");
        f.minecraft.playerController.onStoppedUsingItem(f.player);
        near(f.input(), 1F, "manual release restores normal input without an animation tick");
    }

    private static void autoBlockInput(Fixture f) {
        for (ProtocolVersion protocol : List.of(ProtocolVersion.v1_8, ProtocolVersion.v1_16_4, ProtocolVersion.v1_20)) {
            boolean legacy = protocol == ProtocolVersion.v1_8;
            for (String mode : List.of("Vanilla", "NCP", "Grim", "Intave", "Old Intave", "Imperfect",
                    "ReBlock", "WD 1.12", "New NCP", "Universal", "Watchdog", "Dual Sword", "WD 1.8",
                    "Interact", "Packet")) {
                f.start(protocol, mode, legacy ? null : Hand.OFF_HAND);
                if (legacy && "Dual Sword".equals(mode)) {
                    f.player.inventory.setInventorySlotContents(1, new ItemStack(Items.IRON_SWORD));
                }
                f.noSlow.setState(false);
                f.block.performAutoBlock(f.target, 0, 0);
                check(f.block.isMovementBlocking() && f.player.isHandActive(),
                        protocol + " " + mode + ": real use is independent of disabled OldHitting/NoSlow");
                near(f.input(), 0.2F, protocol + " " + mode + ": next input immediately receives native slowdown");
                EventStopUseItem automaticStop = new EventStopUseItem();
                f.aura.onStopUsing(automaticStop);
                check(automaticStop.cancelled, mode + ": automatic use survives an unpressed physical use key");
                f.noSlow.setState(true);
                near(f.input(), 1F, mode + ": explicitly enabled NoSlow cancels item slowdown");
                String option = legacy ? "Blocking" : "Shields";
                flag(f.noSlow, option, false);
                near(f.input(), 0.2F, mode + ": disabled " + option + " restores item slowdown");
                f.noSlow.setState(false);
                if (!legacy) for (int tick = 0; tick < 6; tick++) f.advanceUseTick();
                f.clearPackets();
                f.aura.attackCurrentTarget();
                check(f.order().size() >= 2 && f.order().get(0).equals("release") && f.order().get(1).equals("attack"),
                        protocol + " " + mode + ": active hand does not stall real Aura attacks: " + f.order());
                if ("Imperfect".equals(mode) || "ReBlock".equals(mode)) {
                    near(f.input(), 1F, mode + ": release interval has no stale slowdown");
                    f.player.ticksExisted++;
                    f.block.performAutoBlock(f.target, 0, 0);
                }
                near(f.input(), 0.2F, mode + ": reblock restores slowdown without an animation update");
                f.block.stopAutoBlock();
                check(!f.player.isHandActive() && !f.block.isMovementBlocking(), mode + ": release clears local use");
                near(f.input(), 1F, mode + ": release immediately restores normal input");
            }
        }
    }

    private static void noSlowPackets(Fixture f) {
        f.start(ProtocolVersion.v1_16_4, "None", Hand.OFF_HAND);
        f.noSlow.setSetting("Mode", "NCP");
        f.player.setActiveHand(Hand.OFF_HAND);
        f.settings.keyBindUseItem.setPressed(true);
        f.noSlow.onMotion(motion(false));
        f.noSlow.onMotion(motion(true));
        f.noSlow.onDisable();
        check(f.sent().stream().allMatch(packet -> packet instanceof CHeldItemChangePacket),
                "modern NCP never injects legacy sword use or RELEASE into a manual shield session");
        check(f.player.isHandActive() && f.player.getActiveHand() == Hand.OFF_HAND,
                "NCP disable leaves the player's shield use active");
        f.noSlow.setSetting("Mode", "Grim");
        f.clearPackets();
        f.noSlow.onMotion(motion(true));
        check(f.sent().size() == 1 && f.sent().get(0) instanceof CPlayerTryUseItemPacket swordProbe
                && swordProbe.getHand() == Hand.MAIN_HAND,
                "offhand shield probes the unused modern sword hand, whose native use is PASS");
        f.player.setHeldItem(Hand.MAIN_HAND, new ItemStack(Items.APPLE));
        f.clearPackets();
        f.noSlow.onMotion(motion(true));
        check(f.sent().isEmpty(), "Grim never consumes food from the unused hand");
        f.player.setHeldItem(Hand.MAIN_HAND, ItemStack.EMPTY);
        f.noSlow.onMotion(motion(true));
        check(f.sent().size() == 1 && f.sent().get(0) instanceof CPlayerTryUseItemPacket use
                && use.getHand() == Hand.MAIN_HAND, "offhand shield probe uses only the empty main hand");
        f.start(ProtocolVersion.v1_16_4, "None", Hand.MAIN_HAND);
        f.noSlow.setSetting("Mode", "Grim");
        f.player.setActiveHand(Hand.MAIN_HAND);
        f.noSlow.onMotion(motion(true));
        check(f.sent().size() == 1 && f.sent().get(0) instanceof CPlayerTryUseItemPacket use
                && use.getHand() == Hand.OFF_HAND, "main-hand shield probe uses only the empty offhand");
        f.start(ProtocolVersion.v1_8, "None", null);
        f.noSlow.setSetting("Mode", "NCP");
        f.settings.keyBindUseItem.setPressed(true);
        f.noSlow.onMotion(motion(false));
        check(f.order().equals(List.of("use:MAIN_HAND")), "legacy NCP emits only the protocol's main-hand use");
        f.settings.keyBindUseItem.setPressed(false);
        f.noSlow.onMotion(motion(false));
        check(f.order().equals(List.of("use:MAIN_HAND", "release")), "legacy NCP releases its owned block");
    }

    private static void shieldHoldAndPacketOrder(Fixture f) throws Exception {
        for (String mode : List.of("Vanilla", "NCP", "Grim", "Intave", "Old Intave", "Imperfect",
                "ReBlock", "WD 1.12", "New NCP", "Universal", "Watchdog", "Dual Sword", "WD 1.8",
                "Interact", "Packet")) {
            for (Hand hand : Hand.values()) {
                f.start(ProtocolVersion.v1_16_4, mode, hand);
                f.block.performAutoBlock(f.target, 0, 0);
                check(f.block.isBlocking() && f.player.isHandActive() && f.player.getActiveHand() == hand,
                        mode + " " + hand + ": native activation establishes local shield use");
                EventStopUseItem stop = new EventStopUseItem();
                f.aura.onStopUsing(stop);
                check(stop.cancelled, "automatic shield survives released physical use key");
                for (int elapsed = 1; elapsed <= 5; elapsed++) {
                    f.advanceUseTick();
                    f.connection.sendPacket(new CPlayerPacket(true));
                    check(!f.block.prepareForAttack() && f.player.isHandActive(),
                            mode + ": shield survives warmup tick " + elapsed);
                }
                check(f.player.isActiveItemStackBlocking(), mode + ": real shield predicate becomes effective");
                f.advanceUseTick();
                f.clearPackets();
                f.aura.attackCurrentTarget();
                List<String> order = f.order();
                check(order.get(0).equals("release") && order.get(1).equals("attack"),
                        mode + ": real KillAura releases before ATTACK: " + order);
                if ("Watchdog".equals(mode) || "Dual Sword".equals(mode)) {
                    check(order.get(2).equals("interact-at:" + hand) && order.get(3).equals("interact:" + hand),
                            mode + ": post-attack interactions use the shield hand: " + order);
                }
                if ("Imperfect".equals(mode) || "ReBlock".equals(mode)) {
                    check(!f.player.isHandActive(), mode + " retains its one-tick reblock delay");
                    f.player.ticksExisted++;
                    f.block.performAutoBlock(f.target, 0, 0);
                }
                check(f.player.isHandActive() && f.player.getActiveHand() == hand,
                        mode + ": native use resumes in the correct hand");
                check(f.order().get(f.order().size() - 1).equals("use:" + hand), "USE follows attack/interactions/pulse");
            }
        }
        for (ProtocolVersion protocol : List.of(ProtocolVersion.v1_9, ProtocolVersion.v1_16_4,
                ProtocolVersion.v1_17, ProtocolVersion.v1_20, ProtocolVersion.v1_21_5)) {
            f.start(protocol, "Vanilla", Hand.OFF_HAND);
            f.player.rotationYaw = -71F;
            f.player.rotationPitch = 17F;
            f.block.performAutoBlock(f.target, 83F, -12F);
            boolean movementBeforeUse = protocol.newerThanOrEqualTo(ProtocolVersion.v1_17)
                    && protocol.olderThan(ProtocolVersion.v1_21);
            check(f.order().equals(movementBeforeUse ? List.of("movement", "use:OFF_HAND") : List.of("use:OFF_HAND")),
                    protocol + ": native use gates movement-before-use by the connection protocol");
            if (movementBeforeUse) {
                CPlayerPacket view = (CPlayerPacket) f.sent().get(0);
                near(view.getYaw(0), 83F, "serialized AutoBlock movement keeps silent yaw");
                near(view.getPitch(0), -12F, "serialized AutoBlock movement keeps silent pitch");
            }
            near(f.player.rotationYaw, -71F, "native AutoBlock leaves camera yaw unchanged");
            near(f.player.rotationPitch, 17F, "native AutoBlock leaves camera pitch unchanged");
        }
        f.start(ProtocolVersion.v1_20, "Prediction", Hand.OFF_HAND);
        f.player.lastReportedYaw = 41F;
        f.player.lastReportedPitch = -19F;
        f.block.startPredictionBlock();
        CPlayerPacket predictionView = (CPlayerPacket) f.sent().get(0);
        near(predictionView.getYaw(0), 41F, "Prediction keeps last submitted server yaw");
        near(predictionView.getPitch(0), -19F, "Prediction keeps last submitted server pitch");
        f.block.stopAutoBlock();
        f.player.rotationYaw = -23F;
        f.player.rotationPitch = 7F;
        f.clearPackets();
        f.minecraft.playerController.processRightClick(f.player, f.world, Hand.OFF_HAND);
        CPlayerPacket manualView = (CPlayerPacket) f.sent().get(0);
        near(manualView.getYaw(0), -23F, "manual wrapper keeps camera yaw");
        near(manualView.getPitch(0), 7F, "manual wrapper keeps camera pitch");
    }

    private static void ownershipAndRecovery(Fixture f) {
        f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
        f.player.setActiveHand(Hand.OFF_HAND);
        check(!f.block.canAutoBlock() && !f.block.prepareForAttack(), "manual shield is not claimed or released");
        f.block.stopAutoBlock();
        check(f.sent().isEmpty() && f.player.isHandActive(), "stopping idle AutoBlock preserves manual use");
        f.player.resetActiveHand();
        f.block.performAutoBlock(f.target, 0, 0);
        ItemStack synchronizedShield = f.player.getHeldItemOffhand().copy();
        synchronizedShield.setDamage(4);
        f.player.setHeldItem(Hand.OFF_HAND, synchronizedShield);
        f.player.refreshActiveStack();
        f.clearPackets();
        f.block.tick(true);
        check(f.block.isBlocking() && f.player.isHandActive() && f.sent().isEmpty(),
                "inventory synchronization and durability changes preserve the owned shield window");
        f.player.resetActiveHand();
        f.clearPackets();
        f.block.tick(true);
        check(!f.block.isBlocking() && f.block.canAutoBlock() && f.order().equals(List.of("release")),
                "server-cleared active hand releases stale server ownership and allows a new block");
        f.block.performAutoBlock(f.target, 0, 0);
        f.player.resetActiveHand();
        f.player.setHeldItem(Hand.MAIN_HAND, new ItemStack(Items.APPLE));
        f.player.setActiveHand(Hand.MAIN_HAND);
        f.clearPackets();
        f.block.tick(true);
        check(f.player.isHandActive() && f.player.getActiveHand() == Hand.MAIN_HAND && f.sent().isEmpty(),
                "stale AutoBlock never sends global RELEASE into a manual meal");
        EventStopUseItem manualStop = new EventStopUseItem();
        f.aura.onStopUsing(manualStop);
        check(!manualStop.cancelled, "manual meal may stop normally");
        f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
        f.player.getCooldownTracker().setCooldown(Items.SHIELD, 100);
        check(!f.block.canAutoBlock(), "disabled shield cooldown prevents AutoBlock");
        f.player.getCooldownTracker().removeCooldown(Items.SHIELD);
        f.block.performAutoBlock(f.target, 0, 0);
        f.player.getCooldownTracker().setCooldown(Items.SHIELD, 100);
        f.block.tick(true);
        check(!f.block.isBlocking() && !f.player.isHandActive(), "new shield cooldown releases owned use");
        f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
        f.block.performAutoBlock(f.target, 0, 0);
        f.clearPackets();
        f.block.tick(false);
        check(f.order().equals(List.of("release")) && !f.player.isHandActive(), "target loss releases exactly once");
        f.block.tick(false);
        check(f.sent().size() == 1, "repeated target loss does not send duplicate release");
        f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
        ((com.mentalfrostbyte.jello.module.settings.impl.NumberSetting<?>) f.aura.getSettingMap().get("Pause On Unblock")).setCurrentValue(2F);
        ((com.mentalfrostbyte.jello.module.settings.impl.NumberSetting<?>) f.aura.getSettingMap().get("Reblock Ticks")).setCurrentValue(2F);
        f.block.performAutoBlock(f.target, 0, 0);
        for (int tick = 0; tick < 6; tick++) f.advanceUseTick();
        check(!f.block.prepareForAttack() && !f.player.isHandActive(), "Pause On Unblock starts after shield hold completes");
        f.player.ticksExisted++;
        check(!f.block.prepareForAttack() && !f.block.canAutoBlock(), "unblock pause prevents both attack and reblock");
        f.player.ticksExisted++;
        check(f.block.prepareForAttack(), "attack resumes after the configured pause");
        f.block.onAttackCompleted();
        check(!f.block.canAutoBlock(), "Reblock Ticks still delays shield use after an attack");
        f.player.ticksExisted += 2;
        check(f.block.canAutoBlock(), "reblock resumes after its configured delay");
        ((com.mentalfrostbyte.jello.module.settings.impl.NumberSetting<?>) f.aura.getSettingMap().get("Pause On Unblock")).setCurrentValue(0F);
        ((com.mentalfrostbyte.jello.module.settings.impl.NumberSetting<?>) f.aura.getSettingMap().get("Reblock Ticks")).setCurrentValue(0F);
        f.start(ProtocolVersion.v1_16_4, "Prediction", Hand.OFF_HAND);
        check(f.block.startPredictionBlock() && f.player.getActiveHand() == Hand.OFF_HAND,
                "Prediction shares native shield activation");
        f.block.releaseFullBlock();
        check(!f.player.isHandActive(), "Prediction release clears its owned local use");
    }

    private static void legacyAndFake(Fixture f) {
        f.start(ProtocolVersion.v1_8, "Vanilla", null);
        f.block.performAutoBlock(f.target, 0, 0);
        f.player.ticksExisted++;
        check(f.block.isBlocking() && f.block.prepareForAttack(), "legacy sword does not inherit shield warmup");
        check(f.order().equals(List.of("use:MAIN_HAND", "release")), "legacy sword use/release sequence is retained");
        f.start(ProtocolVersion.v1_8, "Intave", null);
        f.block.performAutoBlock(f.target, 0, 0);
        f.clearPackets();
        f.connection.sendPacket(new CPlayerPacket(true));
        check(f.order().equals(List.of("release", "movement", "use:MAIN_HAND", "release")),
                "legacy Intave retains event release, replayed movement, use, release");
        f.noSlow.enabled = false;
        check(!f.player.isHandActive() && f.block.canAutoBlock(), "Intave release clears local ownership for reblocking");
        near(f.input(), 1F, "Intave release leaves no ghost item slowdown");
        for (ProtocolVersion protocol : List.of(ProtocolVersion.v1_8, ProtocolVersion.v1_16_4)) {
            f.start(protocol, "Fake", protocol == ProtocolVersion.v1_8 ? null : Hand.OFF_HAND);
            f.noSlow.enabled = false;
            f.block.performAutoBlock(f.target, 0, 0);
            check(f.block.isBlocking() && !f.player.isHandActive() && !f.block.isMovementBlocking() && f.sent().isEmpty(),
                    "Fake remains visual and adds neither use packets nor local slowdown");
            near(f.input(), 1F, "explicit Fake mode keeps normal input with NoSlow disabled");
        }
    }

    private static void blockingVisuals(Fixture f) {
        OldHitting animation = new OldHitting();
        animation.enabled = true;
        var modules = Client.getInstance().moduleManager.getModuleMap();
        modules.put(KillAura.class, f.aura);
        try {
            for (String mode : List.of("None", "Legit", "Prediction", "Vanilla")) {
                f.start(ProtocolVersion.v1_16_4, mode, null);
                f.settings.keyBindUseItem.setPressed(true);
                animation.onUpdate(motion(false));
                check(!com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player),
                        mode + ": a target and held sword alone cannot invent a block animation");
                check(f.sent().isEmpty(), "OldHitting never injects a second manual sword-use packet");
            }
            f.start(ProtocolVersion.v1_8, "Vanilla", null);
            f.block.performAutoBlock(f.target, 0, 0);
            animation.onUpdate(motion(false));
            check(com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player),
                    "real legacy AutoBlock enables its sword pose");
            animation.onDisable();
            f.noSlow.enabled = false;
            near(f.input(), 0.2F, "disabling OldHitting leaves real block slowdown intact");
            f.block.stopAutoBlock();
            near(f.input(), 1F, "releasing after disabling OldHitting cannot leave ghost slowdown");
            f.start(ProtocolVersion.v1_16_4, "Vanilla", Hand.OFF_HAND);
            f.block.performAutoBlock(f.target, 0, 0);
            animation.onUpdate(motion(false));
            check(com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player), "real modern shield permits the old sword pose");
            f.player.resetActiveHand();
            animation.onUpdate(motion(false));
            check(!com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player), "lost shield use cannot leave fake block animation");
            f.start(ProtocolVersion.v1_8, "Fake", null);
            f.block.performAutoBlock(f.target, 0, 0);
            animation.onUpdate(motion(false));
            check(com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player), "explicit Fake mode may request a visual pose");
            animation.onDisable();
            check(!com.mentalfrostbyte.jello.managers.ViaManager.entities.contains(f.player), "disabling animation clears its render state");
        } finally {
            animation.onDisable();
            modules.remove(KillAura.class);
        }
    }

    private static final class Fixture {
        final Minecraft minecraft;
        final TestPlayer player;
        final TestTarget target;
        final TestWorld world;
        final GameSettings settings;
        final RecordingConnection connection;
        final ViaLoadingBase via;
        final KillAura aura;
        final NoSlow noSlow;
        final AutoBlockController block;

        Fixture() throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            Module.mc = minecraft;
            world = (TestWorld) unsafe.allocateInstance(TestWorld.class);
            set(World.class, world, "isRemote", true);
            minecraft.world = world;
            player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
            player.world = world;
            player.noClip = true;
            player.positionVec = new Vector3d(0, 64, 0);
            player.eyeHeight = 1.62F;
            player.setBoundingBox(new AxisAlignedBB(-0.3, 64, -0.3, 0.3, 65.8, 0.3));
            player.food = new FoodStats();
            set(ClientPlayerEntity.class, player, "mc", minecraft);
            set(PlayerEntity.class, player, "inventory", new PlayerInventory(player));
            set(PlayerEntity.class, player, "abilities", new PlayerAbilities());
            set(PlayerEntity.class, player, "cooldownTracker", new CooldownTracker());
            player.clearUse();
            minecraft.player = player;
            target = (TestTarget) unsafe.allocateInstance(TestTarget.class);
            target.world = world;
            target.positionVec = new Vector3d(0, 64, 2);
            target.setEntityId(7);
            target.setBoundingBox(new AxisAlignedBB(-0.3, 64, 1.7, 0.3, 65.8, 2.3));
            world.target = target;
            settings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
            for (String name : List.of("Forward", "Back", "Left", "Right", "Jump", "Sprint", "Sneak", "UseItem")) {
                set(GameSettings.class, settings, "keyBind" + name,
                        new KeyBinding("shield-check." + name, 32, "key.categories.movement"));
            }
            set(Minecraft.class, minecraft, "gameSettings", settings);
            player.movementInput = new MovementInputFromOptions(settings);
            connection = (RecordingConnection) unsafe.allocateInstance(RecordingConnection.class);
            connection.network = new RecordingNetwork();
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.playerController = new PlayerController(minecraft, connection);
            via = (ViaLoadingBase) unsafe.allocateInstance(ViaLoadingBase.class);
            set(ViaLoadingBase.class, null, "instance", via);
            via.reload(ProtocolVersion.v1_16_4);
            Client.getInstance().clientMode = ClientMode.JELLO;
            Client.getInstance().moduleManager = new ModuleManager();
            noSlow = new NoSlow();
            aura = new KillAura();
            aura.initialize();
            aura.enabled = true;
            block = KillAura.autoBlockController;
            connection.block = block;
            // Keep NoSlow's legacy packet routine independent from the active aura fixture.
            EventBus.register(noSlow);
        }

        void start(ProtocolVersion protocol, String mode, Hand shieldHand) {
            block.reset();
            player.clearUse();
            player.inventory.clear();
            player.inventory.currentItem = 0;
            player.ticksExisted = 100;
            player.rotationYaw = player.rotationPitch = player.lastReportedYaw = player.lastReportedPitch = 0F;
            player.cooldownResets = 0;
            player.passenger = false;
            player.getCooldownTracker().removeCooldown(Items.SHIELD);
            player.setHeldItem(Hand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            if (shieldHand == Hand.MAIN_HAND) player.setHeldItem(Hand.MAIN_HAND, new ItemStack(Items.SHIELD));
            if (shieldHand == Hand.OFF_HAND) player.setHeldItem(Hand.OFF_HAND, new ItemStack(Items.SHIELD));
            settings.keyBindUseItem.setPressed(false);
            settings.keyBindForward.setPressed(true);
            settings.keyBindSneak.setPressed(false);
            via.reload(protocol);
            connection.network.target = protocol;
            // Deliberately disagree: hand/legacy routing must use the active connection.
            via.reload(protocol == ProtocolVersion.v1_8 ? ProtocolVersion.v1_16_4 : ProtocolVersion.v1_8);
            noSlow.onDisable();
            noSlow.enabled = true;
            EventBus.register(noSlow);
            noSlow.setSetting("Mode", "Vanilla");
            for (String flag : List.of("Consume", "Bow", "Shields", "Blocking")) flag(noSlow, flag, true);
            aura.setSetting("Autoblock Mode", mode);
            flag(aura, "Monsters", true);
            flag(aura, "Raytrace", false);
            flag(aura, "Only attack when aimed", false);
            flag(aura, "No swing", true);
            try {
                set(KillAura.class, aura, "lastAttackTick", Integer.MIN_VALUE);
                set(KillAura.class, aura, "currentRotation",
                        new com.mentalfrostbyte.jello.util.game.player.constructor.Rotation(0, 0));
                set(KillAura.class, aura, "skipAttackThisTick", false);
                // Clear the real click clock; no wall-clock sleeps are needed between scenarios.
                var clickerField = KillAura.class.getDeclaredField("clicker");
                clickerField.setAccessible(true);
                ((ClickTiming) clickerField.get(aura)).reset();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
            KillAura.targetEntity = target;
            KillAura.targetData = new TimedEntity(target);
            KillAura.attackCooldown = 0;
            clearPackets();
        }

        float input() {
            player.stopAfterInput = true;
            try {
                player.livingTick();
                throw new AssertionError("input-stage sentinel was not reached");
            } catch (RuntimeException boundary) {
                if (boundary != INPUT_COMPLETE) throw boundary;
            } finally {
                player.stopAfterInput = false;
            }
            return player.movementInput.moveForward;
        }
        void advanceUseTick() { player.ticksExisted++; player.advanceUseTick(); }
        void clearPackets() { connection.network.packets.clear(); }
        List<IPacket<?>> sent() { return connection.network.packets; }
        List<String> order() {
            return sent().stream().map(packet -> {
                if (packet instanceof CPlayerTryUseItemPacket use) return "use:" + use.getHand();
                if (packet instanceof CPlayerDiggingPacket) return "release";
                if (packet instanceof CPlayerPacket) return "movement";
                if (packet instanceof CHeldItemChangePacket) return "slot";
                if (packet instanceof CUseEntityPacket use) return switch (use.getAction()) {
                    case ATTACK -> "attack";
                    case INTERACT_AT -> "interact-at:" + use.getHand();
                    case INTERACT -> "interact:" + use.getHand();
                };
                return packet.getClass().getSimpleName();
            }).toList();
        }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        FoodStats food;
        boolean stopAfterInput;
        boolean passenger;
        int cooldownResets;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        void clearUse() { activeItemStack = ItemStack.EMPTY; resetActiveHand(); }
        void refreshActiveStack() { activeItemStack = getHeldItem(getActiveHand()); }
        void advanceUseTick() { activeItemStackUseCount--; }
        @Override public FoodStats getFoodStats() { if (stopAfterInput) throw INPUT_COMPLETE; return food; }
        @Override public boolean isPassenger() { return passenger; }
        @Override public boolean isPotionActive(Effect effect) { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isVisuallySwimming() { return false; }
        @Override public boolean isDescending() { return false; }
        @Override protected boolean isPoseClear(Pose pose) { return true; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean canAttack(LivingEntity target) { return true; }
        @Override public void resetCooldown() { cooldownResets++; }
        @Override public void playSound(net.minecraft.util.SoundEvent sound, float volume, float pitch) { }
    }

    private static final class TestTarget extends ZombieEntity {
        private TestTarget() { super(null); }
        @Override public boolean isAlive() { return true; }
        @Override public float getHealth() { return 20F; }
    }

    private static final class TestWorld extends ClientWorld {
        Entity target;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0); }
        @Override public Entity getEntityByID(int id) { return target != null && target.getEntityId() == id ? target : null; }
        @Override public BlockRayTraceResult rayTraceBlocks(RayTraceContext ray) {
            return BlockRayTraceResult.createMiss(ray.getEndVec(), Direction.UP, BlockPos.ZERO);
        }
        @Override public List<Entity> getEntitiesInAABBexcluding(Entity excluded, AxisAlignedBB box, Predicate<? super Entity> predicate) {
            return List.of();
        }
    }

    private static final class RecordingNetwork extends NetworkManager {
        final List<IPacket<?>> packets = new ArrayList<>();
        ProtocolVersion target = ProtocolVersion.v1_16_4;
        RecordingNetwork() { super(PacketDirection.CLIENTBOUND); }
        @Override public ProtocolVersion getTargetProtocolVersion() { return target; }
        @Override public void sendNoEventPacket(IPacket<?> packet) { packets.add(wireCopy(packet)); }
    }

    private static final class RecordingConnection extends ClientPlayNetHandler {
        RecordingNetwork network;
        AutoBlockController block;
        private RecordingConnection() { super(null, null, null, null); }
        @Override public NetworkManager getNetworkManager() { return network; }
        @Override public void sendPacket(IPacket<?> packet) {
            EventSendPacket event = new EventSendPacket(packet);
            if (block != null) block.onSendPacket(event);
            if (!event.cancelled) network.packets.add(wireCopy(packet));
        }
    }

    private static IPacket<?> wireCopy(IPacket<?> packet) {
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        try {
            packet.writePacketData(wire);
            IPacket<?> copy = packet.getClass().getConstructor().newInstance();
            copy.readPacketData(wire);
            check(!wire.isReadable(), "packet wire roundtrip consumes all bytes");
            return copy;
        } catch (Exception failure) {
            throw new AssertionError("packet roundtrip failed: " + packet.getClass(), failure);
        } finally {
            wire.release();
        }
    }

    private static EventMotion motion(boolean post) {
        EventMotion event = new EventMotion(0, 64, 0, 0, 0, true);
        if (post) event.postUpdate();
        return event;
    }
    private static void flag(Module module, String name, boolean value) {
        ((BooleanSetting) module.getSettingMap().get(name)).setCurrentValue(value);
    }
    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < 1.0E-5F, message + ": expected " + expected + ", got " + actual);
    }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null);
    }
}

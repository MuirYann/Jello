package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.gui.ResourceLoadProgressGui;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.EntityRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;

import java.lang.reflect.Field;

/** Exercises the real mouse-click path without starting a window, world or network. */
public final class NoHitDelayCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        Fixture f = new Fixture();
        vanillaAndEnable(f);
        for (ProtocolVersion protocol : new ProtocolVersion[]{ProtocolVersion.v1_8, ProtocolVersion.v1_16_4}) {
            missedThenAttack(f, protocol);
        }
        heldBlockInput(f);
        inputSuppression(f);
        cancelledClick(f);
        System.out.println("NoHitDelayCheck: " + checks + " assertions passed");
    }

    private static void vanillaAndEnable(Fixture f) throws Exception {
        f.reset(false);
        Client.getInstance().moduleManager = null;
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 10 && f.player.swings == 1,
                "startup without a module manager retains the vanilla miss penalty");
        Client.getInstance().moduleManager = f.manager;
        f.minecraft.clickMouse();
        check(f.player.swings == 1, "disabled module does not bypass an existing miss delay");
        f.module.setState(true);
        check(f.minecraft.getLeftClickCounter() == 0, "enabling immediately removes an existing miss penalty");
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 0 && f.player.swings == 2,
                "enabled miss swings without installing another delay");
        f.module.setState(false);
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 10, "disabling restores vanilla miss timing");
        f.setCounter(7);
        f.manager.getModuleMap().clear();
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 7, "an absent module leaves click timing unchanged");
        f.manager.getModuleMap().put(NoHitDelay.class, f.module);
    }

    private static void missedThenAttack(Fixture f, ProtocolVersion protocol) throws Exception {
        f.reset(true);
        f.via.reload(protocol);
        for (int i = 0; i < 3; i++) f.minecraft.clickMouse();
        check(f.player.swings == 3 && f.minecraft.getLeftClickCounter() == 0,
                protocol.getName() + ": repeated air clicks remain responsive");
        f.setCounter(10);
        f.minecraft.objectMouseOver = new EntityRayTraceResult(f.target, Vector3d.ZERO);
        f.minecraft.clickMouse();
        check(f.controller.attacks == 1 && f.player.swings == 4 && f.minecraft.getLeftClickCounter() == 0,
                protocol.getName() + ": a target can be attacked immediately after a miss");
        check(f.player.hurtTime == 6 && f.target.hurtResistantTime == 15,
                "client click-delay removal does not rewrite entity damage timers");
    }

    private static void heldBlockInput(Fixture f) throws Exception {
        f.reset(false);
        f.setCounter(10);
        f.minecraft.sendClickBlockToController(true);
        check(f.controller.blockResets == 0, "disabled miss penalty still suppresses held block input");
        f.module.setState(true);
        f.setCounter(8);
        f.minecraft.sendClickBlockToController(true);
        check(f.controller.blockResets == 1 && f.minecraft.getLeftClickCounter() == 0,
                "enabled held block input clears the miss penalty before the controller gate");
        f.player.active = true;
        f.setCounter(8);
        f.minecraft.sendClickBlockToController(true);
        check(f.controller.blockResets == 1, "using an item still protects the native block-input path");
        f.player.active = false;
        f.setCounter(10000);
        f.minecraft.sendClickBlockToController(false);
        check(f.minecraft.getLeftClickCounter() == 0,
                "releasing attack retains the vanilla input-suppression reset");
    }

    private static void inputSuppression(Fixture f) throws Exception {
        f.reset(true);
        f.setCounter(10000);
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 10000 && f.player.swings == 0,
                "focus suppression is not mistaken for a miss penalty");
        f.minecraft.currentScreen = (ChatScreen) f.unsafe.allocateInstance(ChatScreen.class);
        f.setCounter(6);
        f.minecraft.clearAttackDelay();
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 6 && f.player.swings == 0,
                "screen input protection prevents a miss-delay bypass");
        f.minecraft.currentScreen = null;
        f.minecraft.setLoadingGui((ResourceLoadProgressGui) f.unsafe.allocateInstance(ResourceLoadProgressGui.class));
        f.setCounter(6);
        f.minecraft.clearAttackDelay();
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 6 && f.player.swings == 0,
                "loading overlays retain input suppression");
        f.minecraft.setLoadingGui(null);
        f.setCounter(11);
        f.minecraft.clickMouse();
        check(f.minecraft.getLeftClickCounter() == 11 && f.player.swings == 0,
                "counters outside the vanilla miss range remain unchanged");
    }

    private static void cancelledClick(Fixture f) throws Exception {
        f.reset(true);
        ClickProbe listener = new ClickProbe();
        EventBus.register(listener);
        try {
            f.setCounter(8);
            listener.cancel = true;
            f.minecraft.clickMouse();
            check(listener.clicks == 1 && listener.observedCounter == 0 && f.player.swings == 0,
                    "listeners see the cleared delay and can still cancel the click");
            listener.cancel = false;
            f.minecraft.clickMouse();
            check(listener.clicks == 2 && f.player.swings == 1,
                    "an accepted click still goes through the native event and swing path");
        } finally {
            EventBus.unregister(listener);
        }
    }

    private static final class Fixture {
        final Unsafe unsafe = unsafe();
        final Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        final TestPlayer player = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
        final TestPlayer target = (TestPlayer) unsafe.allocateInstance(TestPlayer.class);
        final RecordingController controller = new RecordingController(minecraft);
        final ModuleManager manager;
        final NoHitDelay module;
        final ViaLoadingBase via;

        Fixture() throws Exception {
            set(Minecraft.class, null, "instance", minecraft);
            minecraft.player = player;
            minecraft.playerController = controller;
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            manager = new ModuleManager();
            Client.getInstance().moduleManager = manager;
            module = new NoHitDelay();
            manager.getModuleMap().put(NoHitDelay.class, module);
            via = (ViaLoadingBase) unsafe.allocateInstance(ViaLoadingBase.class);
            set(ViaLoadingBase.class, null, "instance", via);
            via.reload(ProtocolVersion.v1_16_4);
        }

        void reset(boolean enabled) throws Exception {
            minecraft.currentScreen = null;
            minecraft.setLoadingGui(null);
            setCounter(0);
            minecraft.objectMouseOver = BlockRayTraceResult.createMiss(Vector3d.ZERO, Direction.UP, BlockPos.ZERO);
            player.swings = player.cooldownResets = controller.attacks = controller.blockResets = 0;
            player.active = false;
            player.hurtTime = 6;
            target.hurtResistantTime = 15;
            module.setState(enabled);
        }

        void setCounter(int value) throws Exception { set(Minecraft.class, minecraft, "leftClickCounter", value); }
    }

    private static final class TestPlayer extends ClientPlayerEntity {
        int swings;
        int cooldownResets;
        boolean active;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public void swingArm(Hand hand) { swings++; }
        @Override public void resetCooldown() { cooldownResets++; }
        @Override public boolean isHandActive() { return active; }
    }

    private static final class RecordingController extends PlayerController {
        int attacks;
        int blockResets;
        RecordingController(Minecraft minecraft) { super(minecraft, null); }
        @Override public boolean isNotCreative() { return true; }
        @Override public void attackEntity(PlayerEntity player, Entity target) { attacks++; }
        @Override public void resetBlockRemoving() { blockResets++; }
    }

    private static final class ClickProbe {
        int clicks;
        int observedCounter;
        boolean cancel;
        @EventTarget public void onClick(EventClick event) {
            clicks++;
            observedCounter = Minecraft.getInstance().getLeftClickCounter();
            event.cancelled = cancel;
        }
    }

    private static void set(Class<?> owner, Object object, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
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

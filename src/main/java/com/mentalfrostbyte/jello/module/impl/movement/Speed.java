package com.mentalfrostbyte.jello.module.impl.movement;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.game.world.EventPushBlock;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.EventRunLoop;
import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.risespeed.*;
import com.mentalfrostbyte.jello.module.settings.Setting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

/** Rise 6.9.5's exact 19 registered Speed modes. Only this parent owns event handlers.
 * Existing Sigma movement/speed classes are intentionally left intact and unregistered.
 * Before changing the superclass, Speed/ModuleWithModuleSettings references were
 * checked: TargetStrafe consumes inherited isEnabled2(); GUI/config paths accept
 * plain Module and all old NCPSpeed tickCounter references remain binary-compatible.
 */
public class Speed extends Module {
    public static int tickCounter;
    public final ModeSetting modeSetting;
    private final RiseSpeedContext context = new RiseSpeedContext(this);
    private RiseSpeedMode active;
    private String activeKey;
    private JsonObject legacySubOptions;
    private boolean transitioning, postStrafePending;

    public Speed() {
        super(ModuleCategory.MOVEMENT, "Speed", "Rise 6.9.5 movement profiles");
        modeSetting = new ModeSetting("Type", "Rise Speed mode", 0, RiseSpeedModes.NAMES.toArray(new String[0]));
        registerSetting(modeSetting);
        registerSetting(new BooleanSetting("Disable on Teleport", "Disable after a server position correction", false));
        registerSetting(new BooleanSetting("Stop on Disable", "Stop horizontal motion when disabled", false));
        number("Vanilla", "Speed", 1, 0.1F, 9.5F, 0.1F);
        bool("Strafe", "Hurt Boost", false); number("Strafe", "Boost Speed", 1, 0.1F, 9.5F, 0.1F);
        choice("Vulcan", "Mode", "Yport", "BHop", "Lowhop", "Funny", "Use Disabler", "Ground", "Yport");
        choice("Watchdog", "Mode", "Low Strafe", "Strafe", "Low Strafe", "NCP Strafe");
        bool("Watchdog", "Air Strafe", true); bool("Watchdog", "Always Glide Strafe", true);
        bool("Watchdog", "Friction Override", true); bool("Watchdog", "Friction Full Disabler", true);
        bool("Watchdog", "Damage Boost", false); bool("Watchdog", "Damage Strafe", false);
        bool("Watchdog", "UHC Mode", false); bool("Watchdog", "Alternate Motion", false);
        number("NCP", "Jump Motion", 0.4F, 0.4F, 0.42F, 0.01F);
        number("NCP", "Ground Speed", 1.75F, 0.1F, 2.5F, 0.05F);
        number("NCP", "Bunny Slope", 0.66F, 0, 1, 0.01F);
        number("NCP", "Timer", 1, 0.1F, 10, 0.05F);
        bool("NCP", "Damage Boost", true); bool("NCP", "Custom Boost", false);
        number("NCP", "Boost Speed", 0.8F, 0.1F, 9.5F, 0.1F);
        bool("NCP", "Low Hop", false); bool("NCP", "Y-port Hop", false);
        number("NCP", "Hurt Time", 6, 1, 10, 1);
        number("MiniBlox", "Speed", 4, 1, 9.5F, 0.1F);
        choice("Verus", "Mode", "Hop", "Hop", "yPort", "Fast", "LowHop");
        number("Matrix", "Sneak Timer", 30, 1, 100, 0.1F);
        bool("MineMenClub", "More Strafing", true);
        choice("Legit", "Rotation Exploit", "Speed Equivalent", "Off", "Rotate (Fully Legit)", "Speed Equivalent");
        bool("Legit", "CPU SpeedUp", true); bool("Legit", "No Jump Delay", true);
        number("Grim", "Bounding Box Size", 0.4F, 0, 1, 0.1F);
        number("Grim", "In Player Speed", 0.08F, 0, 0.08F, 0.01F);
        number("Grim", "Move Flying Increase", 1E-4F, 0, 0.001F, 1E-5F);
        bool("Grim", "Fast Fall", true);
        bool("Grim 2", "High Ping", false); number("Grim 2", "Speed", 1, 0, 1, 0.001F);
        // Reference's Watchdog Prediction/Vulcan Speed and Old NCP Smooth Camera
        // settings are never consumed, so they are explicitly not exposed.
    }
    private void bool(String mode, String name, boolean value) {
        registerSetting(new BooleanSetting(mode + " " + name, mode + ": " + name, value) {
            @Override public boolean isHidden() { return !mode.equals(RiseSpeedModes.canonical(modeSetting.getCurrentValue())); }
        });
    }
    private void number(String mode, String name, float value, float min, float max, float step) {
        registerSetting(new NumberSetting<Float>(mode + " " + name, mode + ": " + name, value, min, max, step) {
            @Override public boolean isHidden() { return !mode.equals(RiseSpeedModes.canonical(modeSetting.getCurrentValue())); }
        });
    }
    private void choice(String mode, String name, String value, String... options) {
        registerSetting(new ModeSetting(mode + " " + name, mode + ": " + name, value, options) {
            @Override public boolean isHidden() { return !mode.equals(RiseSpeedModes.canonical(modeSetting.getCurrentValue())); }
        });
    }
    public ModeSetting getMode() { return modeSetting; }
    /** Retained source-level compatibility; no remaining callers or old Hypixel child is registered. */
    @Deprecated public void callHypixelSpeedMethod() { }

    @Override public JsonObject initialize(JsonObject config) {
        cleanup(false);
        JsonObject copy = config.deepCopy();
        legacySubOptions = copy.has("sub-options") && copy.get("sub-options").isJsonObject()
                ? copy.getAsJsonObject("sub-options").deepCopy() : null;
        JsonArray options = copy.getAsJsonArray("options");
        if (options != null) for (var element : options) {
            JsonObject option = element.getAsJsonObject();
            String name = option.has("name") ? option.get("name").getAsString() : "";
            if (("Type".equals(name) || "Mode".equals(name)) && option.has("value")) {
                option.addProperty("name", "Type");
                option.addProperty("value", RiseSpeedModes.migrate(option.get("value").getAsString()));
            } else if ("Lag back checker".equals(name)) option.addProperty("name", "Disable on Teleport");
        }
        return super.initialize(copy);
    }
    @Override public JsonObject buildUpModuleData(JsonObject object) {
        super.buildUpModuleData(object);
        object.addProperty("rise-speed-port", "6.9.5");
        // Preserve historical child data losslessly; old child settings have
        // different units/meaning and are not silently applied to Rise modes.
        if (legacySubOptions != null) object.add("sub-options", legacySubOptions.deepCopy());
        return object;
    }
    @Override public void resetModuleState() { cleanup(false); super.resetModuleState(); legacySubOptions = null; }
    @Override public void onEnable() { tickCounter = 0; ready(); }
    @Override public void onDisable() {
        boolean live = context.matches();
        cleanup(live);
        if (live && getBooleanValueFromSettingName("Stop on Disable")) mc.player.setMotion(0, mc.player.getMotion().y, 0);
    }
    private String selectedKey() {
        String selected = RiseSpeedModes.canonical(RiseSpeedModes.migrate(modeSetting.getCurrentValue()));
        return selected + ":" + getStringSettingValueByName(selected + " Mode");
    }
    private boolean ready() {
        if (transitioning) return false;
        if (!isEnabled() || !context.valid()) { cleanup(false); return false; }
        if (mc.player.isPassenger() || mc.player.isElytraFlying() || mc.player.abilities.isFlying) { cleanup(context.matches()); return false; }
        String key = selectedKey();
        if (active != null && (!context.matches() || !key.equals(activeKey))) cleanup(context.matches());
        if (active == null) {
            context.bind(); activeKey = key;
            active = RiseSpeedModes.create(RiseSpeedModes.migrate(modeSetting.getCurrentValue()), context);
            active.enable();
        }
        return active != null && isEnabled();
    }
    private void cleanup(boolean live) {
        if (transitioning) return;
        transitioning = true;
        RiseSpeedMode previous = active;
        active = null; activeKey = null; postStrafePending = false;
        try { if (previous != null) previous.disable(live); }
        finally { context.clear(); transitioning = false; }
    }
    @EventTarget public void onLoop(EventRunLoop e) {
        if (active != null && (!context.matches() || !selectedKey().equals(activeKey))) {
            cleanup(context.matches()); tickCounter = 0;
        }
    }
    @EventTarget public void onWorld(EventLoadWorld e) { cleanup(false); tickCounter = 0; }
    @EventTarget public void onTick(EventUpdate e) {
        if (!ready()) return;
        tickCounter++; context.tick(); active.update();
    }
    @EventTarget public void onInput(EventMoveInput e) {
        if (!ready()) return;
        context.forward = e.forward; context.sideways = e.strafe;
        context.jumpHeld = e.jumping; context.sneakHeld = e.sneaking;
        active.input(e);
    }
    @EventTarget public void onJump(EventJump e) {
        if (!e.cancelled && ready()) { active.jump(e); if (!e.cancelled) context.jumps++; }
    }
    @EventTarget public void onStrafe(EventMoveFlying e) {
        if (e.cancelled || !ready()) return;
        active.strafe(e);
        postStrafePending = true;
        Float yaw = context.silentYaw();
        if (yaw != null) {
            double delta = Math.toRadians(mc.player.rotationYaw - yaw);
            float forward = e.forward, strafe = e.strafe;
            e.strafe = (float)(strafe * Math.cos(delta) - forward * Math.sin(delta));
            e.forward = (float)(forward * Math.cos(delta) + strafe * Math.sin(delta));
            e.yaw = yaw;
        }
    }
    @EventTarget public void onMove(EventMove e) {
        if (e.cancelled || !ready()) return;
        double x = e.getX(), y = e.getY(), z = e.getZ();
        long version = context.motionVersion();
        if (postStrafePending) { postStrafePending = false; active.postStrafe(); }
        active.move(e);
        if (version != context.motionVersion()) {
            if (e.getX() == x) e.setX(mc.player.getMotion().x);
            if (e.getY() == y) e.setY(mc.player.getMotion().y);
            if (e.getZ() == z) e.setZ(mc.player.getMotion().z);
        }
    }
    @EventTarget public void onMotion(EventMotion e) {
        if (e.cancelled || !ready()) return;
        active.motion(e);
        if (e.isPre() && context.silentYaw() != null) e.setYaw(context.silentYaw());
    }
    @EventTarget public void onStep(EventStep e) { if (!e.cancelled && ready()) active.step(e); }
    @EventTarget public void onPush(EventPushBlock e) { if (ready() && active.cancelPush()) e.cancelled = true; }
    @EventTarget @LowestPriority public void onSend(EventSendPacket e) {
        if (mc.isOnExecutionThread() && !e.cancelled && ready()) active.send(e);
    }
    @EventTarget @LowestPriority public void onReceive(EventReceivePacket e) {
        if (e.cancelled || !isEnabled() || !(e.packet instanceof SEntityVelocityPacket || e.packet instanceof SPlayerPositionLookPacket)) return;
        if (!mc.isOnExecutionThread()) {
            // NetworkManager emits receive events on Netty. Serialize all mode
            // mutation on Minecraft's thread and replay vanilla once, without
            // re-emitting the receive event or mutating shared packet APIs.
            var connection = mc.getConnection();
            var world = mc.world;
            if (connection == null || world == null) return;
            IPacket<?> packet = e.packet;
            e.cancelled = true;
            mc.execute(() -> {
                if (mc.getConnection() != connection || mc.world != world || !connection.getNetworkManager().isChannelOpen()) return;
                EventReceivePacket replay = new EventReceivePacket(packet);
                receiveMain(replay);
                if (!replay.cancelled) process(packet, connection);
            });
        } else receiveMain(e);
    }
    private void receiveMain(EventReceivePacket e) {
        if (!ready()) return;
        if (e.packet instanceof SEntityVelocityPacket velocity && velocity.getEntityID() == mc.player.getEntityId()) {
            context.sinceVelocity = 0;
            if (RiseSpeedMath.boostVelocity(velocity.getMotionX(), velocity.getMotionY(), velocity.getMotionZ())) context.sinceBoostVelocity = 0;
        }
        if (e.packet instanceof SPlayerPositionLookPacket) {
            tickCounter = 0; context.sinceTeleport = 0;
            active.teleport();
            if (getBooleanValueFromSettingName("Disable on Teleport")) { setState(false); return; }
        }
        if (active != null) active.receive(e);
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void process(IPacket packet, net.minecraft.client.network.play.ClientPlayNetHandler connection) {
        NetworkManager.processPacket(packet, connection);
    }
}

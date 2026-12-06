package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.managers.BotManager;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor;
import com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal;
import com.mentalfrostbyte.jello.module.impl.combat.AutoTrap;
import com.mentalfrostbyte.jello.module.impl.combat.AutoWeb;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.TimedEntity;
import com.mentalfrostbyte.jello.module.impl.gui.jello.TargetHUD;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.attributes.Attribute;
import net.minecraft.util.math.vector.Vector3d;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Production TargetHUD selection and lifecycle checks; no window, server or game settings writes. */
public final class TargetHudIntegrationCheck {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(), "registries initialize");
        Fixture f = new Fixture();
        check("Simple Jello".equals(f.hud.getStringSettingValueByName("Mode")), "Simple Jello is registered and selected");
        check(!f.hud.getSettingMap().containsKey("FollowTarget"), "no world-space/follow setting exists");
        check(f.hud.getBooleanValueFromSettingName("Blur"), "Jello Blur defaults on");
        configuration(f);
        selection(f);
        combatSources(f);
        lifecycle(f);
        System.out.println("TargetHudIntegrationCheck: " + assertions + " assertions passed");
    }

    private static void configuration(Fixture f) {
        com.google.gson.JsonObject oldProfile = new com.google.gson.JsonObject();
        oldProfile.addProperty("enabled", false);
        oldProfile.addProperty("allowed", true);
        com.google.gson.JsonArray options = new com.google.gson.JsonArray();
        com.google.gson.JsonObject follow = new com.google.gson.JsonObject();
        follow.addProperty("name", "FollowTarget"); follow.addProperty("value", true); options.add(follow);
        com.google.gson.JsonObject multi = new com.google.gson.JsonObject();
        multi.addProperty("name", "Multi Show"); multi.addProperty("value", true); options.add(multi);
        oldProfile.add("options", options);
        f.hud.initialize(oldProfile);
        check("Simple Jello".equals(f.hud.getStringSettingValueByName("Mode")), "legacy profile without Mode keeps Simple Jello");
        check(f.hud.getBooleanValueFromSettingName("Multi Show"), "multi-target option loads from profiles");
        check(!f.hud.buildUpModuleData(new com.google.gson.JsonObject()).toString().contains("FollowTarget"),
                "obsolete follow mode is ignored on load and omitted from saves");
        TargetHUD restored = new TargetHUD();
        restored.initialize(f.hud.buildUpModuleData(new com.google.gson.JsonObject()));
        check(restored.getBooleanValueFromSettingName("Multi Show") && "Simple Jello".equals(restored.getStringSettingValueByName("Mode")),
                "Simple Jello and multi-target settings survive save/load");
        check(!restored.isAvailableOnClassic(), "the Jello HUD is unavailable in Classic mode");
    }

    private static void selection(Fixture f) throws Exception {
        List<TestPlayer> targets = new ArrayList<>();
        for (int i = 0; i < 8; i++) targets.add(f.player(i + 1, i + 1));
        f.world.entities.addAll(targets);
        List<LivingEntity> selected = f.resolve(true);
        check(selected.size() == 6, "nearby multi-target selection is bounded at six");
        check(new HashSet<>(selected).size() == 6, "nearby selection contains no duplicates");
        check(selected.get(0) == targets.get(0) && selected.get(5) == targets.get(5), "nearby order is nearest first");
        check(f.resolve(false).equals(List.of(targets.get(0))), "single target selects only the closest player");

        f.hud.getSettingMap().get("Range").setCurrentValue(3F);
        check(f.resolve(true).size() == 3, "nearby range includes its boundary and excludes farther players");
        f.mc.pointedEntity = targets.get(7);
        check(f.resolve(false).get(0) == targets.get(0), "pointed entity outside the configured range cannot override nearby selection");
        f.mc.pointedEntity = targets.get(2);
        check(f.resolve(false).get(0) == targets.get(2), "valid crosshair target has priority over nearest");
        f.bots.bots.add(targets.get(2));
        check(f.resolve(false).get(0) == targets.get(0), "AntiBot also filters crosshair fallback");
        check(!f.resolve(true).contains(targets.get(2)), "AntiBot candidates cannot consume multi-target slots");
        f.mc.pointedEntity = null;
        f.bots.bots.clear();
        targets.get(0).alive = false;
        check(f.resolve(false).get(0) == targets.get(1), "dead nearest targets are skipped");
        targets.get(0).alive = true;
        TestPlayer stale = f.player(99, 0.5);
        f.mc.pointedEntity = stale;
        check(!f.resolve(true).contains(stale), "unloaded references are not valid HUD targets");
        f.mc.pointedEntity = null;
        f.hud.getSettingMap().get("Range").setCurrentValue(12F);
    }

    private static void combatSources(Fixture f) throws Exception {
        TestPlayer auraTarget = (TestPlayer) f.world.entities.get(1);
        TestPlayer crystalTarget = (TestPlayer) f.world.entities.get(2);
        TestPlayer anchorTarget = (TestPlayer) f.world.entities.get(3);
        TestPlayer trapTarget = (TestPlayer) f.world.entities.get(4);
        TestPlayer webTarget = (TestPlayer) f.world.entities.get(5);
        f.aura.enabled = true;
        KillAura.targetEntity = auraTarget;
        @SuppressWarnings("unchecked") List<TimedEntity> auraTargets = (List<TimedEntity>) get(KillAura.class, f.aura, "targets");
        auraTargets.add(new TimedEntity(auraTarget));
        auraTargets.add(new TimedEntity(crystalTarget));
        AutoCrystal crystal = new AutoCrystal(); crystal.enabled = true; crystal.displayTarget = crystalTarget;
        AutoAnchor anchor = new AutoAnchor(); anchor.enabled = true; anchor.displayTarget = anchorTarget;
        AutoTrap trap = new AutoTrap(); trap.enabled = true; trap.target = trapTarget;
        AutoWeb web = new AutoWeb(); web.enabled = true; AutoWeb.hudTarget = webTarget;
        check(f.resolve(false).equals(List.of(crystalTarget)), "Crystal Priority selects the crystal target");
        f.hud.getSettingMap().get("Crystal Priority").setCurrentValue(false);
        check(f.resolve(false).equals(List.of(auraTarget)), "disabling crystal priority prefers active KillAura");
        List<LivingEntity> selected = f.resolve(true);
        check(selected.size() == 6 && selected.containsAll(List.of(auraTarget, crystalTarget, anchorTarget, trapTarget, webTarget)),
                "multi mode combines active aura, crystal, anchor, trap and web sources");
        check(selected.stream().map(Entity::getUniqueID).distinct().count() == selected.size(),
                "the same target from several combat sources appears once");
        f.aura.enabled = false;
        check(f.resolve(false).get(0) == crystalTarget, "a disabled aura's stale target cannot override active combat sources");
        crystal.enabled = anchor.enabled = trap.enabled = web.enabled = false;
        f.hud.getSettingMap().get("Range").setCurrentValue(3F);
        crystalTarget.setUniqueId(auraTarget.getUniqueID());
        selected = f.resolve(true);
        check(selected.stream().map(Entity::getUniqueID).distinct().count() == selected.size(), "UUID identity deduplicates entity instances");
        crystalTarget.setUniqueId(new UUID(0, crystalTarget.getEntityId()));
        f.hud.getSettingMap().get("Range").setCurrentValue(12F);
        f.hud.getSettingMap().get("Crystal Priority").setCurrentValue(true);
        KillAura.targetEntity = null;
    }

    private static void lifecycle(Fixture f) throws Exception {
        @SuppressWarnings("unchecked") TargetHudModel<LivingEntity> model = (TargetHudModel<LivingEntity>) get(TargetHUD.class, f.hud, "model");
        LivingEntity target = (LivingEntity) f.world.entities.get(1);
        TargetHudModel.Target<LivingEntity> snapshot = new TargetHudModel.Target<>(target.getUniqueID(), target, 20, 20, 0, true, true, false);
        model.update(List.of(snapshot), true, true, 0);
        check(!model.cards().isEmpty(), "production HUD owns the tested model");
        f.hud.onWorldLoad(new EventLoadWorld());
        check(model.cards().isEmpty(), "world load clears every card");
        check(!(boolean) get(TargetHUD.class, f.hud, "framePrepared") && !(boolean) get(TargetHUD.class, f.hud, "blurPrepared"),
                "world load invalidates prepared layout and blur state");
        model.update(List.of(snapshot), true, true, 0);
        f.hud.onDisable();
        check(model.cards().isEmpty(), "disabling the HUD clears every card");
        check(get(TargetHUD.class, f.hud, "grid") == null, "disabling removes the previous layout");
    }

    private static final class Fixture {
        final Minecraft mc;
        final TestWorld world;
        final TestPlayer self;
        final KillAura aura;
        final BotManager bots;
        final TargetHUD hud;
        final Method resolve;
        Fixture() throws Exception {
            mc = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", mc);
            world = (TestWorld) unsafe().allocateInstance(TestWorld.class);
            world.entities = new ArrayList<>();
            self = player(0, 0); world.entities.add(self);
            mc.world = world; mc.player = self;
            Module.mc = mc;
            Client.getInstance().clientMode = ClientMode.JELLO;
            aura = new KillAura();
            RecordingModules modules = new RecordingModules(); modules.aura = aura;
            Client.getInstance().moduleManager = modules;
            bots = new BotManager(); Client.getInstance().botManager = bots;
            AutoCrystal.instance = null; AutoAnchor.instance = null; AutoTrap.instance = null; AutoWeb.instance = null;
            KillAura.targetEntity = null; AutoWeb.hudTarget = null;
            hud = new TargetHUD();
            resolve = TargetHUD.class.getDeclaredMethod("resolveTargets", Minecraft.class, boolean.class);
            resolve.setAccessible(true);
        }
        TestPlayer player(int id, double x) throws Exception {
            TestPlayer player = (TestPlayer) unsafe().allocateInstance(TestPlayer.class);
            player.setEntityId(id); player.setUniqueId(new UUID(0, id));
            player.world = world; player.alive = true;
            set(Entity.class, player, "positionVec", new Vector3d(x, 64, 0));
            return player;
        }
        @SuppressWarnings("unchecked") List<LivingEntity> resolve(boolean multi) throws Exception {
            return (List<LivingEntity>) resolve.invoke(hud, mc, multi);
        }
    }

    private static final class RecordingModules extends ModuleManager {
        KillAura aura;
        @Override public Module getModuleByClass(Class<? extends Module> type) { return type == KillAura.class ? aura : null; }
    }
    private static final class TestPlayer extends ClientPlayerEntity {
        boolean alive;
        private TestPlayer() { super(null, null, null, null, null, false, false); }
        @Override public boolean isAlive() { return alive; }
        @Override public float getHealth() { return alive ? 20 : 0; }
        @Override public double getAttributeValue(Attribute attribute) { return 20; }
    }
    private static final class TestWorld extends ClientWorld {
        List<Entity> entities;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0L); }
        @Override public Iterable<Entity> getAllEntities() { return entities; }
        @Override public Entity getEntityByID(int id) {
            return entities.stream().filter(entity -> entity.getEntityId() == id).findFirst().orElse(null);
        }
    }
    private static Unsafe unsafe() throws Exception { Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null); }
    private static Object get(Class<?> type, Object object, String name) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object); }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value); }
    private static void check(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }
}

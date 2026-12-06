package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.AutoClicker;
import com.mentalfrostbyte.jello.module.impl.combat.Criticals;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.entity.LivingEntity;

/** LB CriticalsJump (7be2a92): jump only near a valid enemy and adjust only our normal jumps. */
public class JumpCriticals extends Module {
    private boolean adjustNextJump;

    public JumpCriticals() {
        super(ModuleCategory.COMBAT, "Jump", "Cooldown-aware jump criticals near a valid target");
        registerSetting(new NumberSetting<>("Height", "Normal auto-jump vertical motion", 0.42F, 0.1F, 0.42F, 0.001F));
        registerSetting(new NumberSetting<>("Range", "Range to a valid enemy hitbox", 4.0F, 1.0F, 6.0F, 0.1F));
        registerSetting(new BooleanSetting("Optimize For Cooldown", "Wait until cooldown can recover by the fall", true));
        registerSetting(new BooleanSetting("Check KillAura", "Require enabled KillAura", false));
        registerSetting(new BooleanSetting("Check AutoClicker", "Require enabled AutoClicker", false));
        registerSetting(new BooleanSetting("Can Be Seen", "Require line of sight", true));
        registerSetting(new BooleanSetting("Players", "Jump near enemy players", true));
        registerSetting(new BooleanSetting("Monsters", "Jump near monsters", false));
        registerSetting(new BooleanSetting("Animals", "Jump near animals", false));
    }

    @Override
    public void onEnable() { reset(); }

    @Override
    public void onDisable() { reset(); }

    public void reset() { adjustNextJump = false; }

    public void onInput(EventMoveInput event) {
        adjustNextJump = false;
        if (!Criticals.allowsCriticalHit(true) || !mc.player.isOnGround() || mc.currentScreen != null
                || mc.playerController.getIsHittingBlock()) return;
        boolean requireAura = getBooleanValueFromSettingName("Check KillAura");
        boolean requireClicker = getBooleanValueFromSettingName("Check AutoClicker");
        if ((requireAura || requireClicker)
                && !(requireAura && Client.getInstance().moduleManager.getModuleByClass(KillAura.class).isEnabled())
                && !(requireClicker && Client.getInstance().moduleManager.getModuleByClass(AutoClicker.class).isEnabled())) return;
        float height = getNumberValueBySettingName("Height");
        if (getBooleanValueFromSettingName("Optimize For Cooldown")
                && JelloPortal.getVersion().newerThan(ProtocolVersion.v1_8)) {
            float ticksUntilFall = height / 0.08F;
            float cooldown = mc.player.getCooledAttackStrength(0.0F);
            float ticksUntilReady = Math.max(0.0F, (0.9F - cooldown) * mc.player.getCooldownPeriod());
            if (ticksUntilReady > ticksUntilFall + 1.0F) return;
        }
        for (LivingEntity target : CombatTargeting.collect(this, getNumberValueBySettingName("Range"), "Range", null)) {
            if (getBooleanValueFromSettingName("Can Be Seen") && !mc.player.canEntityBeSeen(target)) continue;
            // A manually requested jump keeps its own height.
            if (!event.jumping) {
                event.jumping = true;
                adjustNextJump = true;
            }
            break;
        }
    }

    public void onJump(EventJump event) {
        if (adjustNextJump && Math.abs(event.vector.y - 0.42) < 1.0e-6) {
            event.vector.y = getNumberValueBySettingName("Height");
        }
        adjustNextJump = false;
    }
}

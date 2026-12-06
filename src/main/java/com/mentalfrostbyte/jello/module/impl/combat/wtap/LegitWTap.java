package com.mentalfrostbyte.jello.module.impl.combat.wtap;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

/** LB ModuleSuperKnockback.WTap (7be2a92). Never changes physical KeyBinding state. */
public class LegitWTap extends Module {
    private final WTapSequence sequence = new WTapSequence();

    public LegitWTap() {
        super(ModuleCategory.COMBAT, "Legit", "LB WTap movement sequence on attack");
        registerSetting(new NumberSetting<>("Until Movement Block", "Input ticks before stopping movement", 0, 0, 10, 1));
        registerSetting(new NumberSetting<>("Until Allowed Movement", "Input ticks with movement stopped", 1, 1, 10, 1));
    }

    @Override
    public void onEnable() { reset(); }

    @Override
    public void onDisable() { reset(); }

    public void reset() { sequence.reset(); }

    public void tap() {
        if (mc.player.isSprinting() && mc.player.serverSprintState) {
            sequence.begin((int) getNumberValueBySettingName("Until Movement Block"),
                    (int) getNumberValueBySettingName("Until Allowed Movement"));
        }
    }

    public void onInput(EventMoveInput event) {
        if (mc.currentScreen != null || mc.player == null || !mc.player.isAlive()
                || event.forward == 0.0F && event.strafe == 0.0F) {
            reset();
            return;
        }
        if (sequence.blockNextInput()) {
            event.forward = 0.0F;
            event.strafe = 0.0F;
            mc.player.setSprinting(false);
        }
    }
}

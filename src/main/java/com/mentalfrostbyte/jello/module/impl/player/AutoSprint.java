package com.mentalfrostbyte.jello.module.impl.player;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventKeepSprint;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class AutoSprint extends Module {

    public AutoSprint() {
        super(ModuleCategory.PLAYER, "AutoSprint", "Sprints for you");
        this.registerSetting(new BooleanSetting("NoJumpDelay", "Removes delay onJump.", false));
        this.registerSetting(new BooleanSetting("KeepSprint", "Keeps sprint after attacking.", true));
    }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        if (mc.player == null || mc.gameSettings == null) {
            return;
        }

        if (this.getBooleanValueFromSettingName("NoJumpDelay")) {
            mc.player.jumpTicks = 0;
        }

        Module blockFlyModule = Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
        if (blockFlyModule instanceof BlockFly blockFly && blockFly.isEnabled2()) {
            mc.gameSettings.keyBindSprint.setPressed(false);
            return;
        }
        mc.gameSettings.keyBindSprint.setPressed(true);
    }

    @EventTarget
    public void onKeepSprint(EventKeepSprint event) {
        if (this.isEnabled() && this.getBooleanValueFromSettingName("KeepSprint")) {
            event.greater = false;
        }
    }

    @Override
    public void onDisable() {
        if (mc.gameSettings != null) {
            mc.gameSettings.keyBindSprint.setPressed(mc.gameSettings.keyBindSprint.isKeyDown());
        }
    }
}

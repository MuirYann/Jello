package com.mentalfrostbyte.jello.module.impl.world;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.util.notifs.Notification;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.item.ToolItem;
import net.minecraft.world.GameType;
import team.sdhq.eventBus.annotations.EventTarget;

public class FastBreak extends Module {

    public FastBreak() {
        super(ModuleCategory.WORLD, "FastBreak", "Break blocks faster");
        this.registerSetting(new NumberSetting<>("BreakDamage", "Progress threshold to finish a break", 0.8F, 0.1F, 1.0F, 0.05F));
        this.registerSetting(new BooleanSetting("OnlyTool", "Only accelerate while holding a mining tool", false));
    }

    @Override
    public void onEnable() {
        if (mc.playerController == null || mc.playerController.getCurrentGameType() != GameType.SURVIVAL) {
            this.setEnabled(false);
            if (Client.getInstance().notificationManager != null) {
                Client.getInstance().notificationManager.send(new Notification("Invalid game mode", "FastBreak must be used in survival mode."));
            }
            if (Client.getInstance().soundManager != null) {
                Client.getInstance().soundManager.play("error");
            }
        }
    }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.playerController == null) {
            return;
        }
        if (this.getBooleanValueFromSettingName("OnlyTool")
                && !(mc.player.getHeldItemMainhand().getItem() instanceof ToolItem)) {
            return;
        }

        if (PlayerController.curBlockDamageMP > this.getNumberValueBySettingName("BreakDamage")) {
            PlayerController.curBlockDamageMP = 1.0F;
        }
    }

    @Override
    public void onDisable() {
        PlayerController.curBlockDamageMP = 0.0F;
    }

}
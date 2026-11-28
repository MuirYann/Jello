package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.ToGoScreen;
import com.mentalfrostbyte.jello.module.impl.player.AutoWalk;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;

public class ToGo extends ScreenLauncher {
    public static final String TRAVEL = "Travel";
    public static final String WALK_BRIDGE = "Walk bridge";
    public static final String WALK_BLOCKFLY = "Walk BlockFly";
    public static final String AUTO_MINE = "Auto mine";
    public static final String CANCEL_KEY = "Cancel key";
    public static final String ELYTRA_MODE = "Elytra mode";
    public static final String ELYTRA_SILENT = "Elytra silent";

    public ToGo() {
        super(ModuleCategory.MORE, "ToGo", "Simple.Parctical. GO anywhere you want That's ToGo.");
        this.setAvailableOnClassic(false);

        this.registerSetting(new ModeSetting(TRAVEL, "Walk on foot or fly with an elytra", 0, "Walk", "Elytra"));
        this.registerSetting(new BooleanSetting(WALK_BRIDGE, "Place blocks while walking over gaps", false));
        this.registerSetting(new BooleanSetting(WALK_BLOCKFLY, "Use BlockFly while following the route", false));
        this.registerSetting(new BooleanSetting(AUTO_MINE, "Mine blocks that block the route", true));
        this.registerSetting(new ModeSetting(CANCEL_KEY, "Key used to stop ToGo immediately", 0,
                "Middle", "Mouse 4", "Mouse 5", "Off"));
        this.registerSetting(new ModeSetting(ELYTRA_MODE, "Client ElytraFly or vanilla elytra + fireworks", 0,
                "Normal", "Legit"));
        this.registerSetting(new BooleanSetting(ELYTRA_SILENT, "Keep the camera free in Client Elytra mode", true));
    }

    public AutoWalk.Mode getTravelMode() {
        return "Elytra".equals(this.getStringSettingValueByName(TRAVEL))
                ? AutoWalk.Mode.ELYTRA
                : AutoWalk.Mode.WALK;
    }

    public boolean isWalkBridgeEnabled() {
        return this.getBooleanValueFromSettingName(WALK_BRIDGE);
    }

    public boolean isWalkBlockFlyEnabled() {
        return this.getBooleanValueFromSettingName(WALK_BLOCKFLY);
    }

    public boolean isAutoMineEnabled() {
        return this.getBooleanValueFromSettingName(AUTO_MINE);
    }

    public boolean isLegitElytra() {
        return "Legit".equals(this.getStringSettingValueByName(ELYTRA_MODE));
    }

    public boolean isElytraSilent() {
        return this.getBooleanValueFromSettingName(ELYTRA_SILENT);
    }

    public int getCancelKeyCode() {
        String value = this.getStringSettingValueByName(CANCEL_KEY);
        if ("Mouse 4".equals(value)) {
            return 3;
        }
        if ("Mouse 5".equals(value)) {
            return 4;
        }
        if ("Off".equals(value)) {
            return -1;
        }
        return 2;
    }

    @Override
    protected Screen createScreen() {
        return new ToGoScreen();
    }
}

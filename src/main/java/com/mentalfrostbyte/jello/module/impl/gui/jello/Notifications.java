package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.StringTextComponent;

   
                                                                                              
                                                                                               
                                            
   
public class Notifications extends Module {
    private static volatile boolean toastsEnabled = true;
    private static volatile boolean musicToastsEnabled = true;
    private static volatile boolean toggleToastsEnabled = true;

    public Notifications() {
        super(ModuleCategory.GUI, "Notifications", "Notification master switch and appearance");
        this.enabled = true;

        BooleanSetting show = new BooleanSetting("Show Notifications", "Show in-game notifications", true);
        BooleanSetting music = new BooleanSetting("Music Now Playing", "Show the Now Playing toast when a song starts", true);
        this.registerSetting(show);
        this.registerSetting(music);
        this.registerSetting(new BooleanSetting("Toggle Modules", "Show a notification when a module is enabled or disabled", true));
        this.registerSetting(new BooleanSetting("Background Blur", "Blur the notification background", true));
        this.registerSetting(new BooleanSetting("Rounded Corners", "Use rounded notification corners", true));

        this.settingMap.get("Toggle Modules").addObserver(setting -> {
            toggleToastsEnabled = (Boolean) setting.getCurrentValue();
        });

        show.addObserver(setting -> {
            toastsEnabled = (Boolean) setting.getCurrentValue();
            this.feedback(toastsEnabled ? "Notifications enabled" : "Notifications disabled");
        });
        music.addObserver(setting -> {
            musicToastsEnabled = (Boolean) setting.getCurrentValue();
            this.feedback(musicToastsEnabled ? "Now Playing notifications enabled" : "Now Playing notifications disabled");
        });
        this.refreshFlags();
    }

    @Override
    public void initialize() {
        this.refreshFlags();
    }

    @Override
    public void onEnable() {
        this.refreshFlags();
        this.feedback("Notifications enabled");
    }

    @Override
    public void onDisable() {
        toastsEnabled = false;
        this.feedback("Notifications disabled");
    }

    private void refreshFlags() {
        toastsEnabled = this.enabled && this.getBooleanValueFromSettingName("Show Notifications");
        musicToastsEnabled = this.getBooleanValueFromSettingName("Music Now Playing");
        toggleToastsEnabled = this.getBooleanValueFromSettingName("Toggle Modules");
    }

    private void feedback(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.ingameGUI != null) {
            minecraft.ingameGUI.getChatGUI().printChatMessage(new StringTextComponent("\u00a7b[Notifications] \u00a7r" + message));
        }
    }

    public static boolean areToastsEnabled() {
        return toastsEnabled;
    }

    public static boolean areMusicToastsEnabled() {
        return musicToastsEnabled;
    }

    public static boolean areToggleToastsEnabled() {
        return toggleToastsEnabled;
    }

    public boolean isNotificationsEnabled() {
        return toastsEnabled;
    }

    public boolean isMusicNotificationEnabled() {
        return musicToastsEnabled;
    }

    public boolean isBlurEnabled() {
        return this.getBooleanValueFromSettingName("Background Blur");
    }

    public boolean isRoundedEnabled() {
        return this.getBooleanValueFromSettingName("Rounded Corners");
    }
}


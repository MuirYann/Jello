package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;






public class Notifications extends Module {
    private static volatile boolean toastsEnabled = true;
    private static volatile boolean musicToastsEnabled = true;
    private static volatile boolean toggleToastsEnabled = true;
    private static volatile boolean downloadConfigToastsEnabled = true;
    private static volatile boolean saveConfigToastsEnabled = true;
    private static volatile boolean deleteConfigToastsEnabled = true;
    private static volatile boolean startRecordingToastsEnabled = true;
    private static volatile boolean stopRecordingToastsEnabled = true;
    private boolean loadingSettings;

    public Notifications() {
        super(ModuleCategory.GUI, "Notifications", "Notification master switch and appearance");
        this.enabled = true;

        BooleanSetting show = new BooleanSetting("Show Notifications", "Show in-game notifications", true);
        BooleanSetting music = new BooleanSetting("Music Now Playing", "Show the Now Playing toast when a song starts", true);
        this.registerSetting(show);
        this.registerSetting(music);
        this.registerSetting(new BooleanSetting("Toggle Modules", "Show a notification when a module is enabled or disabled", true));
        this.registerSetting(new BooleanSetting("Download Config", "Show successful and failed configuration downloads", true));
        this.registerSetting(new BooleanSetting("Save Config", "Show successful and failed configuration saves and renames", true));
        this.registerSetting(new BooleanSetting("Delete Config", "Show successful and failed configuration deletions", true));
        this.registerSetting(new BooleanSetting("Start Recording", "Show recording start and start failure notifications", true));
        this.registerSetting(new BooleanSetting("Stop Recording", "Show recording stop and save failure notifications", true));
        this.registerSetting(new BooleanSetting("Background Blur", "Blur the notification background", true));
        this.registerSetting(new BooleanSetting("Rounded Corners", "Use rounded notification corners", true));

        this.settingMap.get("Toggle Modules").addObserver(setting -> {
            toggleToastsEnabled = (Boolean) setting.getCurrentValue();
        });

        this.settingMap.get("Download Config").addObserver(setting -> downloadConfigToastsEnabled = (Boolean) setting.getCurrentValue());
        this.settingMap.get("Save Config").addObserver(setting -> saveConfigToastsEnabled = (Boolean) setting.getCurrentValue());
        this.settingMap.get("Delete Config").addObserver(setting -> deleteConfigToastsEnabled = (Boolean) setting.getCurrentValue());
        this.settingMap.get("Start Recording").addObserver(setting -> startRecordingToastsEnabled = (Boolean) setting.getCurrentValue());
        this.settingMap.get("Stop Recording").addObserver(setting -> stopRecordingToastsEnabled = (Boolean) setting.getCurrentValue());

        show.addObserver(setting -> {
            toastsEnabled = this.enabled && (Boolean) setting.getCurrentValue();
            this.feedback(toastsEnabled ? "Notifications enabled" : "Notifications disabled");
        });
        music.addObserver(setting -> {
            musicToastsEnabled = (Boolean) setting.getCurrentValue();
            this.feedback(musicToastsEnabled ? "Now Playing notifications enabled" : "Now Playing notifications disabled");
        });
        this.refreshFlags();
    }

    @Override
    public JsonObject initialize(JsonObject config) {
        boolean previous = this.loadingSettings;
        this.loadingSettings = true;
        try {
            return super.initialize(config);
        } finally {
            this.loadingSettings = previous;
            this.refreshFlags();
        }
    }

    @Override
    public void resetModuleState() {
        boolean previous = this.loadingSettings;
        this.loadingSettings = true;
        try {
            super.resetModuleState();
        } finally {
            this.loadingSettings = previous;
            this.refreshFlags();
        }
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
        downloadConfigToastsEnabled = this.getBooleanValueFromSettingName("Download Config");
        saveConfigToastsEnabled = this.getBooleanValueFromSettingName("Save Config");
        deleteConfigToastsEnabled = this.getBooleanValueFromSettingName("Delete Config");
        startRecordingToastsEnabled = this.getBooleanValueFromSettingName("Start Recording");
        stopRecordingToastsEnabled = this.getBooleanValueFromSettingName("Stop Recording");
    }

    private void feedback(String message) {
        if (!this.loadingSettings) {
            ChatService.getInstance().publishClient("[Notifications] " + message);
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

    public static boolean areDownloadConfigToastsEnabled() {
        return downloadConfigToastsEnabled;
    }

    public static boolean areSaveConfigToastsEnabled() {
        return saveConfigToastsEnabled;
    }

    public static boolean areDeleteConfigToastsEnabled() {
        return deleteConfigToastsEnabled;
    }

    public static boolean areStartRecordingToastsEnabled() {
        return startRecordingToastsEnabled;
    }

    public static boolean areStopRecordingToastsEnabled() {
        return stopRecordingToastsEnabled;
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


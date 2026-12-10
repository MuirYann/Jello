package com.mentalfrostbyte.jello.managers;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.data.Manager;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;
import com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications;
import com.mentalfrostbyte.jello.util.system.math.smoothing.QuadraticEasing;
import com.mentalfrostbyte.jello.managers.util.notifs.Notification;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.client.Minecraft;
import team.sdhq.eventBus.annotations.EventTarget;

import java.awt.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;

public class NotificationManager extends Manager {
    public Minecraft mc = Minecraft.getInstance();
    private final List<Notification> notifications = new ArrayList<>();
    private final int field39922 = 200, field39923 = 340, field39924 = 64, field39925 = 10, field39926 = 10, field39927 = 10;

    public void notifyModuleToggle(String moduleName, boolean enabled) {
        if (!this.isNotificationsEnabled()
                || !com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications.areToggleToastsEnabled()) {
            return;
        }

        this.send(new Notification(moduleName, enabled ? "Enabled" : "Disabled", 2500));
    }

    public void notifyConfigDownloaded(String name) {
        this.sendWhen(Notifications::areDownloadConfigToastsEnabled, "Download Config", "Downloaded " + quoted(name, "configuration") + ".");
    }

    public void notifyConfigDownloadFailed(String name, String reason) {
        this.sendWhen(Notifications::areDownloadConfigToastsEnabled, "Download Config",
                "Could not download " + quoted(name, "configuration") + ": " + failureReason(reason));
    }

    public void notifyConfigSaved(String name) {
        this.sendWhen(Notifications::areSaveConfigToastsEnabled, "Save Config", "Saved " + quoted(name, "configuration") + ".");
    }

    public void notifyConfigSaveFailed(String name, String reason) {
        this.sendWhen(Notifications::areSaveConfigToastsEnabled, "Save Config",
                "Could not save " + quoted(name, "configuration") + ": " + failureReason(reason));
    }

    public void notifyConfigRenamed(String oldName, String newName) {
        this.sendWhen(Notifications::areSaveConfigToastsEnabled, "Save Config",
                "Renamed " + quoted(oldName, "configuration") + " to " + quoted(newName, "configuration") + ".");
    }

    public void notifyConfigDeleted(String name) {
        this.sendWhen(Notifications::areDeleteConfigToastsEnabled, "Delete Config", "Deleted " + quoted(name, "configuration") + ".");
    }

    public void notifyConfigDeleteFailed(String name, String reason) {
        this.sendWhen(Notifications::areDeleteConfigToastsEnabled, "Delete Config",
                "Could not delete " + quoted(name, "configuration") + ": " + failureReason(reason));
    }

    /** Safe to call from a recording worker. Call only after a session was successfully created. */
    public void notifyRecordingStarted(String name) {
        this.sendWhen(Notifications::areStartRecordingToastsEnabled, "Start Recording", "Recording started: " + quoted(name, "recording") + ".");
    }

    /** Stopping capture does not imply that its writer has finished saving. */
    public void notifyRecordingStopped(String name) {
        this.sendWhen(Notifications::areStopRecordingToastsEnabled, "Stop Recording", "Recording stopped: " + quoted(name, "recording") + ". Saving…");
    }

    public void notifyRecordingStartFailed(String reason) {
        this.sendWhen(Notifications::areStartRecordingToastsEnabled, "Start Recording", "Could not start recording: " + failureReason(reason));
    }

    public void notifyRecordingStopFailed(String reason) {
        this.sendWhen(Notifications::areStopRecordingToastsEnabled, "Stop Recording", "Could not finish recording: " + failureReason(reason));
    }

    /** Unexpected capture/writer failures use the stop/save notification setting. */
    public void notifyRecordingFailed(String reason) {
        this.notifyRecordingStopFailed(reason);
    }

    private void sendWhen(BooleanSupplier enabled, String title, String description) {
        this.mc.execute(() -> {
            if (enabled.getAsBoolean()) {
                this.send(this.createNotification(title, description));
            }
        });
    }

    /** Keeps resource loading separate from queueing, settings and duplicate handling. */
    protected Notification createNotification(String title, String description) {
        return new Notification(title, description);
    }

    private static String quoted(String name, String fallback) {
        return name == null || name.isBlank() ? fallback : "“" + name + "”";
    }

    private static String failureReason(String reason) {
        return reason == null || reason.isBlank() ? "Please retry." : reason;
    }

    /** List mutation, duplicate merging and chat publication all happen on the client thread. */
    public void send(Notification notification) {
        if (notification == null) {
            return;
        }
        if (!this.mc.isOnExecutionThread()) {
            this.mc.execute(() -> this.send(notification));
            return;
        }
        if (!this.isNotificationsEnabled()
                || "Now Playing".equals(notification.title) && !this.isMusicNotificationEnabled()) {
            return;
        }
        for (Notification var5 : this.notifications) {
            if (var5.equals(notification)) {
                var5.time.setElapsedTime(Math.min(var5.time.getElapsedTime(), this.field39922 + 1));
                var5.desc = notification.desc;
                var5.field43610++;
                var5.icon = notification.icon;
                return;
            }
        }

        this.notifications.add(notification);
        ChatService.getInstance().publishClient(notification.title + ": " + notification.desc);
    }

    public float getAnimation(Notification var1) {
        float var4 = (float) Math.min(var1.time.getElapsedTime(), var1.showTime);
        if (!(var4 < (float) this.field39922 * 1.4F)) {
            return !(var4 > (float) var1.showTime - (float) this.field39922)
                    ? 1.0F
                    : QuadraticEasing.easeInQuad(((float) var1.showTime - var4) / (float) this.field39922, 0.0F, 1.0F, 1.0F);
        } else {
            return QuadraticEasing.easeOutQuad(var4 / ((float) this.field39922 * 1.4F), 0.0F, 1.0F, 1.0F);
        }
    }

    public float method31994(int var1) {
        float var4 = 0.0F;

        for (int var5 = 0; var5 < var1; var5++) {
            var4 += this.getAnimation(this.notifications.get(var5));
        }

        return var4 / (float) var1;
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.isNotificationsEnabled() || Minecraft.getInstance().gameSettings.hideGUI
                || !this.isBlurEnabled()) {
            return;
        }




        int cardWidth = this.field39923 - this.field39927;
        int cardHeight = this.field39924;
        for (int index = 0; index < this.notifications.size(); index++) {
            Notification notification = this.notifications.get(index);
            float animation = this.getAnimation(notification);
            int x = Minecraft.getInstance().getMainWindow().getWidth() - this.field39926
                    - (int) ((float) this.field39923 * animation * animation);
            int y = this.mc.getMainWindow().getHeight()
                    - this.field39924
                    - this.field39925
                    - index * (int) ((float) this.field39924 * this.method31994(index)
                    + (float) this.field39927 * this.method31994(index));
            BlurEngine.drawBlur(x, y, cardWidth, cardHeight);
        }
    }

    @EventTarget
    public void onRender(EventRender2DOffset event) {
        if (!this.isNotificationsEnabled() || Minecraft.getInstance().gameSettings.hideGUI) {
            return;
        }

        int cardWidth = this.field39923 - this.field39927;
        int cardHeight = this.field39924;
        boolean wantBlur = this.isBlurEnabled() && BlurEngine.frameBuff != null;






        if (wantBlur) {
            for (int index = 0; index < this.notifications.size(); index++) {
                Notification notification = this.notifications.get(index);
                float animation = this.getAnimation(notification);
                int x = Minecraft.getInstance().getMainWindow().getWidth() - this.field39926
                        - (int) ((float) this.field39923 * animation * animation);
                int y = this.mc.getMainWindow().getHeight()
                        - this.field39924
                        - this.field39925
                        - index * (int) ((float) this.field39924 * this.method31994(index)
                        + (float) this.field39927 * this.method31994(index));
                RenderUtil.drawSampledBlur(x, y, cardWidth, cardHeight);
            }
        }

        for (int index = 0; index < this.notifications.size(); index++) {
            Notification notif = this.notifications.get(index);
            float var6 = this.getAnimation(notif);
            int var7 = Minecraft.getInstance().getMainWindow().getWidth() - this.field39926 - (int) ((float) this.field39923 * var6 * var6);
            int var8 = this.mc.getMainWindow().getHeight()
                    - this.field39924
                    - this.field39925
                    - index * (int) ((float) this.field39924 * this.method31994(index) + (float) this.field39927 * this.method31994(index));
            float var9 = Math.min(1.0F, var6);


            float cardOpacity = wantBlur ? 0.52F : 0.93F;
            int var10 = new Color(0.14F, 0.14F, 0.14F, var9 * cardOpacity).getRGB();
            int var11 = new Color(0.0F, 0.0F, 0.0F, Math.min(var6 * 0.075F, 1.0F)).getRGB();
            int var12 = new Color(1.0F, 1.0F, 1.0F, var9).getRGB();
            float radius = this.isRoundedEnabled() ? 10.0F : 0.0F;
            RenderUtil.drawRoundedRect((float) var7, (float) var8, (float) this.field39923, (float) this.field39924, radius, var9);
            RenderUtil.drawRoundedRect((float) var7, (float) var8, (float) (var7 + this.field39923), (float) (var8 + this.field39924), var10);
            RenderUtil.drawRoundedRect((float) var7, (float) var8, (float) (var7 + this.field39923), (float) (var8 + 1), var11);
            RenderUtil.drawRoundedRect((float) var7, (float) (var8 + this.field39924 - 1), (float) (var7 + this.field39923), (float) (var8 + this.field39924), var11);
            RenderUtil.drawRoundedRect((float) var7, (float) (var8 + 1), (float) (var7 + 1), (float) (var8 + this.field39924 - 1), var11);
            RenderUtil.drawRoundedRect(
                    (float) (var7 + this.field39923 - 1), (float) (var8 + 1), (float) (var7 + this.field39923), (float) (var8 + this.field39924 - 1), var11
            );
            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont20, (float) (var7 + this.field39924 + this.field39927 - 2), (float) (var8 + this.field39927), notif.title, var12
            );
            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont14,
                    (float) (var7 + this.field39924 + this.field39927 - 2),
                    (float) (var8 + this.field39927 + ResourceRegistry.JelloLightFont20.getHeight(notif.title)),
                    notif.desc,
                    var12
            );
            RenderUtil.restoreScissor();
            RenderUtil.drawImage(
                    (float) (var7 + this.field39927 / 2),
                    (float) (var8 + this.field39927 / 2),
                    (float) (this.field39924 - this.field39927),
                    (float) (this.field39924 - this.field39927),
                    notif.icon
            );
        }
    }

    @EventTarget
    public void onTick(EventUpdate var1) {
        if (!this.isNotificationsEnabled()) {
            this.notifications.clear();
            return;
        }

        Iterator var4 = this.notifications.iterator();

        while (var4.hasNext()) {
            Notification var5 = (Notification) var4.next();
            if (var5.time.getElapsedTime() > (long) var5.showTime) {
                var4.remove();
            }
        }
    }

    private void method31998() {
        for (int var3 = 0; var3 < this.notifications.size(); var3++) {
            Notification var4 = this.notifications.get(var3);
            float var5 = this.getAnimation(var4);
            int var6 = Minecraft.getInstance().getMainWindow().getWidth() - this.field39926 - (int) ((float) this.field39923 * var5 * var5);
            int var7 = this.mc.getMainWindow().getHeight()
                    - this.field39924
                    - this.field39925
                    - var3 * (int) ((float) this.field39924 * this.method31994(var3) + (float) this.field39927 * this.method31994(var3));

            for (int var8 = 0; var8 < 3; var8++) {
                var4.field43608[var8] = RenderUtil.getColorFromScreen(var6 + this.field39923 / 3 * var8, var7, var4.field43608[var8]);
                var4.field43609[var8] = RenderUtil.getColorFromScreen(var6 + this.field39923 / 3 * var8, var7 + this.field39924, var4.field43609[var8]);
            }
        }
    }

    private boolean isMusicNotificationEnabled() {
        return com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications.areMusicToastsEnabled();
    }

    private boolean isNotificationsEnabled() {
        return Client.getInstance().clientMode == com.mentalfrostbyte.jello.util.client.ClientMode.JELLO
                && com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications.areToastsEnabled();
    }

    private boolean isRoundedEnabled() {
        try {
            com.mentalfrostbyte.jello.module.Module module = Client.getInstance().moduleManager
                    .getModuleByClass(com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications.class);
            return module == null || ((com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications) module).isRoundedEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isBlurEnabled() {
        try {
            com.mentalfrostbyte.jello.module.Module module = Client.getInstance().moduleManager
                    .getModuleByClass(com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications.class);
            return module != null && ((com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications) module).isBlurEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    public void clear() {
        if (!this.mc.isOnExecutionThread()) {
            this.mc.execute(this::clear);
            return;
        }
        this.notifications.clear();
    }

    public boolean isRenderingNotification() {
        for (Notification notification : this.notifications) {
            if (this.getAnimation(notification) > 0) {
                return true;
            }
        }
        return false;
    }
}

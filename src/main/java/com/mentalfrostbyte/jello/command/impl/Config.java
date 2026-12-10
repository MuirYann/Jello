package com.mentalfrostbyte.jello.command.impl;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.command.Command;
import com.mentalfrostbyte.jello.managers.ProfileManager;
import com.mentalfrostbyte.jello.managers.NotificationManager;
import com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications;
import com.mentalfrostbyte.jello.managers.util.command.ChatCommandArguments;
import com.mentalfrostbyte.jello.managers.util.command.ChatCommandExecutor;
import com.mentalfrostbyte.jello.managers.util.command.CommandException;
import com.mentalfrostbyte.jello.managers.util.command.CommandType;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.util.client.ClientMode;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

public class Config extends Command {
    private final Set<String> saveCommands = Set.of("add", "create", "new", "save");
    private final Set<String> deleteCommands = Set.of("remove", "delete", "del", "rem");

    public Config() {
        super("config", "Manage configs", "configs", "profiles", "profile");
        this.registerSubCommands("load", "save", "remove", "list");
    }

    @Override
    public void run(String alias, ChatCommandArguments[] args, ChatCommandExecutor executor) throws CommandException {
        if (args.length == 0 || args[0].getCommandType() != CommandType.TEXT) {
            throw new CommandException();
        }
        if (args.length > 2) {
            throw new CommandException("Too many arguments");
        }
        ProfileManager manager = Client.getInstance().moduleManager.getConfigurationManager();
        String action = args[0].getArguments().toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            executor.send("§l" + manager.getAllConfigs().size() + " " + this.getConfigOrProfileName() + " :");
            for (Profile profile : manager.getAllConfigs()) {
                boolean current = manager.getCurrentConfig() == profile;
                if (Client.getInstance().clientMode != ClientMode.CLASSIC || !current) {
                    executor.send((current ? "§n" : "") + profile.profileName);
                }
            }
            return;
        }
        if (!action.equals("load") && !this.saveCommands.contains(action) && !this.deleteCommands.contains(action)) {
            throw new CommandException();
        }
        if (args.length != 2) {
            String verb = this.saveCommands.contains(action) ? "save" : this.deleteCommands.contains(action) ? "remove" : "load";
            executor.send("Usage : .config " + verb + " <name>");
            return;
        }
        String name = args[1].getArguments();
        try {
            Profile selected = manager.getConfigByName(name);
            if (this.saveCommands.contains(action)) {
                if (selected == null) {
                    manager.saveCurrentAs(name);
                } else {
                    // Preserve .config save <name> replacement without deleting its old file first.
                    manager.overwriteWithCurrent(selected);
                }
                this.feedback(executor, Notifications.areSaveConfigToastsEnabled(),
                        notifications -> notifications.notifyConfigSaved(name), "Saved " + this.getConfigOrProfileName());
            } else if (this.deleteCommands.contains(action)) {
                if (selected == null) {
                    this.feedback(executor, Notifications.areDeleteConfigToastsEnabled(),
                            notifications -> notifications.notifyConfigDeleteFailed(name, "Configuration not found."),
                            this.getConfigOrProfileName() + " not found!");
                } else if (manager.removeConfig(name)) {
                    this.feedback(executor, Notifications.areDeleteConfigToastsEnabled(),
                            notifications -> notifications.notifyConfigDeleted(name), "Removed " + this.getConfigOrProfileName());
                } else {
                    String reason = "The last configuration and Classic cannot be removed.";
                    this.feedback(executor, Notifications.areDeleteConfigToastsEnabled(),
                            notifications -> notifications.notifyConfigDeleteFailed(name, reason), reason);
                }
            } else if (selected == null) {
                executor.send(this.getConfigOrProfileName() + " not found!");
            } else {
                manager.loadConfig(selected);
                executor.send(this.getConfigOrProfileName() + " was loaded!");
            }
        } catch (IOException | RuntimeException e) {
            Client.logger.warn("Configuration command failed", e);
            String message = "§cUnable to " + action + " config: " + e.getMessage();
            if (this.saveCommands.contains(action)) {
                this.feedback(executor, Notifications.areSaveConfigToastsEnabled(),
                        notifications -> notifications.notifyConfigSaveFailed(name, e.getMessage()), message);
            } else if (this.deleteCommands.contains(action)) {
                this.feedback(executor, Notifications.areDeleteConfigToastsEnabled(),
                        notifications -> notifications.notifyConfigDeleteFailed(name, e.getMessage()), message);
            } else {
                executor.send(message);
            }
        }
    }

    private void feedback(ChatCommandExecutor executor, boolean categoryEnabled,
                          Consumer<NotificationManager> notification, String fallback) {
        NotificationManager manager = Client.getInstance().notificationManager;
        if (manager != null && Client.getInstance().clientMode == ClientMode.JELLO
                && Notifications.areToastsEnabled() && categoryEnabled) {
            // send(Notification) already publishes the result to client chat once.
            notification.accept(manager);
        } else {
            executor.send(fallback);
        }
    }

    public String getConfigOrProfileName() {
        return Client.getInstance().clientMode == ClientMode.JELLO ? "Profile" : "Config";
    }
}

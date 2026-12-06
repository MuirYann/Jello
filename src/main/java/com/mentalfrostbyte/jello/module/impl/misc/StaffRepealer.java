package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.util.game.MinecraftUtil;
import com.mentalfrostbyte.jello.util.game.player.ServerUtil;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class StaffRepealer extends Module {
    private static final long CHECK_DELAY_MS = 2000L;
    private final List<SPlayerListItemPacket.AddPlayerData> pendingEntries = new ArrayList<>();
    private long checkAfter;

    public StaffRepealer() {
        super(ModuleCategory.MISC, "StaffRepealer", "Repeals hypixel's staff ban laws with a simple rage quit!");
    }

    @Override
    public void onEnable() {
        pendingEntries.clear();
        checkAfter = 0L;
    }

    @Override
    public void onDisable() {
        pendingEntries.clear();
        checkAfter = 0L;
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }

        if (ServerUtil.isHypixel() && mc.gameSettings != null) {
            mc.gameSettings.sendSettingsToServer();
        }

        if (checkAfter == 0L || System.currentTimeMillis() < checkAfter) {
            return;
        }

        for (SPlayerListItemPacket.AddPlayerData entry : pendingEntries) {
            boolean missing = mc.world.getPlayerByUuid(entry.getProfile().getId()) == null;
            if (missing && entry.getGameMode() != null) {
                MinecraftUtil.addChatMessage("Detected an anomaly " + entry + entry.getProfile());
            }
        }
        pendingEntries.clear();
        checkAfter = 0L;
    }

    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (!this.isEnabled() || !(event.packet instanceof SPlayerListItemPacket listItemPacket)) {
            return;
        }

        // Packet callbacks may be delivered from a network thread; defer shared world access to the client thread.
        List<SPlayerListItemPacket.AddPlayerData> entries = new ArrayList<>(listItemPacket.getEntries());
        mc.execute(() -> {
            if (this.isEnabled()) {
                pendingEntries.addAll(entries);
                checkAfter = System.currentTimeMillis() + CHECK_DELAY_MS;
            }
        });
    }
}

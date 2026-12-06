package com.mentalfrostbyte.jello.gui.base;

import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import de.florianmichael.vialoadingbase.ViaLoadingBase;

public class JelloPortal {
    public static ProtocolVersion getVersion() {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        if (minecraft != null && minecraft.getConnection() != null) {
            return minecraft.getConnection().getNetworkManager().getTargetProtocolVersion();
        }
        ViaLoadingBase loadingBase = ViaLoadingBase.getInstance();
        return loadingBase == null ? ProtocolVersion.v1_16_4 : loadingBase.getTargetVersion();
    }
}

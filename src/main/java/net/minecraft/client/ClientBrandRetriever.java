package net.minecraft.client;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.impl.misc.FakeForge;

public class ClientBrandRetriever
{
    // MODIFICATION BEGIN: spoofing
    public static String getClientModName() {
        if (Client.getInstance().moduleManager == null) {
            return "vanilla";
        }
        com.mentalfrostbyte.jello.module.Module fakeForge =
                Client.getInstance().moduleManager.getModuleByClass(FakeForge.class);
        return fakeForge != null && fakeForge.isEnabled()
                ? fakeForge.getStringSettingValueByName("Client Brand")
                : "vanilla";
    }
    // MODIFICATION END
}

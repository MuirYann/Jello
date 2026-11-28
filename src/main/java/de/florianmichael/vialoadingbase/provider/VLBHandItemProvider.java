/*
 * This file is part of ViaLoadingBase - https://github.com/FlorianMichael/ViaLoadingBase
 * Copyright (C) 2020-2024 FlorianMichael/EnZaXD <florian.michael07@gmail.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package de.florianmichael.vialoadingbase.provider;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.DataItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.protocols.v1_8to1_9.provider.HandItemProvider;
import com.viaversion.viaversion.protocols.v1_8to1_9.storage.InventoryTracker;
import net.minecraft.client.Minecraft;

public class VLBHandItemProvider extends HandItemProvider {

    @Override
    public Item getHandItem(UserConnection connection) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return null;
        }

        InventoryTracker inventoryTracker = connection.get(InventoryTracker.class);
        if (inventoryTracker == null) {
            return null;
        }

        short hotbarSlot = (short) (36 + minecraft.player.inventory.currentItem);
        int itemId = inventoryTracker.getItemId(0, hotbarSlot);
        if (itemId == 0) {
            return null;
        }

        return new DataItem(itemId, (byte) 1, (short) 0, null);
    }
}

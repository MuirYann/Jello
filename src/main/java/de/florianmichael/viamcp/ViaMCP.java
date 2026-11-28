/*
 * This file is part of ViaMCP - https://github.com/FlorianMichael/ViaMCP
 * Copyright (C) 2020-2024 FlorianMichael/EnZaXD <florian.michael07@gmail.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package de.florianmichael.viamcp;

import com.viaversion.viabackwards.protocol.v1_17to1_16_4.Protocol1_17To1_16_4;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.item.DataItem;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v1_16_1to1_16_2.packet.ClientboundPackets1_16_2;
import com.viaversion.viaversion.protocols.v1_16_1to1_16_2.packet.ServerboundPackets1_16_2;
import com.viaversion.viaversion.protocols.v1_16_4to1_17.packet.ClientboundPackets1_17;
import com.viaversion.viaversion.protocols.v1_16_4to1_17.packet.ServerboundPackets1_17;
import com.viaversion.viaversion.protocols.v1_8to1_9.packet.ServerboundPackets1_8;
import com.viaversion.viaversion.protocols.v1_8to1_9.packet.ServerboundPackets1_9;
import com.viaversion.viarewind.protocol.v1_9to1_8.Protocol1_9To1_8;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v1_20to1_20_2.packet.ServerboundConfigurationPackets1_20_2;
import com.viaversion.viaversion.protocols.v1_20_2to1_20_3.Protocol1_20_2To1_20_3;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.util.SharedConstants;

import java.io.File;
import java.util.List;

public class ViaMCP {
    public final static int NATIVE_VERSION = SharedConstants.getNativeVersion();
    public static ViaMCP INSTANCE;

    public UserConnection user;
    private UserConnection hypixelLoginUser;

    public static void create() {
        INSTANCE = new ViaMCP();
    }

    public ViaMCP() {
        ViaLoadingBase.ViaLoadingBaseBuilder.create().runDirectory(new File("ViaMCP")).nativeVersion(NATIVE_VERSION).onProtocolReload(protocolVersion -> {}).build();
        fixBlockPlacementItem();
        fixTransactions();
        fixHypixelLogin();
    }

    private void fixBlockPlacementItem() {
        final Protocol1_9To1_8 protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_9To1_8.class);
        // Single handler: reads 1.8 C08 fields, rewrites in proper 1.9 format.
        // face=255 -> USE_ITEM (blocking/eating), else -> USE_ITEM_ON (block placement).
        protocol.registerServerbound(ServerboundPackets1_8.USE_ITEM_ON, ServerboundPackets1_9.USE_ITEM_ON, wrapper -> {
            wrapper.resetReader();
            BlockPosition pos = wrapper.read(Types.BLOCK_POSITION1_8);
            int face = wrapper.read(Types.UNSIGNED_BYTE);
            wrapper.read(Types.ITEM1_8);
            int cursorX = wrapper.read(Types.UNSIGNED_BYTE);
            int cursorY = wrapper.read(Types.UNSIGNED_BYTE);
            int cursorZ = wrapper.read(Types.UNSIGNED_BYTE);

            wrapper.clearInputBuffer();
            if (face == 255) {
                wrapper.setPacketType(ServerboundPackets1_9.USE_ITEM);
                wrapper.write(Types.VAR_INT, 0);
            } else {
                wrapper.setPacketType(ServerboundPackets1_9.USE_ITEM_ON);
                wrapper.write(Types.VAR_INT, 0);
                wrapper.write(Types.BLOCK_POSITION1_8, pos);
                wrapper.write(Types.VAR_INT, face);
                wrapper.write(Types.FLOAT, cursorX / 16.0F);
                wrapper.write(Types.FLOAT, cursorY / 16.0F);
                wrapper.write(Types.FLOAT, cursorZ / 16.0F);
                wrapper.write(Types.BOOLEAN, false);
            }
        }, true);
    }

    private void fixTransactions() {
        final Protocol1_17To1_16_4 protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_17To1_16_4.class);
        protocol.registerClientbound(ClientboundPackets1_17.PING, ClientboundPackets1_16_2.CONTAINER_ACK, wrapper -> {}, true);
        protocol.registerServerbound(ServerboundPackets1_16_2.CONTAINER_ACK, ServerboundPackets1_17.PONG, wrapper -> {}, true);
    }

    public void fixHypixelLogin() {
        if (this.user == null) {
            return;
        }

        // Hypixel only allows 1.21.4+ clients to login; fake the brand + client information during configuration.
        if (!ViaLoadingBase.getInstance().getTargetVersion().newerThanOrEqualTo(ProtocolVersion.v1_21_4)) {
            return;
        }

        if (this.hypixelLoginUser == this.user) {
            return;
        }

        if (!this.user.isActive()) {
            return;
        }

        try {
            PacketWrapperImpl packet = (PacketWrapperImpl) PacketWrapper.create(ServerboundConfigurationPackets1_20_2.CUSTOM_PAYLOAD, this.user);
            packet.write(Types.STRING, "minecraft:brand");
            packet.write(Types.STRING, "vanilla");
            sendConfigPacket(packet);

            PacketWrapperImpl packetInfo = (PacketWrapperImpl) PacketWrapper.create(ServerboundConfigurationPackets1_20_2.CLIENT_INFORMATION, this.user);
            packetInfo.write(Types.STRING, Minecraft.getInstance().gameSettings.language.toLowerCase());
            packetInfo.write(Types.BYTE, (byte) Minecraft.getInstance().gameSettings.renderDistanceChunks);
            packetInfo.write(Types.VAR_INT, Minecraft.getInstance().gameSettings.chatVisibility.ordinal());
            packetInfo.write(Types.BOOLEAN, Minecraft.getInstance().gameSettings.chatColor);

            int modelParts = 0;
            for (PlayerModelPart parts : Minecraft.getInstance().gameSettings.getModelParts()) {
                modelParts |= parts.getPartMask();
            }

            packetInfo.write(Types.UNSIGNED_BYTE, (short) modelParts);
            packetInfo.write(Types.VAR_INT, 1);
            packetInfo.write(Types.BOOLEAN, true);
            packetInfo.write(Types.BOOLEAN, true);
            sendConfigPacket(packetInfo);

            this.hypixelLoginUser = this.user;
        } catch (Exception ignored) {
        }
    }

    private void sendConfigPacket(PacketWrapperImpl packet) throws Exception {
        Class<? extends Protocol> protocolClass = Protocol1_20_2To1_20_3.class;
        try {
            List<Protocol> pipeline = this.user.getProtocolInfo().getPipeline().pipes();
            for (Protocol protocol : pipeline) {
                if ("Protocol1_20_2To1_20_3".equals(protocol.getClass().getSimpleName())) {
                    protocolClass = protocol.getClass();
                    break;
                }
            }
        } catch (Exception ignored) {
        }

        packet.sendToServer(protocolClass);
    }
}

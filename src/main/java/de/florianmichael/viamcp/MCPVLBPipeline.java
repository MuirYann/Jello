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

import com.viaversion.viaversion.api.connection.UserConnection;
import com.mentalfrostbyte.jello.util.game.world.ChunkDataInterceptor;
import de.florianmichael.vialoadingbase.netty.VLBPipeline;
import de.florianmichael.vialoadingbase.netty.event.CompressionReorderEvent;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;

public class MCPVLBPipeline extends VLBPipeline {

    public MCPVLBPipeline(UserConnection user) {
        super(user);
        if (ViaMCP.INSTANCE != null) {
            ViaMCP.INSTANCE.user = user;
        }
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) throws Exception {
        super.handlerAdded(ctx);
        installChunkInterceptor(ctx);
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object event) throws Exception {
        super.userEventTriggered(ctx, event);
        if (event instanceof CompressionReorderEvent) {
            installChunkInterceptor(ctx);
        }
    }

    /** The observer must see decompressed server bytes, but run before Via transforms them. */
    private void installChunkInterceptor(ChannelHandlerContext ctx) {
        if (ctx.pipeline().get(VIA_DECODER_HANDLER_NAME) == null) return;
        ChannelHandler handler = ctx.pipeline().get(ChunkDataInterceptor.HANDLER_NAME);
        if (handler != null) ctx.pipeline().remove(handler);
        String decompressor = getDecompressionHandlerName();
        if (decompressor != null && ctx.pipeline().get(decompressor) != null) {
            ctx.pipeline().addAfter(decompressor, ChunkDataInterceptor.HANDLER_NAME,
                    new ChunkDataInterceptor(getUser()));
        } else {
            ctx.pipeline().addBefore(VIA_DECODER_HANDLER_NAME, ChunkDataInterceptor.HANDLER_NAME,
                    new ChunkDataInterceptor(getUser()));
        }
    }

    @Override
    public String getDecoderHandlerName() {
        return "decoder";
    }

    @Override
    public String getEncoderHandlerName() {
        return "encoder";
    }

    @Override
    public String getDecompressionHandlerName() {
        return "decompress";
    }

    @Override
    public String getCompressionHandlerName() {
        return "compress";
    }
}

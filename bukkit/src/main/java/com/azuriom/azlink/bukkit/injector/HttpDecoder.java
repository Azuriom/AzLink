package com.azuriom.azlink.bukkit.injector;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.http.server.HttpHandler;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.timeout.ReadTimeoutHandler;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * This file is based on JSONAPI by Alec Gorge, under the MIT license.
 *
 * https://github.com/alecgorge/jsonapi/blob/master/src/main/java/com/alecgorge/minecraft/jsonapi/packets/netty/JSONAPIChannelDecoder.java
 */
public class HttpDecoder extends ByteToMessageDecoder {

    private final AzLinkPlugin plugin;

    public HttpDecoder(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        if (!in.isReadable()) {
            return;
        }

        int magic1 = in.getUnsignedByte(in.readerIndex());
        boolean mayBeHttp = magic1 == 'G' || magic1 == 'P';

        // Use 4 bytes to detect HTTP, but don't wait for more bytes if the first one already
        // isn't HTTP, as legacy server list pings can be shorter (e.g. 0xFE 0x01)
        if (mayBeHttp && in.readableBytes() < 4) {
            return;
        }

        in.retain(2);

        ChannelPipeline pipeline = ctx.channel().pipeline();

        if (!mayBeHttp || !isHttp(in)) {
            try {
                pipeline.remove(this);
            } catch (NoSuchElementException e) {
                // probably okay, it just needs to be off
            }

            in.release();
            in.release();

            return;
        }

        ByteBuf copy = in.copy();
        ctx.channel().config().setOption(ChannelOption.TCP_NODELAY, true);

        try {
            while (pipeline.removeLast() != null);
        } catch (NoSuchElementException e) {
            // ignore
        }

        // Minecraft's timeout handler was removed above
        pipeline.addLast("timeout", new ReadTimeoutHandler(30));
        pipeline.addLast("codec-http", new HttpServerCodec());
        pipeline.addLast("aggregator", new HttpObjectAggregator(65536));
        pipeline.addLast("handler", new HttpHandler(this.plugin));

        pipeline.fireChannelRead(copy);
        in.release();
        in.release();
    }

    private boolean isHttp(ByteBuf in) {
        int magic1 = in.getUnsignedByte(in.readerIndex());
        int magic2 = in.getUnsignedByte(in.readerIndex() + 1);
        int magic3 = in.getUnsignedByte(in.readerIndex() + 2);
        int magic4 = in.getUnsignedByte(in.readerIndex() + 3);

        return magic1 == 'G' && magic2 == 'E' && magic3 == 'T' && magic4 == ' ' || // GET
                magic1 == 'P' && magic2 == 'O' && magic3 == 'S' && magic4 == 'T'; // POST
    }
}

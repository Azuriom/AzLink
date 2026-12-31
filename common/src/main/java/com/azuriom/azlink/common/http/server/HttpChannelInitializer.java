package com.azuriom.azlink.common.http.server;

import com.azuriom.azlink.common.AzLinkPlugin;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequestDecoder;
import io.netty.handler.codec.http.HttpResponseEncoder;
import io.netty.handler.timeout.ReadTimeoutHandler;

public class HttpChannelInitializer extends ChannelInitializer<SocketChannel> {

    private final AzLinkPlugin plugin;

    public HttpChannelInitializer(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    protected void initChannel(SocketChannel channel) {
        ChannelPipeline pipeline = channel.pipeline();
        pipeline.addLast("timeout", new ReadTimeoutHandler(30));
        pipeline.addLast("decoder", new HttpRequestDecoder());
        // The encoder must be before the aggregator, as it can send responses
        pipeline.addLast("encoder", new HttpResponseEncoder());
        // Request content isn't used, so no need to accept large requests
        pipeline.addLast("aggregator", new HttpObjectAggregator(64 * 1024));
        pipeline.addLast("handler", new HttpHandler(this.plugin));
    }
}

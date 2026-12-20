package com.viaversion.viaversion.fake;

import io.netty.channel.ChannelInboundHandlerAdapter;

/**
 * Test double for a ViaVersion codec handler, which exposes its user connection through {@code connection()}.
 */
public final class FakeViaHandler extends ChannelInboundHandlerAdapter {

    private final Connection connection;

    public FakeViaHandler(int clientProtocol, int serverProtocol) {
        this.connection = new Connection(new ProtocolInfo(clientProtocol, serverProtocol));
    }

    public Connection connection() {
        return connection;
    }

    public record Connection(ProtocolInfo protocolInfo) {
        public ProtocolInfo getProtocolInfo() {
            return protocolInfo;
        }
    }

    public record ProtocolInfo(int clientProtocol, int serverProtocol) {
        public int getProtocolVersion() {
            return clientProtocol;
        }

        public int getServerProtocolVersion() {
            return serverProtocol;
        }
    }
}

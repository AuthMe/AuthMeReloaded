package fr.xephi.authme.premium.packetevents;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Looks up the protocol version a client really speaks when ViaVersion translates the connection.
 * <p>
 * ViaVersion rewrites the handshake to the server's protocol version, so PacketEvents reports the server's
 * version for a client on another version. The 26.4+ key exchange mixes the protocol version into the keys
 * and the signature, which must use the version of the client itself.
 * <p>
 * ViaVersion only registers a connection with its connection manager once the login succeeds, so the
 * connection is taken from ViaVersion's codec handlers in the channel pipeline, which expose it through
 * {@code connection()} from the start. ViaVersion is accessed through reflection so that it stays an
 * optional dependency.
 */
final class ViaProtocolLookup {

    private static final String VIA_PACKAGE = "com.viaversion.";

    private ViaProtocolLookup() {
    }

    /**
     * Returns the protocol version of the client on the given channel as known to ViaVersion.
     *
     * @param channel the netty channel of the connection
     * @return the client protocol version, or empty if ViaVersion is absent or does not handle the channel
     */
    static OptionalInt clientProtocolVersion(Object channel) {
        try {
            Object connection = findViaConnection(channel);
            if (connection != null) {
                Object version = invoke(invoke(connection, "getProtocolInfo"), "getProtocolVersion");
                if (version instanceof Integer protocol && protocol > 0) {
                    return OptionalInt.of(protocol);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // ViaVersion's API changed: fall back to the version PacketEvents reports
        }
        return OptionalInt.empty();
    }

    /**
     * Describes what ViaVersion knows about the channel, for diagnostics.
     *
     * @param channel the netty channel of the connection
     * @return a short description, including the error if the lookup failed
     */
    static String describe(Object channel) {
        try {
            Object connection = findViaConnection(channel);
            if (connection == null) {
                return "no ViaVersion handler on the channel";
            }
            Object protocolInfo = invoke(connection, "getProtocolInfo");
            return "Via client=" + invoke(protocolInfo, "getProtocolVersion")
                + ", server=" + invoke(protocolInfo, "getServerProtocolVersion");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return "Via lookup failed: " + cause;
        }
    }

    private static Object findViaConnection(Object channel) throws ReflectiveOperationException {
        if (!(channel instanceof Channel nettyChannel)) {
            return null;
        }
        for (Map.Entry<String, ChannelHandler> entry : nettyChannel.pipeline()) {
            ChannelHandler handler = entry.getValue();
            if (!handler.getClass().getName().startsWith(VIA_PACKAGE)) {
                continue;
            }
            Method connectionMethod = findNoArgMethod(handler.getClass(), "connection");
            if (connectionMethod != null) {
                connectionMethod.setAccessible(true);
                Object connection = connectionMethod.invoke(handler);
                if (connection != null) {
                    return connection;
                }
            }
        }
        return null;
    }

    private static Method findNoArgMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Object invoke(Object target, String methodName) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(methodName);
        method.setAccessible(true);
        return method.invoke(target);
    }
}

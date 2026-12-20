package fr.xephi.authme.premium.packetevents;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.crypto.SignatureData;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientEncryptionResponse;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientLoginStart;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerEncryptionRequest;
import fr.xephi.authme.premium.MojangSessionClient;
import fr.xephi.authme.premium.PremiumHandshake;
import fr.xephi.authme.premium.PremiumHandshake.LegacySession;
import fr.xephi.authme.premium.PremiumHandshake.PendingLogin;
import fr.xephi.authme.premium.PremiumLoginHandler;
import fr.xephi.authme.premium.SessionKeyExchange.SessionKeys;
import fr.xephi.authme.premium.packetevents.KeyExchangePackets.ClientKeyResponse;
import io.netty.channel.ChannelPipeline;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Verifies the Mojang session of players on an offline-mode server or proxy by running the login encryption
 * handshake itself, then lets the platform process the login as usual.
 *
 * <ol>
 *   <li>{@code LOGIN_START} is left untouched if {@link PremiumLoginHandler#requiresVerification} is already
 *       known to be false. Otherwise it is cancelled, then re-injected unchanged or answered with an encryption
 *       request once the check completes.</li>
 *   <li>Before Minecraft 26.4 the RSA-encrypted shared secret is decrypted and encryption is enabled at once.
 *       From 26.4 the X25519 key exchange is verified and encryption is enabled once the client acknowledges
 *       {@code APPLY_OPTIONS}.</li>
 *   <li>Mojang's {@code hasJoined} endpoint is queried on a bounded pool, the result is passed to
 *       {@link PremiumLoginHandler#onVerificationCompleted} and {@code LOGIN_START} is re-injected.</li>
 * </ol>
 *
 * <p>Handshake errors and a saturated lookup pool close the connection; a failed Mojang check lets the login
 * continue without premium verification.</p>
 */
public class PremiumVerificationPacketListener extends PacketListenerAbstract {

    private static final Pattern VALID_USERNAME = Pattern.compile("^[a-zA-Z0-9_]{2,16}$");
    private static final int KEY_EXCHANGE_PROTOCOL_VERSION = 778;
    private static final String[] DECRYPT_ANCHORS = {"splitter", "frame-decoder"};
    private static final String[] ENCRYPT_ANCHORS = {"prepender", "frame-prepender-compress"};
    private static final String DECRYPT_HANDLER = "authme-decrypt";
    private static final String ENCRYPT_HANDLER = "authme-encrypt";
    private static final int PROTOCOL_RETRY_RANGE = 8;
    private static final int LOOKUP_THREADS = 4;
    private static final int LOOKUP_QUEUE_CAPACITY = 32;

    private final PremiumLoginHandler handler;
    private final PremiumHandshake<LoginStart> handshake = new PremiumHandshake<>();
    private final MojangSessionClient sessionClient;
    private final ThreadPoolExecutor lookupExecutor;
    private final Consumer<String> warningLogger;

    /**
     * Constructor.
     *
     * @param handler       platform-specific decisions and callbacks
     * @param sessionClient the Mojang session client
     * @param warningLogger logger for warnings
     */
    public PremiumVerificationPacketListener(PremiumLoginHandler handler, MojangSessionClient sessionClient,
                                             Consumer<String> warningLogger) {
        this.handler = handler;
        this.sessionClient = sessionClient;
        this.warningLogger = warningLogger;
        this.lookupExecutor = new ThreadPoolExecutor(LOOKUP_THREADS, LOOKUP_THREADS, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(LOOKUP_QUEUE_CAPACITY), runnable -> {
                Thread thread = new Thread(runnable, "authme-premium-lookup");
                thread.setDaemon(true);
                return thread;
            });
        this.lookupExecutor.allowCoreThreadTimeOut(true);
    }

    /** Stops the Mojang lookup threads. To call once the listener is unregistered. */
    public void shutdown() {
        lookupExecutor.shutdownNow();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!(event.getPacketType() instanceof PacketType.Login.Client)) {
            return;
        }
        User user = event.getUser();
        try {
            if (event.getPacketType() == PacketType.Login.Client.LOGIN_START) {
                handleLoginStart(event, user);
            } else if (event.getPacketType() == PacketType.Login.Client.ENCRYPTION_RESPONSE) {
                handleEncryptionResponse(event, user);
            } else {
                PendingLogin<LoginStart> login = handshake.get(connectionKey(user));
                if (login != null && login.usesKeyExchange() && KeyExchangePackets.isOptionsApplied(event)) {
                    handleOptionsApplied(event, user, login.username());
                }
            }
        } catch (RuntimeException e) {
            fail(user, "Unhandled error: " + e);
        }
    }

    private void handleLoginStart(PacketReceiveEvent event, User user) {
        WrapperLoginClientLoginStart wrapper = new WrapperLoginClientLoginStart(event);
        String username = wrapper.getUsername();
        if (username == null || !VALID_USERNAME.matcher(username).matches()) {
            return;
        }
        CompletableFuture<Boolean> check = handler.requiresVerification(username);
        if (check.isDone() && !check.isCompletedExceptionally() && !check.join()) {
            return;
        }
        LoginStart loginStart = new LoginStart(user.getClientVersion(), wrapper.getPlayerUUID().orElse(null),
            wrapper.getSignatureData().orElse(null));
        boolean keyExchange = event.getServerVersion().getProtocolVersion() >= KEY_EXCHANGE_PROTOCOL_VERSION;
        event.setCancelled(true);

        check.whenComplete((required, error) -> {
            try {
                if (error != null) {
                    fail(user, username, "Premium check failed: " + error);
                } else if (required) {
                    startVerification(user, username, loginStart, keyExchange);
                } else {
                    resumeLogin(user, username, loginStart);
                }
            } catch (RuntimeException e) {
                fail(user, username, "Unhandled error: " + e);
            }
        });
    }

    private void startVerification(User user, String username, LoginStart loginStart, boolean keyExchange) {
        handler.onVerificationStarted(username);
        PendingLogin<LoginStart> login = handshake.start(connectionKey(user), username, loginStart, keyExchange);
        if (keyExchange) {
            KeyExchangePackets.sendEncryptionRequest(user, login.salt(), PremiumHandshake.KEY_EXCHANGE_SERVER_ID,
                login.keyPair().getPublic().getEncoded());
        } else {
            user.sendPacket(new WrapperLoginServerEncryptionRequest(
                "", handshake.getRsaPublicKey(), login.verifyToken(), true));
        }
    }

    private void handleEncryptionResponse(PacketReceiveEvent event, User user) {
        String connectionKey = connectionKey(user);
        PendingLogin<LoginStart> login = handshake.get(connectionKey);
        if (login == null) {
            return;
        }
        event.setCancelled(true);
        if (login.usesKeyExchange()) {
            handleKeyExchangeResponse(event, user, connectionKey, login);
        } else {
            handleRsaResponse(event, user, connectionKey, login);
        }
    }

    private void handleRsaResponse(PacketReceiveEvent event, User user, String connectionKey,
                                   PendingLogin<LoginStart> login) {
        WrapperLoginClientEncryptionResponse wrapper = new WrapperLoginClientEncryptionResponse(event);
        byte[] encryptedSharedSecret = wrapper.getEncryptedSharedSecret().clone();
        byte[] encryptedVerifyToken = wrapper.getEncryptedVerifyToken().map(byte[]::clone).orElse(null);

        LegacySession session;
        try {
            session = handshake.completeLegacy(connectionKey, encryptedSharedSecret, encryptedVerifyToken);
        } catch (GeneralSecurityException e) {
            fail(user, login.username(), "RSA handshake failed: " + e.getMessage());
            return;
        }
        SecretKeySpec key = new SecretKeySpec(session.sharedSecret(), "AES");
        if (!enableEncryption(user, key, session.sharedSecret(), key, session.sharedSecret())) {
            fail(user, login.username(), "Could not enable encryption");
            return;
        }

        if (session.serverId() == null) {
            warningLogger.accept("Player '" + login.username() + "' signed the nonce instead of returning the "
                + "verify token; continuing the login without premium verification");
            handler.onVerificationCompleted(login.username(), Optional.empty());
            resumeLogin(user, login.username(), login.loginStart());
            return;
        }
        runLookup(user, login.username(), () -> {
            verifySession(login.username(), session.serverId());
            resumeLogin(user, login.username(), login.loginStart());
        });
    }

    private void handleKeyExchangeResponse(PacketReceiveEvent event, User user, String connectionKey,
                                           PendingLogin<LoginStart> login) {
        ClientKeyResponse response = KeyExchangePackets.readEncryptionResponse(event);
        int expectedProtocol = clientProtocolVersion(user);
        String matchedServerId;
        try {
            matchedServerId = handshake.completeKeyExchange(connectionKey, response.publicKey(),
                response.signature(), expectedProtocol);
        } catch (GeneralSecurityException e) {
            matchedServerId = retryWithOtherProtocols(user, connectionKey, login, response, expectedProtocol, e);
            if (matchedServerId == null) {
                return;
            }
        }
        String serverId = matchedServerId;
        runLookup(user, login.username(), () -> {
            verifySession(login.username(), serverId);
            if (handshake.markOptionsSent(connectionKey)) {
                KeyExchangePackets.sendApplyEncryption(user);
            }
        });
    }

    /**
     * Tries the key exchange again with nearby protocol versions after a signature mismatch, since a translating
     * layer (such as ViaVersion) can hide the version the client signed with. Logs what was found.
     *
     * @return the server id if a protocol version matched, or null once the connection has been failed
     */
    private String retryWithOtherProtocols(User user, String connectionKey, PendingLogin<LoginStart> login,
                                           ClientKeyResponse response, int triedProtocol,
                                           GeneralSecurityException originalError) {
        String diagnostics = "tried protocol " + triedProtocol
            + ", PacketEvents client=" + user.getClientVersion().getProtocolVersion()
            + ", " + ViaProtocolLookup.describe(user.getChannel());
        for (int protocol = triedProtocol - PROTOCOL_RETRY_RANGE; protocol <= triedProtocol + PROTOCOL_RETRY_RANGE;
             protocol++) {
            if (protocol == triedProtocol) {
                continue;
            }
            try {
                String serverId = handshake.completeKeyExchange(connectionKey, response.publicKey(),
                    response.signature(), protocol);
                warningLogger.accept("Key exchange of '" + login.username() + "' matched protocol " + protocol
                    + " instead (" + diagnostics + ")");
                return serverId;
            } catch (GeneralSecurityException ignored) {
                // try the next protocol version
            }
        }
        fail(user, login.username(), "Key exchange failed: " + originalError.getMessage()
            + " (" + diagnostics + ", no protocol in +/-" + PROTOCOL_RETRY_RANGE + " matched)");
        return null;
    }

    private void handleOptionsApplied(PacketReceiveEvent event, User user, String username) {
        event.setCancelled(true);
        PendingLogin<LoginStart> login = handshake.takeAcknowledgedKeyExchange(connectionKey(user));
        if (login == null) {
            fail(user, username, "Encryption acknowledged before it was requested");
            return;
        }
        SessionKeys keys = login.sessionKeys();
        if (!enableEncryption(user, keys.clientToServer(), keys.clientToServerIv(),
            keys.serverToClient(), keys.serverToClientIv())) {
            fail(user, login.username(), "Could not enable encryption");
            return;
        }
        resumeLogin(user, login.username(), login.loginStart());
    }

    private void verifySession(String username, String serverId) {
        handler.onVerificationCompleted(username, sessionClient.hasJoined(username, serverId));
    }

    private void runLookup(User user, String username, Runnable task) {
        try {
            lookupExecutor.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    fail(user, username, "Unhandled error: " + e);
                }
            });
        } catch (RejectedExecutionException e) {
            fail(user, username, "Too many premium verifications in progress");
        }
    }

    private boolean enableEncryption(User user, SecretKey decryptKey, byte[] decryptIv,
                                     SecretKey encryptKey, byte[] encryptIv) {
        Object channel = user.getChannel();
        try {
            Cipher decryptCipher = Cipher.getInstance("AES/CFB8/NoPadding");
            decryptCipher.init(Cipher.DECRYPT_MODE, decryptKey, new IvParameterSpec(decryptIv));
            Cipher encryptCipher = Cipher.getInstance("AES/CFB8/NoPadding");
            encryptCipher.init(Cipher.ENCRYPT_MODE, encryptKey, new IvParameterSpec(encryptIv));

            ChannelPipeline pipeline = (ChannelPipeline) ChannelHelper.getPipeline(channel);
            String decryptAnchor = findHandler(pipeline, DECRYPT_ANCHORS);
            String encryptAnchor = findHandler(pipeline, ENCRYPT_ANCHORS);
            if (decryptAnchor == null || encryptAnchor == null) {
                warningLogger.accept("Missing frame handlers to install encryption before, pipeline: "
                    + ChannelHelper.pipelineHandlerNamesAsString(channel));
                return false;
            }
            pipeline.addBefore(decryptAnchor, DECRYPT_HANDLER, new AesCfb8Decoder(decryptCipher));
            pipeline.addBefore(encryptAnchor, ENCRYPT_HANDLER, new AesCfb8Encoder(encryptCipher));
            return true;
        } catch (GeneralSecurityException | RuntimeException e) {
            warningLogger.accept("Failed to install encryption handlers: " + e
                + ", pipeline: " + ChannelHelper.pipelineHandlerNamesAsString(channel));
            return false;
        }
    }

    private void resumeLogin(User user, String username, LoginStart loginStart) {
        Object channel = user.getChannel();
        ChannelHelper.runInEventLoop(channel, () -> {
            if (((ChannelPipeline) ChannelHelper.getPipeline(channel)).get(PacketEvents.DECODER_NAME) == null) {
                fail(user, username, "Missing PacketEvents decoder, pipeline: "
                    + ChannelHelper.pipelineHandlerNamesAsString(channel));
                return;
            }
            WrapperLoginClientLoginStart packet = new WrapperLoginClientLoginStart(loginStart.clientVersion(),
                username, loginStart.signatureData(), loginStart.playerUuid());
            packet.prepareForSend(channel, false);
            ChannelHelper.fireChannelReadInContext(channel, PacketEvents.DECODER_NAME, packet.getBuffer());
        });
    }

    private void fail(User user, String reason) {
        PendingLogin<LoginStart> login = handshake.get(connectionKey(user));
        fail(user, login == null ? null : login.username(), reason);
    }

    private void fail(User user, String username, String reason) {
        handshake.remove(connectionKey(user));
        warningLogger.accept("Premium verification of " + (username == null ? connectionKey(user) : "'" + username + "'")
            + " failed, closing the connection: " + reason);
        if (username != null) {
            handler.onVerificationCompleted(username, Optional.empty());
        }
        ChannelHelper.runInEventLoop(user.getChannel(), user::closeConnection);
    }

    /**
     * Returns the protocol version the client signs the key exchange with: its own version, which differs from
     * the one PacketEvents reports when ViaVersion translates the connection.
     */
    private static int clientProtocolVersion(User user) {
        return ViaProtocolLookup.clientProtocolVersion(user.getChannel())
            .orElseGet(() -> user.getClientVersion().getProtocolVersion());
    }

    private static String findHandler(ChannelPipeline pipeline, String[] names) {
        for (String name : names) {
            if (pipeline.get(name) != null) {
                return name;
            }
        }
        return null;
    }

    private static String connectionKey(User user) {
        InetSocketAddress address = user.getAddress();
        return address.getAddress().getHostAddress() + ":" + address.getPort();
    }

    private record LoginStart(ClientVersion clientVersion, UUID playerUuid, SignatureData signatureData) {
    }
}

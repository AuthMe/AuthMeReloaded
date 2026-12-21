package fr.xephi.authme.premium;

import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.XECPublicKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Random;

/**
 * X25519 session key exchange used by the Minecraft 26.4+ login protocol, mirroring vanilla's
 * {@code net.minecraft.util.crypto.SessionKeyExchange}.
 */
public final class SessionKeyExchange {

    private static final String KEY_ALGORITHM = "XDH";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final byte SEPARATOR = '+';
    private static final byte[] SALT = ByteBuffer.allocate(24)
        .putLong(3195254534265565831L)
        .putLong(8302438179253405948L)
        .putLong(6794457759077931664L)
        .array();
    private static final char[] BASE32_HEX = "0123456789ABCDEFGHIJKLMNOPQRSTUV".toCharArray();

    private SessionKeyExchange() {
    }

    public static KeyPair generateKeyPair(SecureRandom random) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KEY_ALGORITHM);
            generator.initialize(NamedParameterSpec.X25519, random);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("X25519 is not available", e);
        }
    }

    public static PublicKey parsePublicKey(byte[] encoded) throws GeneralSecurityException {
        PublicKey key = KeyFactory.getInstance(KEY_ALGORITHM).generatePublic(new X509EncodedKeySpec(encoded));
        if (!(key instanceof XECPublicKey xecKey)
            || !(xecKey.getParams() instanceof NamedParameterSpec spec)
            || !NamedParameterSpec.X25519.getName().equals(spec.getName())) {
            throw new GeneralSecurityException("Wrong curve parameters");
        }
        return key;
    }

    /**
     * Derives the session keys on the server side.
     *
     * @param serverKeyPair   the X25519 key pair whose public key was sent in the encryption request
     * @param serverName      the server id sent in the encryption request
     * @param clientKey       the client's X25519 public key from the encryption response
     * @param clientName      the player name from the login start packet
     * @param protocolVersion the client's protocol version
     * @param salt            the salt sent in the encryption request
     * @param authenticate    the "should authenticate" flag sent in the encryption request
     * @return the derived session keys
     * @throws GeneralSecurityException if the key agreement fails
     */
    public static SessionKeys deriveServerSide(KeyPair serverKeyPair, String serverName, PublicKey clientKey,
                                               String clientName, int protocolVersion, long salt,
                                               boolean authenticate) throws GeneralSecurityException {
        return agreeServerSide(serverKeyPair, serverName, clientKey, clientName, salt, authenticate)
            .deriveKeys(protocolVersion);
    }

    /**
     * Performs the key agreement on the server side.
     *
     * @param serverKeyPair the X25519 key pair whose public key was sent in the encryption request
     * @param serverName    the server id sent in the encryption request
     * @param clientKey     the client's X25519 public key from the encryption response
     * @param clientName    the player name from the login start packet
     * @param salt          the salt sent in the encryption request
     * @param authenticate  the "should authenticate" flag sent in the encryption request
     * @return the agreed secret
     * @throws GeneralSecurityException if the key agreement fails
     */
    public static Agreement agreeServerSide(KeyPair serverKeyPair, String serverName, PublicKey clientKey,
                                            String clientName, long salt, boolean authenticate)
        throws GeneralSecurityException {
        KeyAgreement agreement = KeyAgreement.getInstance(KEY_ALGORITHM);
        agreement.init(serverKeyPair.getPrivate());
        agreement.doPhase(clientKey, true);
        byte[] sharedSecret = agreement.generateSecret();

        byte[] hkdfSalt = ByteBuffer.allocate(Long.BYTES + SALT.length).putLong(salt).put(SALT).array();
        byte[] prk = hmac(hkdfSalt, sharedSecret);
        String authParams = "a=" + serverName + ";b=" + clientName;
        byte[] authKey = expand(prk, "authenticate;" + authParams, 32);
        byte[] integrityKey = expand(prk, "verify;" + authParams, 32);

        byte[] serverPublic = serverKeyPair.getPublic().getEncoded();
        byte[] clientPublic = clientKey.getEncoded();

        Mac auth = mac(authKey);
        auth.update(serverPublic);
        auth.update(SEPARATOR);
        auth.update(clientPublic);
        String serverId = base32Hex(Arrays.copyOf(auth.doFinal(), 25));

        ByteArrayOutputStream suffix = new ByteArrayOutputStream();
        suffix.write(SEPARATOR);
        suffix.writeBytes(ByteBuffer.allocate(Long.BYTES).putLong(salt).array());
        suffix.write(SEPARATOR);
        suffix.write(authenticate ? 1 : 2);
        suffix.write(SEPARATOR);
        suffix.writeBytes(utf8(serverName));
        suffix.write(SEPARATOR);
        suffix.writeBytes(serverPublic);
        suffix.write(SEPARATOR);
        suffix.writeBytes(utf8(clientName));
        suffix.write(SEPARATOR);
        suffix.writeBytes(clientPublic);

        return new Agreement(prk, integrityKey, suffix.toByteArray(), serverName, clientName, serverId);
    }

    private static byte[] expand(byte[] prk, String info, int length) throws GeneralSecurityException {
        Mac mac = mac(prk);
        mac.update(utf8(info));
        mac.update((byte) 1);
        return Arrays.copyOf(mac.doFinal(), length);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        return mac(key).doFinal(data);
    }

    private static Mac mac(byte[] key) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
        return mac;
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    static String base32Hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 8 / 5);
        for (int i = 0; i + 5 <= data.length; i += 5) {
            long group = 0;
            for (int j = 0; j < 5; j++) {
                group = (group << 8) | (data[i + j] & 0xFF);
            }
            for (int shift = 35; shift >= 0; shift -= 5) {
                out.append(BASE32_HEX[(int) ((group >>> shift) & 0x1F)]);
            }
        }
        return out.toString();
    }

    /**
     * Secret agreed by a session key exchange.
     */
    public static final class Agreement {

        private final byte[] prk;
        private final byte[] integrityKey;
        private final byte[] integritySuffix;
        private final String serverName;
        private final String clientName;
        private final String serverId;

        private Agreement(byte[] prk, byte[] integrityKey, byte[] integritySuffix, String serverName,
                          String clientName, String serverId) {
            this.prk = prk;
            this.integrityKey = integrityKey;
            this.integritySuffix = integritySuffix;
            this.serverName = serverName;
            this.clientName = clientName;
            this.serverId = serverId;
        }

        /**
         * Computes the signature a client on the given protocol version sends in its encryption response.
         *
         * @param protocolVersion the client's protocol version
         * @return the expected signature
         * @throws GeneralSecurityException if the MAC cannot be computed
         */
        public byte[] integrityDigest(int protocolVersion) throws GeneralSecurityException {
            Mac integrity = mac(integrityKey);
            integrity.update(ByteBuffer.allocate(Integer.BYTES).putInt(protocolVersion).array());
            return integrity.doFinal(integritySuffix);
        }

        /**
         * Returns whether the given signature was made by a client on the given protocol version.
         *
         * @param protocolVersion the protocol version to check
         * @param signature       the signature from the client's encryption response
         * @return true if the signature matches
         * @throws GeneralSecurityException if the MAC cannot be computed
         */
        public boolean isSignedWith(int protocolVersion, byte[] signature) throws GeneralSecurityException {
            return MessageDigest.isEqual(integrityDigest(protocolVersion), signature);
        }

        /**
         * Derives the session keys for the given protocol version.
         *
         * @param protocolVersion the client's protocol version
         * @return the derived session keys
         * @throws GeneralSecurityException if the keys cannot be derived
         */
        public SessionKeys deriveKeys(int protocolVersion) throws GeneralSecurityException {
            String connectionParams = "a=" + serverName + ";b=" + clientName + ";protocol=" + protocolVersion;
            SecretKey serverToClient = new SecretKeySpec(expand(prk, "a_to_b;" + connectionParams, 16), "AES");
            SecretKey clientToServer = new SecretKeySpec(expand(prk, "b_to_a;" + connectionParams, 16), "AES");
            byte[] integrityDigest = integrityDigest(protocolVersion);

            Random ivRandom = new Random(Arrays.hashCode(integrityDigest));
            byte[] serverToClientIv = new byte[16];
            byte[] clientToServerIv = new byte[16];
            ivRandom.nextBytes(serverToClientIv);
            ivRandom.nextBytes(clientToServerIv);

            return new SessionKeys(serverToClient, serverToClientIv, clientToServer, clientToServerIv,
                integrityDigest, serverId);
        }
    }

    /**
     * Keys derived from a session key exchange.
     *
     * @param serverToClient   AES key for outbound traffic
     * @param serverToClientIv CFB8 IV for outbound traffic
     * @param clientToServer   AES key for inbound traffic
     * @param clientToServerIv CFB8 IV for inbound traffic
     * @param integrityDigest  expected signature in the client's encryption response
     * @param serverId         server id to pass to Mojang's {@code hasJoined} endpoint
     */
    public record SessionKeys(SecretKey serverToClient, byte[] serverToClientIv,
                              SecretKey clientToServer, byte[] clientToServerIv,
                              byte[] integrityDigest, String serverId) {
    }
}

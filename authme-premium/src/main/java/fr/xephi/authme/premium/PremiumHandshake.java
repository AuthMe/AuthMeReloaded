package fr.xephi.authme.premium;

import fr.xephi.authme.premium.SessionKeyExchange.SessionKeys;

import javax.crypto.Cipher;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server side of the login encryption handshake, keyed by connection: the RSA handshake used before
 * Minecraft 26.4 and the X25519 key exchange used from 26.4 on.
 *
 * @param <T> the login start data kept to resume the login once the handshake is over
 */
public class PremiumHandshake<T> {

    /** Server id sent in the 26.4+ encryption request, which also enters the key derivation. */
    public static final String KEY_EXCHANGE_SERVER_ID = "server";

    private static final long PENDING_TTL_MS = 30_000L;

    private final SecureRandom secureRandom = new SecureRandom();
    private final KeyPair rsaKeyPair;
    private final ConcurrentHashMap<String, PendingLogin<T>> pending = new ConcurrentHashMap<>();

    public PremiumHandshake() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(1024, secureRandom);
            this.rsaKeyPair = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA algorithm not available", e);
        }
    }

    /** Returns the RSA public key to send in pre-26.4 encryption requests. */
    public PublicKey getRsaPublicKey() {
        return rsaKeyPair.getPublic();
    }

    /**
     * Begins a handshake for the given connection.
     *
     * @param loginStart  the login start data to keep until the login resumes
     * @param keyExchange true for the 26.4+ key exchange, false for the RSA handshake
     * @return the pending login, holding what the encryption request must contain
     */
    public PendingLogin<T> start(String connectionKey, String username, T loginStart, boolean keyExchange) {
        long now = System.currentTimeMillis();
        pending.entrySet().removeIf(entry -> now - entry.getValue().startedAt() > PENDING_TTL_MS);

        PendingLogin<T> login;
        if (keyExchange) {
            login = new PendingLogin<>(username, loginStart, null,
                SessionKeyExchange.generateKeyPair(secureRandom), secureRandom.nextLong(), null, false, now);
        } else {
            byte[] verifyToken = new byte[4];
            secureRandom.nextBytes(verifyToken);
            login = new PendingLogin<>(username, loginStart, verifyToken, null, 0L, null, false, now);
        }
        pending.put(connectionKey, login);
        return login;
    }

    /** Returns the in-flight handshake of the connection, or {@code null}. */
    public PendingLogin<T> get(String connectionKey) {
        return pending.get(connectionKey);
    }

    public void remove(String connectionKey) {
        pending.remove(connectionKey);
    }

    /**
     * Completes a pre-26.4 handshake and removes it.
     *
     * @param encryptedVerifyToken the encrypted verify token, or {@code null} if the client signed the nonce
     *                             instead (1.19 - 1.19.2), in which case the session cannot be verified
     * @return the shared secret, and the server id for Mojang's {@code hasJoined} endpoint ({@code null} if the
     *         session cannot be verified)
     * @throws GeneralSecurityException if decryption fails or the verify token does not match
     */
    public LegacySession completeLegacy(String connectionKey, byte[] encryptedSharedSecret,
                                        byte[] encryptedVerifyToken) throws GeneralSecurityException {
        PendingLogin<T> login = pending.remove(connectionKey);
        if (login == null || login.usesKeyExchange()) {
            throw new GeneralSecurityException("No RSA handshake in progress");
        }
        byte[] sharedSecret = rsaDecrypt(encryptedSharedSecret);
        if (encryptedVerifyToken == null) {
            return new LegacySession(sharedSecret, null);
        }
        if (!MessageDigest.isEqual(rsaDecrypt(encryptedVerifyToken), login.verifyToken())) {
            throw new GeneralSecurityException("Verify token mismatch");
        }
        return new LegacySession(sharedSecret, computeServerHash(sharedSecret));
    }

    /**
     * Derives the session keys of a 26.4+ key exchange and checks the client's signature. The keys are kept
     * until {@link #takeAcknowledgedKeyExchange} is called.
     *
     * @return the server id for Mojang's {@code hasJoined} endpoint
     * @throws GeneralSecurityException if the client key is invalid, the signature does not match or the
     *                                  key exchange was already completed
     */
    public String completeKeyExchange(String connectionKey, byte[] clientPublicKey, byte[] signature,
                                      int protocolVersion) throws GeneralSecurityException {
        PendingLogin<T> login = pending.get(connectionKey);
        if (login == null || !login.usesKeyExchange()) {
            throw new GeneralSecurityException("No key exchange in progress");
        }
        if (login.sessionKeys() != null) {
            throw new GeneralSecurityException("Key exchange already completed");
        }
        SessionKeys keys = SessionKeyExchange.deriveServerSide(login.keyPair(), KEY_EXCHANGE_SERVER_ID,
            SessionKeyExchange.parsePublicKey(clientPublicKey), login.username(), protocolVersion, login.salt(), true);
        if (!MessageDigest.isEqual(keys.integrityDigest(), signature)) {
            throw new GeneralSecurityException("Key exchange signature mismatch");
        }
        pending.put(connectionKey, login.withSessionKeys(keys));
        return keys.serverId();
    }

    /**
     * Records that the options enabling encryption are about to be sent for a completed 26.4+ key exchange.
     * Must be called before sending them, so that the client's acknowledgement cannot arrive first.
     *
     * @return false if the connection has no completed key exchange anymore
     */
    public boolean markOptionsSent(String connectionKey) {
        PendingLogin<T> login = pending.get(connectionKey);
        if (login == null || login.sessionKeys() == null) {
            return false;
        }
        return pending.replace(connectionKey, login, login.withOptionsSent());
    }

    /**
     * Removes and returns the 26.4+ handshake of the connection if the options enabling encryption have been
     * sent to the client.
     *
     * @return the acknowledged handshake, or {@code null} if none exists
     */
    public PendingLogin<T> takeAcknowledgedKeyExchange(String connectionKey) {
        PendingLogin<T> login = pending.get(connectionKey);
        if (login == null || !login.optionsSent()) {
            return null;
        }
        pending.remove(connectionKey, login);
        return login;
    }

    private byte[] rsaDecrypt(byte[] encrypted) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, rsaKeyPair.getPrivate());
        return cipher.doFinal(encrypted);
    }

    private String computeServerHash(byte[] sharedSecret) throws NoSuchAlgorithmException {
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        sha1.update(sharedSecret);
        sha1.update(rsaKeyPair.getPublic().getEncoded());
        return new BigInteger(sha1.digest()).toString(16);
    }

    /**
     * A handshake in progress. RSA handshakes have a {@code verifyToken}; 26.4+ key exchanges have a
     * {@code keyPair} and {@code salt}, {@code sessionKeys} once the client's response is verified and
     * {@code optionsSent} once encryption has been requested from the client.
     *
     * @param <T> the login start data
     */
    public record PendingLogin<T>(String username, T loginStart, byte[] verifyToken, KeyPair keyPair, long salt,
                                  SessionKeys sessionKeys, boolean optionsSent, long startedAt) {

        public boolean usesKeyExchange() {
            return keyPair != null;
        }

        PendingLogin<T> withSessionKeys(SessionKeys keys) {
            return new PendingLogin<>(username, loginStart, verifyToken, keyPair, salt, keys, false, startedAt);
        }

        PendingLogin<T> withOptionsSent() {
            return new PendingLogin<>(username, loginStart, verifyToken, keyPair, salt, sessionKeys, true, startedAt);
        }
    }

    /**
     * Result of a pre-26.4 handshake.
     *
     * @param sharedSecret the AES key, also used as IV
     * @param serverId     the server id for Mojang's {@code hasJoined} endpoint, or {@code null}
     */
    public record LegacySession(byte[] sharedSecret, String serverId) {
    }
}

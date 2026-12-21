package fr.xephi.authme.premium;

import fr.xephi.authme.premium.PremiumHandshake.LegacySession;
import fr.xephi.authme.premium.PremiumHandshake.PendingLogin;
import fr.xephi.authme.premium.SessionKeyExchange.SessionKeys;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Test for {@link PremiumHandshake}.
 */
class PremiumHandshakeTest {

    private static final String CONNECTION = "127.0.0.1:50000";

    private final PremiumHandshake<UUID> handshake = new PremiumHandshake<>();

    @Test
    void shouldCompleteRsaHandshake() throws GeneralSecurityException {
        // given
        UUID playerUuid = UUID.randomUUID();
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", playerUuid, false);
        byte[] sharedSecret = new byte[16];
        new SecureRandom().nextBytes(sharedSecret);

        // when
        LegacySession session = handshake.completeLegacy(CONNECTION,
            rsaEncrypt(sharedSecret), rsaEncrypt(login.verifyToken()));

        // then
        assertThat(login.loginStart(), equalTo(playerUuid));
        assertThat(session.sharedSecret(), equalTo(sharedSecret));
        assertThat(session.serverId(), equalTo(expectedServerHash(sharedSecret)));
        assertThat(handshake.get(CONNECTION), nullValue());
    }

    @Test
    void shouldRejectWrongVerifyToken() throws GeneralSecurityException {
        // given
        handshake.start(CONNECTION, "Notch", null, false);
        byte[] secret = rsaEncrypt(new byte[16]);
        byte[] wrongToken = rsaEncrypt(new byte[]{1, 2, 3, 4});

        // when / then
        assertThrows(GeneralSecurityException.class, () -> handshake.completeLegacy(CONNECTION, secret, wrongToken));
    }

    @Test
    void shouldNotProvideServerIdWhenClientSignedTheNonce() throws GeneralSecurityException {
        // given
        handshake.start(CONNECTION, "Notch", null, false);

        // when
        LegacySession session = handshake.completeLegacy(CONNECTION, rsaEncrypt(new byte[16]), null);

        // then
        assertThat(session.serverId(), nullValue());
    }

    @Test
    void shouldStartKeyExchange() {
        // when
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);

        // then
        assertThat(login.usesKeyExchange(), equalTo(true));
        assertThat(login.keyPair(), notNullValue());
        assertThat(login.verifyToken(), nullValue());
        assertThat(handshake.takeAcknowledgedKeyExchange(CONNECTION), nullValue());
    }

    @Test
    void shouldCompleteKeyExchangeOnceOptionsAreSent() throws GeneralSecurityException {
        // given
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();

        // when
        String serverId = handshake.completeKeyExchange(CONNECTION, clientKey, signature(login, clientKey), 778);
        PendingLogin<UUID> beforeOptions = handshake.takeAcknowledgedKeyExchange(CONNECTION);
        boolean optionsMarked = handshake.markOptionsSent(CONNECTION);
        PendingLogin<UUID> acknowledged = handshake.takeAcknowledgedKeyExchange(CONNECTION);

        // then
        assertThat(serverId, notNullValue());
        assertThat(beforeOptions, nullValue());
        assertThat(optionsMarked, equalTo(true));
        assertThat(acknowledged.sessionKeys().serverId(), equalTo(serverId));
        assertThat(handshake.get(CONNECTION), nullValue());
    }

    @Test
    void shouldAcceptSignatureOfNewerClientThanReported() throws GeneralSecurityException {
        // given
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();
        SessionKeys clientKeys = clientKeys(login, clientKey, 779);

        // when
        String serverId = handshake.completeKeyExchange(CONNECTION, clientKey, clientKeys.integrityDigest(), 778);

        // then
        assertThat(serverId, equalTo(clientKeys.serverId()));
        assertThat(handshake.markOptionsSent(CONNECTION), equalTo(true));
        assertMatchingKeys(handshake.takeAcknowledgedKeyExchange(CONNECTION).sessionKeys(), clientKeys);
    }

    @Test
    void shouldAcceptSignatureOfOlderClientThanReported() throws GeneralSecurityException {
        // given
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();
        SessionKeys clientKeys = clientKeys(login, clientKey, 774);

        // when
        handshake.completeKeyExchange(CONNECTION, clientKey, clientKeys.integrityDigest(), 778);

        // then
        assertThat(handshake.markOptionsSent(CONNECTION), equalTo(true));
        assertMatchingKeys(handshake.takeAcknowledgedKeyExchange(CONNECTION).sessionKeys(), clientKeys);
    }

    @Test
    void shouldRejectSignatureOfProtocolOutsideSearchRange() throws GeneralSecurityException {
        // given
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();
        byte[] signature = clientKeys(login, clientKey, 778 + 65).integrityDigest();

        // when / then
        assertThrows(GeneralSecurityException.class,
            () -> handshake.completeKeyExchange(CONNECTION, clientKey, signature, 778));
        assertThat(handshake.markOptionsSent(CONNECTION), equalTo(false));
    }

    @Test
    void shouldRejectRepeatedKeyExchangeResponse() throws GeneralSecurityException {
        // given
        PendingLogin<UUID> login = handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();
        byte[] signature = signature(login, clientKey);
        handshake.completeKeyExchange(CONNECTION, clientKey, signature, 778);

        // when / then
        assertThrows(GeneralSecurityException.class,
            () -> handshake.completeKeyExchange(CONNECTION, clientKey, signature, 778));
    }

    @Test
    void shouldNotMarkOptionsSentBeforeKeyExchangeCompletes() {
        // given
        handshake.start(CONNECTION, "Notch", null, true);

        // when / then
        assertThat(handshake.markOptionsSent(CONNECTION), equalTo(false));
        assertThat(handshake.takeAcknowledgedKeyExchange(CONNECTION), nullValue());
    }

    @Test
    void shouldRejectKeyExchangeWithInvalidSignature() {
        // given
        handshake.start(CONNECTION, "Notch", null, true);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();

        // when / then
        assertThrows(GeneralSecurityException.class,
            () -> handshake.completeKeyExchange(CONNECTION, clientKey, new byte[32], 778));
        assertThat(handshake.markOptionsSent(CONNECTION), equalTo(false));
    }

    @Test
    void shouldRejectResponseOfOtherProtocol() {
        // given
        handshake.start(CONNECTION, "Notch", null, false);
        byte[] clientKey = SessionKeyExchange.generateKeyPair(new SecureRandom()).getPublic().getEncoded();

        // when / then
        assertThrows(GeneralSecurityException.class,
            () -> handshake.completeKeyExchange(CONNECTION, clientKey, new byte[32], 778));
    }

    private static byte[] signature(PendingLogin<UUID> login, byte[] clientKey) throws GeneralSecurityException {
        return clientKeys(login, clientKey, 778).integrityDigest();
    }

    private static SessionKeys clientKeys(PendingLogin<UUID> login, byte[] clientKey, int protocolVersion)
        throws GeneralSecurityException {
        return SessionKeyExchange.deriveServerSide(login.keyPair(), PremiumHandshake.KEY_EXCHANGE_SERVER_ID,
            SessionKeyExchange.parsePublicKey(clientKey), login.username(), protocolVersion, login.salt(), true);
    }

    private static void assertMatchingKeys(SessionKeys actual, SessionKeys expected) {
        assertThat(actual.clientToServer(), equalTo(expected.clientToServer()));
        assertThat(actual.clientToServerIv(), equalTo(expected.clientToServerIv()));
        assertThat(actual.serverToClient(), equalTo(expected.serverToClient()));
        assertThat(actual.serverToClientIv(), equalTo(expected.serverToClientIv()));
    }

    private byte[] rsaEncrypt(byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, handshake.getRsaPublicKey());
        return cipher.doFinal(data);
    }

    private String expectedServerHash(byte[] sharedSecret) throws GeneralSecurityException {
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        sha1.update(sharedSecret);
        sha1.update(handshake.getRsaPublicKey().getEncoded());
        return new BigInteger(sha1.digest()).toString(16);
    }
}

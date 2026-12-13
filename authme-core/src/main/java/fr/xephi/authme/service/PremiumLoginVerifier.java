package fr.xephi.authme.service;

import fr.xephi.authme.premium.VerifiedPremiumSessions;

import javax.inject.Inject;
import java.util.UUID;

/**
 * Holds the Mojang-verified premium sessions established by the premium session verification during login.
 */
public class PremiumLoginVerifier {

    private static final long VERIFIED_TTL_MS = 60_000L;

    private final VerifiedPremiumSessions verified = new VerifiedPremiumSessions(VERIFIED_TTL_MS);

    @Inject
    PremiumLoginVerifier() {
    }

    /**
     * Stores a successfully verified Mojang UUID for the given username.
     * Retrieved later by {@link #getVerifiedUuid} during the join flow.
     */
    public void storeVerified(String username, UUID mojangUuid) {
        verified.store(username, mojangUuid);
    }

    /**
     * Returns the Mojang-confirmed UUID for the given username if a valid (non-expired) verified
     * session exists, or {@code null} otherwise.
     */
    public UUID getVerifiedUuid(String username) {
        return verified.get(username);
    }

    /**
     * Same as {@link #getVerifiedUuid}, but also removes the verification.
     */
    public UUID consumeVerifiedUuid(String username) {
        return verified.consume(username);
    }

    /**
     * Discards the verification stored for the given username, if any.
     *
     * @param username the username whose verification should be discarded
     */
    public void removeVerified(String username) {
        verified.remove(username);
    }
}

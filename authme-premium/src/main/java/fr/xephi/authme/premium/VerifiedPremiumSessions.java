package fr.xephi.authme.premium;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mojang-verified premium sessions, keyed by case-insensitive player name and expiring after a fixed time.
 */
public class VerifiedPremiumSessions {

    private final long ttlMillis;
    private final ConcurrentHashMap<String, VerifiedSession> sessions = new ConcurrentHashMap<>();

    public VerifiedPremiumSessions(long ttlMillis) {
        this.ttlMillis = ttlMillis;
    }

    public void store(String username, UUID mojangUuid) {
        sessions.put(normalize(username), new VerifiedSession(mojangUuid, System.currentTimeMillis()));
    }

    /**
     * @return the verified Mojang UUID of the player, or {@code null} if none or expired
     */
    public UUID get(String username) {
        String key = normalize(username);
        VerifiedSession session = sessions.get(key);
        if (session == null) {
            return null;
        }
        if (System.currentTimeMillis() - session.verifiedAt() > ttlMillis) {
            sessions.remove(key, session);
            return null;
        }
        return session.mojangUuid();
    }

    /**
     * Same as {@link #get}, but also removes the session.
     */
    public UUID consume(String username) {
        UUID mojangUuid = get(username);
        remove(username);
        return mojangUuid;
    }

    public void remove(String username) {
        sessions.remove(normalize(username));
    }

    public void clear() {
        sessions.clear();
    }

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    private record VerifiedSession(UUID mojangUuid, long verifiedAt) {
    }
}

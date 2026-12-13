package fr.xephi.authme.premium;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Platform-specific decisions and callbacks of the premium login verification.
 */
public interface PremiumLoginHandler {

    /**
     * Returns whether the player must go through the premium session verification. Called on the network
     * thread: blocking checks must complete the future on another thread. When the returned future is already
     * completed with {@code false}, the login packet is left untouched.
     *
     * @param username the player name from the login start packet
     * @return true to verify the player's session with Mojang
     */
    CompletableFuture<Boolean> requiresVerification(String username);

    /**
     * Called when a connection starts the verification of the player, so that any earlier verification of
     * the same name can be discarded.
     *
     * @param username the player name
     */
    void onVerificationStarted(String username);

    /**
     * Called once the verification of a player has ended.
     *
     * @param username   the player name
     * @param mojangUuid the Mojang UUID on success, or empty if the verification failed
     */
    void onVerificationCompleted(String username, Optional<UUID> mojangUuid);
}

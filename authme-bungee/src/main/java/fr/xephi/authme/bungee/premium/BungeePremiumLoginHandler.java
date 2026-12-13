package fr.xephi.authme.bungee.premium;

import fr.xephi.authme.premium.PremiumLoginHandler;
import fr.xephi.authme.premium.VerifiedPremiumSessions;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Verifies the players the backend reported as premium or pending premium enrollment, and cancels the enrollment
 * of pending players whose verification failed.
 */
final class BungeePremiumLoginHandler implements PremiumLoginHandler {

    private final Predicate<String> requiresVerification;
    private final Predicate<String> isPendingVerification;
    private final Consumer<String> pendingVerificationFailureHandler;
    private final Predicate<String> isNameConnected;
    private final VerifiedPremiumSessions verifiedSessions;
    private final Consumer<String> warningLogger;

    BungeePremiumLoginHandler(Predicate<String> requiresVerification, Predicate<String> isPendingVerification,
                              Consumer<String> pendingVerificationFailureHandler, Predicate<String> isNameConnected,
                              VerifiedPremiumSessions verifiedSessions, Consumer<String> warningLogger) {
        this.requiresVerification = requiresVerification;
        this.isPendingVerification = isPendingVerification;
        this.pendingVerificationFailureHandler = pendingVerificationFailureHandler;
        this.isNameConnected = isNameConnected;
        this.verifiedSessions = verifiedSessions;
        this.warningLogger = warningLogger;
    }

    @Override
    public CompletableFuture<Boolean> requiresVerification(String username) {
        return CompletableFuture.completedFuture(requiresVerification.test(normalize(username)));
    }

    @Override
    public void onVerificationStarted(String username) {
        verifiedSessions.remove(username);
    }

    @Override
    public void onVerificationCompleted(String username, Optional<UUID> mojangUuid) {
        String normalizedName = normalize(username);
        if (mojangUuid.isEmpty()) {
            if (isPendingVerification.test(normalizedName)) {
                pendingVerificationFailureHandler.accept(normalizedName);
            }
        } else if (isNameConnected.test(normalizedName)) {
            warningLogger.accept("Discarding premium verification for '" + normalizedName
                + "': a player with this name is already connected");
        } else {
            verifiedSessions.store(normalizedName, mojangUuid.get());
        }
    }

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}

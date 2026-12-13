package fr.xephi.authme.listener.packetevents;

import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.premium.PremiumLoginHandler;
import fr.xephi.authme.service.PendingPremiumCache;
import fr.xephi.authme.service.PremiumLoginVerifier;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Verifies premium players and players pending premium enrollment, and keeps their verified session
 * for the join flow.
 */
class BackendPremiumLoginHandler implements PremiumLoginHandler {

    private final DataSource dataSource;
    private final PendingPremiumCache pendingPremiumCache;
    private final PremiumLoginVerifier loginVerifier;
    private final Executor asyncExecutor;

    BackendPremiumLoginHandler(DataSource dataSource, PendingPremiumCache pendingPremiumCache,
                               PremiumLoginVerifier loginVerifier, Executor asyncExecutor) {
        this.dataSource = dataSource;
        this.pendingPremiumCache = pendingPremiumCache;
        this.loginVerifier = loginVerifier;
        this.asyncExecutor = asyncExecutor;
    }

    @Override
    public CompletableFuture<Boolean> requiresVerification(String username) {
        return CompletableFuture.supplyAsync(() -> {
            PlayerAuth auth = dataSource.getAuth(username.toLowerCase(Locale.ROOT));
            return auth != null && auth.isPremium() || pendingPremiumCache.isPending(username);
        }, asyncExecutor);
    }

    @Override
    public void onVerificationStarted(String username) {
        loginVerifier.removeVerified(username);
    }

    @Override
    public void onVerificationCompleted(String username, Optional<UUID> mojangUuid) {
        mojangUuid.ifPresent(uuid -> loginVerifier.storeVerified(username, uuid));
    }
}

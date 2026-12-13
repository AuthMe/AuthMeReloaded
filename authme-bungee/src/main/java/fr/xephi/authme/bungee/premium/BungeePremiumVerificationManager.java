package fr.xephi.authme.bungee.premium;

import com.github.retrooper.packetevents.PacketEvents;
import fr.xephi.authme.premium.MojangSessionClient;
import fr.xephi.authme.premium.VerifiedPremiumSessions;
import fr.xephi.authme.premium.packetevents.PremiumVerificationPacketListener;
import net.md_5.bungee.api.ProxyServer;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Logger;

public final class BungeePremiumVerificationManager implements PremiumVerificationManager {

    private static final long VERIFIED_TTL_MS = 60_000L;

    private final ProxyServer proxyServer;
    private final Logger logger;
    private final Predicate<String> requiresVerification;
    private final Predicate<String> isPendingVerification;
    private final Consumer<String> pendingVerificationFailureHandler;
    private final BooleanSupplier keepOfflineUuidCompatibility;
    private final VerifiedPremiumSessions verifiedSessions = new VerifiedPremiumSessions(VERIFIED_TTL_MS);
    private PremiumVerificationPacketListener packetListener;
    private boolean registered;

    public BungeePremiumVerificationManager(ProxyServer proxyServer, Logger logger,
                                            Predicate<String> requiresVerification,
                                            Predicate<String> isPendingVerification,
                                            Consumer<String> pendingVerificationFailureHandler,
                                            BooleanSupplier keepOfflineUuidCompatibility) {
        this.proxyServer = proxyServer;
        this.logger = logger;
        this.requiresVerification = requiresVerification;
        this.isPendingVerification = isPendingVerification;
        this.pendingVerificationFailureHandler = pendingVerificationFailureHandler;
        this.keepOfflineUuidCompatibility = keepOfflineUuidCompatibility;
    }

    @Override
    public void register() {
        refreshRegistration();
    }

    @Override
    public void refreshRegistration() {
        if (!keepOfflineUuidCompatibility.getAsBoolean()) {
            unregisterPacketListener();
            return;
        }
        if (registered) {
            return;
        }
        if (proxyServer.getPluginManager().getPlugin("packetevents") == null) {
            logger.warning("PacketEvents is not loaded on the proxy; premium proxy verification stays disabled");
            return;
        }
        BungeePremiumLoginHandler handler = new BungeePremiumLoginHandler(requiresVerification,
            isPendingVerification, pendingVerificationFailureHandler, name -> proxyServer.getPlayer(name) != null,
            verifiedSessions, logger::warning);
        packetListener = new PremiumVerificationPacketListener(handler, new MojangSessionClient(logger::warning),
            logger::warning);
        PacketEvents.getAPI().getEventManager().registerListener(packetListener);
        registered = true;
        logger.info("Registered PacketEvents premium verification on the Bungee proxy");
    }

    @Override
    public UUID getVerifiedPremiumUuid(String normalizedName) {
        return verifiedSessions.get(normalizedName);
    }

    @Override
    public void clearVerifiedPremium(String normalizedName) {
        verifiedSessions.remove(normalizedName);
    }

    @Override
    public void shutdown() {
        unregisterPacketListener();
        verifiedSessions.clear();
    }

    private void unregisterPacketListener() {
        if (registered && packetListener != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
            packetListener.shutdown();
            packetListener = null;
            registered = false;
        }
    }
}

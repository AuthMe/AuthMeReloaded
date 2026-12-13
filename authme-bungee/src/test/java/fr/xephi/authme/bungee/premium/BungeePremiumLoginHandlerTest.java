package fr.xephi.authme.bungee.premium;

import fr.xephi.authme.premium.VerifiedPremiumSessions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BungeePremiumLoginHandlerTest {

    private static final UUID MOJANG_UUID = UUID.fromString("8d6d0684-d8b4-4d40-8d2d-0dd4df5555c8");

    private final VerifiedPremiumSessions verifiedSessions = new VerifiedPremiumSessions(60_000L);
    private final List<String> failedEnrollments = new ArrayList<>();

    @Test
    void shouldAnswerEligibilityWithoutBlocking() {
        BungeePremiumLoginHandler handler = new BungeePremiumLoginHandler("notch"::equals, name -> false,
            failedEnrollments::add, name -> false, verifiedSessions, message -> { });

        CompletableFuture<Boolean> premium = handler.requiresVerification("Notch");
        CompletableFuture<Boolean> other = handler.requiresVerification("Steve");

        assertTrue(premium.isDone());
        assertTrue(premium.join());
        assertTrue(other.isDone());
        assertFalse(other.join());
    }

    @Test
    void shouldStoreVerificationOfNameNotConnected() {
        BungeePremiumLoginHandler handler = createHandler(false, false);

        handler.onVerificationCompleted("Notch", Optional.of(MOJANG_UUID));

        assertEquals(MOJANG_UUID, verifiedSessions.get("notch"));
    }

    @Test
    void shouldDiscardVerificationWhenPlayerWithNameIsAlreadyConnected() {
        BungeePremiumLoginHandler handler = createHandler(true, false);

        handler.onVerificationCompleted("notch", Optional.of(MOJANG_UUID));

        assertNull(verifiedSessions.get("notch"));
    }

    @Test
    void shouldCancelPendingEnrollmentWhenVerificationFails() {
        BungeePremiumLoginHandler handler = createHandler(false, true);

        handler.onVerificationCompleted("Notch", Optional.empty());

        assertEquals(List.of("notch"), failedEnrollments);
        assertNull(verifiedSessions.get("notch"));
    }

    @Test
    void shouldDiscardEarlierVerificationWhenNewVerificationStarts() {
        BungeePremiumLoginHandler handler = createHandler(false, false);
        verifiedSessions.store("notch", MOJANG_UUID);

        handler.onVerificationStarted("Notch");

        assertNull(verifiedSessions.get("notch"));
        assertTrue(failedEnrollments.isEmpty());
    }

    private BungeePremiumLoginHandler createHandler(boolean nameConnected, boolean pendingEnrollment) {
        return new BungeePremiumLoginHandler(name -> true, name -> pendingEnrollment, failedEnrollments::add,
            name -> nameConnected, verifiedSessions, message -> { });
    }
}

package fr.xephi.authme.listener.packetevents;

import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.service.PendingPremiumCache;
import fr.xephi.authme.service.PremiumLoginVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Test for {@link BackendPremiumLoginHandler}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class BackendPremiumLoginHandlerTest {

    @Mock
    private DataSource dataSource;

    @Mock
    private PendingPremiumCache pendingPremiumCache;

    @Mock
    private PremiumLoginVerifier loginVerifier;

    private BackendPremiumLoginHandler handler;

    @BeforeEach
    void setUpHandler() {
        handler = new BackendPremiumLoginHandler(dataSource, pendingPremiumCache, loginVerifier, Runnable::run);
    }

    @Test
    void shouldVerifyPremiumPlayer() {
        // given
        given(dataSource.getAuth("notch"))
            .willReturn(PlayerAuth.builder().name("notch").premiumUuid(UUID.randomUUID()).build());

        // when / then
        assertThat(handler.requiresVerification("Notch").join(), equalTo(true));
    }

    @Test
    void shouldVerifyPlayerPendingPremiumEnrollment() {
        // given
        given(dataSource.getAuth("notch")).willReturn(PlayerAuth.builder().name("notch").build());
        given(pendingPremiumCache.isPending("Notch")).willReturn(true);

        // when / then
        assertThat(handler.requiresVerification("Notch").join(), equalTo(true));
    }

    @Test
    void shouldNotVerifyOtherPlayers() {
        // given
        given(dataSource.getAuth("notch")).willReturn(null);

        // when / then
        assertThat(handler.requiresVerification("Notch").join(), equalTo(false));
    }

    @Test
    void shouldDiscardEarlierVerificationWhenNewVerificationStarts() {
        // when
        handler.onVerificationStarted("Notch");

        // then
        verify(loginVerifier).removeVerified("Notch");
    }

    @Test
    void shouldStoreSuccessfulVerificationOnly() {
        // given
        UUID mojangUuid = UUID.randomUUID();

        // when
        handler.onVerificationCompleted("Notch", Optional.of(mojangUuid));

        // then
        verify(loginVerifier).storeVerified("Notch", mojangUuid);
    }

    @Test
    void shouldIgnoreFailedVerification() {
        // when
        handler.onVerificationCompleted("Notch", Optional.empty());

        // then
        verifyNoInteractions(loginVerifier);
    }
}

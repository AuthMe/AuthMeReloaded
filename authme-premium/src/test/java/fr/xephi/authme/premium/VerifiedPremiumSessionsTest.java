package fr.xephi.authme.premium;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

/**
 * Test for {@link VerifiedPremiumSessions}.
 */
class VerifiedPremiumSessionsTest {

    @Test
    void shouldConsumeSessionOnlyOnce() {
        // given
        VerifiedPremiumSessions sessions = new VerifiedPremiumSessions(60_000L);
        UUID mojangUuid = UUID.randomUUID();
        sessions.store("Notch", mojangUuid);

        // when
        UUID peeked = sessions.get("notch");
        UUID consumed = sessions.consume("NOTCH");

        // then
        assertThat(peeked, equalTo(mojangUuid));
        assertThat(consumed, equalTo(mojangUuid));
        assertThat(sessions.get("Notch"), nullValue());
    }

    @Test
    void shouldExpireSessions() {
        // given
        VerifiedPremiumSessions sessions = new VerifiedPremiumSessions(-1L);
        sessions.store("Notch", UUID.randomUUID());

        // when / then
        assertThat(sessions.get("Notch"), nullValue());
    }

    @Test
    void shouldRemoveSession() {
        // given
        VerifiedPremiumSessions sessions = new VerifiedPremiumSessions(60_000L);
        sessions.store("Notch", UUID.randomUUID());

        // when
        sessions.remove("NOTCH");

        // then
        assertThat(sessions.get("Notch"), nullValue());
    }
}

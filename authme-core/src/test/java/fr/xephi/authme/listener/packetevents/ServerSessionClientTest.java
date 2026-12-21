package fr.xephi.authme.listener.packetevents;

import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.minecraft.SessionService;
import fr.xephi.authme.premium.MojangSessionClient;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Test for {@link ServerSessionClient}.
 */
class ServerSessionClientTest {

    private static final UUID PLAYER_ID = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    private final Consumer<String> logger = message -> { };

    @Test
    void shouldCheckSessionThroughServicesRecord() {
        // given
        SessionService sessionService = mock(SessionService.class);
        given(sessionService.hasJoinedServer("Notch", "server-id", null))
            .willReturn(new ProfileResult(new RecordProfile(PLAYER_ID)));
        MojangSessionClient client =
            ServerSessionClient.fromMinecraftServer(new RecordServer(new Services(sessionService)), logger);

        // when
        Optional<UUID> result = client.hasJoined("Notch", "server-id");

        // then
        assertThat(result, equalTo(Optional.of(PLAYER_ID)));
    }

    @Test
    void shouldCheckSessionThroughSessionServiceField() {
        // given
        MinecraftSessionService sessionService = mock(MinecraftSessionService.class);
        given(sessionService.hasJoinedServer("Notch", "server-id", null))
            .willReturn(new ProfileResult(new ClassProfile(PLAYER_ID)));
        MojangSessionClient client = ServerSessionClient.fromMinecraftServer(new FieldServer(sessionService), logger);

        // when
        Optional<UUID> result = client.hasJoined("Notch", "server-id");

        // then
        assertThat(result, equalTo(Optional.of(PLAYER_ID)));
    }

    @Test
    void shouldReturnEmptyWhenPlayerHasNotJoined() {
        // given
        MinecraftSessionService sessionService = mock(MinecraftSessionService.class);
        MojangSessionClient client = ServerSessionClient.fromMinecraftServer(new FieldServer(sessionService), logger);

        // when
        Optional<UUID> result = client.hasJoined("Notch", "server-id");

        // then
        assertThat(result, equalTo(Optional.empty()));
        verify(sessionService).hasJoinedServer("Notch", "server-id", null);
    }

    @Test
    void shouldUseSessionServiceReplacedAfterCreation() {
        // given
        FieldServer server = new FieldServer(mock(MinecraftSessionService.class));
        MojangSessionClient client = ServerSessionClient.fromMinecraftServer(server, logger);
        MinecraftSessionService wrapper = mock(MinecraftSessionService.class);
        given(wrapper.hasJoinedServer("Notch", "server-id", null))
            .willReturn(new ProfileResult(new RecordProfile(PLAYER_ID)));
        server.sessionService = wrapper;

        // when
        Optional<UUID> result = client.hasJoined("Notch", "server-id");

        // then
        assertThat(result, equalTo(Optional.of(PLAYER_ID)));
    }

    @Test
    void shouldQueryMojangDirectlyWithoutSessionService() {
        // given / when
        MojangSessionClient withoutService = ServerSessionClient.fromMinecraftServer(new Object(), logger);
        MojangSessionClient withoutServer = ServerSessionClient.fromMinecraftServer(null, logger);

        // then
        assertThat(withoutService, not(instanceOf(ServerSessionClient.class)));
        assertThat(withoutServer, not(instanceOf(ServerSessionClient.class)));
    }

    public record ProfileResult(Object profile) {
    }

    public record RecordProfile(UUID id) {
    }

    public static final class ClassProfile {
        private final UUID id;

        ClassProfile(UUID id) {
            this.id = id;
        }

        public UUID getId() {
            return id;
        }
    }

    record Services(SessionService sessionService) {
    }

    private static final class RecordServer {
        private final Services services;

        RecordServer(Services services) {
            this.services = services;
        }
    }

    private static final class FieldServer {
        private MinecraftSessionService sessionService;

        FieldServer(MinecraftSessionService sessionService) {
            this.sessionService = sessionService;
        }
    }
}

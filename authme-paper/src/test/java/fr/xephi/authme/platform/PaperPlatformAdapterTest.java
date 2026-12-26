package fr.xephi.authme.platform;

import fr.xephi.authme.listener.BlockListener;
import fr.xephi.authme.listener.EntityListener;
import fr.xephi.authme.listener.PaperChatListener;
import fr.xephi.authme.listener.PaperCommandTreeListener;
import fr.xephi.authme.listener.PaperDialogFlowListener;
import fr.xephi.authme.listener.PaperProxyAutoLoginListener;
import fr.xephi.authme.listener.PaperLoginValidationListener;
import fr.xephi.authme.listener.PaperPlayerSpawnLocationListener;
import fr.xephi.authme.listener.PlayerListener;
import fr.xephi.authme.listener.PlayerOpenSignListener;
import fr.xephi.authme.listener.ServerListener;
import fr.xephi.authme.process.register.RegisterSecondaryArgument;
import fr.xephi.authme.process.register.RegistrationType;
import io.papermc.paper.configuration.ServerConfiguration;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerKickEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

public class PaperPlatformAdapterTest {

    private final PaperPlatformAdapter adapter = new PaperPlatformAdapter();
    private final DialogWindowSpec dialog = new DialogWindowSpec("Title",
        List.of(new DialogInputSpec("password", "Password", 100)),
        "Submit",
        "Cancel",
        false,
        false,
        null);

    @Test
    public void getPlatformNameReturnsExpectedValue() {
        assertThat(adapter.getPlatformName(), is("paper-1.21"));
    }

    @Test
    public void getCompatibilityErrorReturnsNullForCompatibleClasspath() {
        assertThat(adapter.getCompatibilityError(), is((String) null));
    }

    @Test
    public void isDialogSupportedReturnsTrueWhenApiIsOnClasspath() {
        // The Paper dialog API is a test dependency, so DIALOG_AVAILABLE is true
        assertThat(adapter.isDialogSupported(), is(true));
    }

    @Test
    public void getListenersContainsCoreAndPaperListeners() {
        List<Class<? extends Listener>> listeners = adapter.getListeners();

        assertThat(listeners, containsInAnyOrder(
            PlayerListener.class,
            BlockListener.class,
            EntityListener.class,
            ServerListener.class,
            PaperChatListener.class,
            PaperCommandTreeListener.class,
            PaperDialogFlowListener.class,
            PaperProxyAutoLoginListener.class,
            PaperPlayerSpawnLocationListener.class,
            PaperLoginValidationListener.class,
            PlayerOpenSignListener.class));
    }

    @Test
    public void showLoginDialogDelegatesToPaperDialogHelper() {
        // given
        Player player = mock(Player.class);

        // when / then - PaperDialogHelper uses Paper API calls that require a running server.
        // Use mockStatic to verify delegation without invoking the full Paper server stack.
        try (MockedStatic<PaperDialogHelper> helperMock = mockStatic(PaperDialogHelper.class)) {
            adapter.showLoginDialog(player, dialog);

            helperMock.verify(() -> PaperDialogHelper.showLoginDialog(player, dialog));
        }
    }

    @Test
    public void showTotpDialogDelegatesToPaperDialogHelper() {
        // given
        Player player = mock(Player.class);

        // when / then
        try (MockedStatic<PaperDialogHelper> helperMock = mockStatic(PaperDialogHelper.class)) {
            adapter.showTotpDialog(player, dialog);

            helperMock.verify(() -> PaperDialogHelper.showTotpDialog(player, dialog));
        }
    }

    @Test
    public void showRegisterDialogDelegatesToPaperDialogHelper() {
        // given
        Player player = mock(Player.class);

        // when / then
        try (MockedStatic<PaperDialogHelper> helperMock = mockStatic(PaperDialogHelper.class)) {
            adapter.showRegisterDialog(player, RegistrationType.EMAIL, RegisterSecondaryArgument.CONFIRMATION, dialog);

            helperMock.verify(() -> PaperDialogHelper.showRegisterDialog(
                eq(player),
                eq(RegistrationType.EMAIL),
                eq(RegisterSecondaryArgument.CONFIRMATION),
                eq(dialog)));
        }
    }

    @Test
    public void teleportPlayerCallsTeleportAsync() {
        // given
        Player player = mock(Player.class);
        given(player.getUniqueId()).willReturn(UUID.randomUUID());
        Location location = mock(Location.class);
        given(player.teleportAsync(location)).willReturn(new CompletableFuture<>());

        // when
        adapter.teleportPlayer(player, location);

        // then
        verify(player).teleportAsync(location);
    }

    @Test
    public void getKickReasonReturnsPlainTextFromComponent() {
        // given
        // PlayerKickEvent is not final; reason() is a Paper API method, stubable with Mockito 5
        PlayerKickEvent event = mock(PlayerKickEvent.class);
        given(event.reason()).willReturn(Component.text("You were kicked"));

        // when
        String reason = adapter.getKickReason(event);

        // then
        assertThat(reason, is("You were kicked"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void isProxyForwardingEnabledReturnsPaperServerConfigValue(boolean proxyEnabled) {
        // given
        Server server = mock(Server.class);
        ServerConfiguration serverConfig = mock(ServerConfiguration.class);
        given(server.getServerConfig()).willReturn(serverConfig);
        given(serverConfig.isProxyEnabled()).willReturn(proxyEnabled);

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getServer).thenReturn(server);

            // when
            boolean result = adapter.isProxyForwardingEnabled();

            // then
            assertThat(result, is(proxyEnabled));
        }
    }
}



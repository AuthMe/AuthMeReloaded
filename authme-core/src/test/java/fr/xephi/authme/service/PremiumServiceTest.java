package fr.xephi.authme.service;

import fr.xephi.authme.TestHelper;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.data.auth.PlayerCache;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.message.Messages;
import fr.xephi.authme.service.bungeecord.BungeeSender;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.PremiumSettings;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static fr.xephi.authme.service.BukkitServiceTestHelper.setBukkitServiceToRunTaskOptionallyAsync;
import static fr.xephi.authme.service.BukkitServiceTestHelper.setBukkitServiceToScheduleSyncEntityTaskFromOptionallyAsyncTask;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Test for {@link PremiumService#enablePremiumAdmin}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class PremiumServiceTest {

    private static final String NAME = "Bobby";
    private static final UUID MOJANG_UUID = UUID.randomUUID();

    @InjectMocks
    private PremiumService premiumService;

    @Mock
    private Settings settings;

    @Mock
    private DataSource dataSource;

    @Mock
    private PlayerCache playerCache;

    @Mock
    private Messages messages;

    @Mock
    private BukkitService bukkitService;

    @Mock
    private BungeeSender bungeeSender;

    @Mock
    private MojangApiService mojangApiService;

    @Mock
    private PendingPremiumCache pendingPremiumCache;

    @Mock
    private CommandSender sender;

    @Mock
    private Player onlinePlayer;

    @BeforeAll
    static void initLogger() {
        TestHelper.setupLogger();
    }

    @BeforeEach
    void setUp() {
        given(settings.getProperty(PremiumSettings.ENABLE_PREMIUM)).willReturn(true);
        setBukkitServiceToRunTaskOptionallyAsync(bukkitService);
        given(dataSource.getAuth(NAME)).willReturn(PlayerAuth.builder().name("bobby").build());
        given(mojangApiService.fetchUuidByName(NAME)).willReturn(Optional.of(MOJANG_UUID));
        given(pendingPremiumCache.addPending(NAME, MOJANG_UUID)).willReturn(List.of());
    }

    @Test
    void shouldHoldOfflineUuidPlayerAsPendingAndKickOnceAfterNotifyingProxy() {
        setBukkitServiceToScheduleSyncEntityTaskFromOptionallyAsyncTask(bukkitService);
        given(bukkitService.getPlayerExact(NAME)).willReturn(onlinePlayer);
        given(onlinePlayer.getUniqueId()).willReturn(offlineUuid());
        given(messages.retrieveSingle(onlinePlayer, MessageKey.PREMIUM_PENDING_KICK)).willReturn("reconnect");

        premiumService.enablePremiumAdmin(sender, NAME);

        InOrder inOrder = inOrder(bungeeSender, bukkitService, onlinePlayer);
        inOrder.verify(bungeeSender).sendPremiumPendingSet(NAME);
        inOrder.verify(bukkitService).scheduleSyncTaskFromOptionallyAsyncTask(eq(onlinePlayer), any(Runnable.class));
        inOrder.verify(onlinePlayer).kickPlayer("reconnect");
        verify(onlinePlayer).kickPlayer(anyString());
        verify(messages).send(sender, MessageKey.PREMIUM_ADMIN_PENDING, NAME);
        verify(messages, never()).send(sender, MessageKey.PREMIUM_ADMIN_IMPOSTOR_KICKED, NAME);
        verify(dataSource, never()).updatePremiumUuid(any());
    }

    @Test
    void shouldSaveMatchingMojangUuidDirectly() {
        given(bukkitService.getPlayerExact(NAME)).willReturn(onlinePlayer);
        given(onlinePlayer.getUniqueId()).willReturn(MOJANG_UUID);
        given(dataSource.updatePremiumUuid(any())).willReturn(true);

        premiumService.enablePremiumAdmin(sender, NAME);

        verify(dataSource).updatePremiumUuid(any());
        verify(bungeeSender).sendPremiumSet(NAME);
        verify(messages).send(sender, MessageKey.PREMIUM_ADMIN_ENABLE_SUCCESS, NAME);
        verify(pendingPremiumCache, never()).addPending(anyString(), any());
        verify(onlinePlayer, never()).kickPlayer(anyString());
    }

    @Test
    void shouldKickImpostorWithDifferentMojangUuidAfterNotifyingProxy() {
        setBukkitServiceToScheduleSyncEntityTaskFromOptionallyAsyncTask(bukkitService);
        given(bukkitService.getPlayerExact(NAME)).willReturn(onlinePlayer);
        given(onlinePlayer.getUniqueId()).willReturn(UUID.randomUUID());
        given(messages.retrieveSingle(onlinePlayer, MessageKey.PREMIUM_ADMIN_KICK_REASON)).willReturn("impostor");

        premiumService.enablePremiumAdmin(sender, NAME);

        InOrder inOrder = inOrder(bungeeSender, onlinePlayer);
        inOrder.verify(bungeeSender).sendPremiumPendingSet(NAME);
        inOrder.verify(onlinePlayer).kickPlayer("impostor");
        verify(onlinePlayer).kickPlayer(anyString());
        verify(messages).send(sender, MessageKey.PREMIUM_ADMIN_IMPOSTOR_KICKED, NAME);
        verify(messages).send(sender, MessageKey.PREMIUM_ADMIN_PENDING, NAME);
        verify(dataSource, never()).updatePremiumUuid(any());
    }

    @Test
    void shouldHoldOfflinePlayerAsPendingWithoutKick() {
        given(bukkitService.getPlayerExact(NAME)).willReturn(null);

        premiumService.enablePremiumAdmin(sender, NAME);

        verify(pendingPremiumCache).addPending(NAME, MOJANG_UUID);
        verify(bungeeSender).sendPremiumPendingSet(NAME);
        verify(messages).send(sender, MessageKey.PREMIUM_ADMIN_PENDING, NAME);
        verify(bukkitService, never()).scheduleSyncTaskFromOptionallyAsyncTask(any(Player.class), any(Runnable.class));
    }

    private static UUID offlineUuid() {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + NAME).getBytes(StandardCharsets.UTF_8));
    }
}

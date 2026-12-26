package fr.xephi.authme.listener;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import fr.xephi.authme.command.CommandDescription;
import fr.xephi.authme.command.CommandInitializer;
import fr.xephi.authme.permission.AdminPermission;
import fr.xephi.authme.permission.PermissionNode;
import fr.xephi.authme.permission.PermissionsManager;
import fr.xephi.authme.permission.PlayerPermission;
import fr.xephi.authme.platform.PaperBrigadierCommandRegistrar;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Test for {@link PaperCommandTreeListener}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PaperCommandTreeListenerTest {

    private static final String FALLBACK = PaperBrigadierCommandRegistrar.FALLBACK_ARGUMENT_NAME;

    @InjectMocks
    private PaperCommandTreeListener listener;

    @Mock
    private CommandInitializer commandInitializer;
    @Mock
    private PermissionsManager permissionsManager;
    @Mock
    private Player player;

    private RootCommandNode<CommandSourceStack> root;

    @BeforeEach
    public void createCommandTree() {
        List<CommandDescription> commands = List.of(
            createCommand(null, List.of("authme"),
                createCommand(AdminPermission.ACCOUNTS, List.of("accounts", "account")),
                createCommand(AdminPermission.GET_IP, List.of("getip", "ip")),
                createCommand(null, List.of("version", "about"))),
            createCommand(null, List.of("email", "mail"),
                createCommand(PlayerPermission.ADD_EMAIL, List.of("add", "addemail")),
                createCommand(PlayerPermission.CHANGE_EMAIL, List.of("change"))));
        given(commandInitializer.getCommands()).willReturn(commands);

        root = new RootCommandNode<>();
        for (CommandDescription command : commands) {
            for (String label : command.getLabels()) {
                root.addChild(createNode(label, command));
                root.addChild(createNode("authme:" + label, command));
            }
        }
    }

    @Test
    public void shouldOnlyKeepSubcommandsWithPermission() {
        // given
        grantPermissions(AdminPermission.GET_IP, PlayerPermission.CHANGE_EMAIL);

        // when
        listener.onSendCommands(createEvent(true, false));

        // then
        for (String label : List.of("authme", "authme:authme")) {
            assertThat(getChildren(label), containsInAnyOrder("getip", "ip", "version", "about", FALLBACK));
        }
        for (String label : List.of("email", "mail", "authme:email", "authme:mail")) {
            assertThat(getChildren(label), containsInAnyOrder("change", FALLBACK));
        }
    }

    @Test
    public void shouldHandleEventThatIsOnlyFiredOnMainThread() {
        // given
        grantPermissions();

        // when
        listener.onSendCommands(createEvent(false, false));

        // then
        assertThat(getChildren("authme"), containsInAnyOrder("version", "about", FALLBACK));
        assertThat(getChildren("email"), containsInAnyOrder(FALLBACK));
    }

    @Test
    public void shouldIgnoreSecondEventForSameTree() {
        // given / when
        listener.onSendCommands(createEvent(false, true));

        // then
        verifyNoInteractions(permissionsManager);
        assertThat(getChildren("authme"), hasItems("accounts", "getip"));
    }

    @Test
    public void shouldNotChangeCommandOfOtherPlugin() {
        // given
        grantPermissions();
        root.getChildren().removeIf(node -> "email".equals(node.getName()));
        root.addChild(LiteralArgumentBuilder.<CommandSourceStack>literal("email")
            .then(LiteralArgumentBuilder.literal("add"))
            .then(LiteralArgumentBuilder.literal("send")).build());

        // when
        listener.onSendCommands(createEvent(true, false));

        // then
        assertThat(getChildren("email"), containsInAnyOrder("add", "send"));
    }

    private void grantPermissions(PermissionNode... permissions) {
        Set<PermissionNode> grantedPermissions = Set.of(permissions);
        given(permissionsManager.hasPermission(eq(player), nullable(PermissionNode.class))).willAnswer(invocation -> {
            PermissionNode permission = invocation.getArgument(1);
            return permission == null || grantedPermissions.contains(permission);
        });
    }

    private AsyncPlayerSendCommandsEvent<CommandSourceStack> createEvent(boolean isAsync, boolean hasFiredAsync) {
        AsyncPlayerSendCommandsEvent<CommandSourceStack> event = mock();
        given(event.isAsynchronous()).willReturn(isAsync);
        given(event.hasFiredAsync()).willReturn(hasFiredAsync);
        given(event.getPlayer()).willReturn(player);
        given(event.getCommandNode()).willReturn(root);
        return event;
    }

    private List<String> getChildren(String label) {
        return root.getChild(label).getChildren().stream().map(CommandNode::getName).toList();
    }

    private static CommandDescription createCommand(PermissionNode permission, List<String> labels,
                                                    CommandDescription... children) {
        CommandDescription command = mock(CommandDescription.class);
        given(command.getLabels()).willReturn(labels);
        given(command.getPermission()).willReturn(permission);
        given(command.getChildren()).willReturn(List.of(children));
        return command;
    }

    private static CommandNode<CommandSourceStack> createNode(String label, CommandDescription command) {
        LiteralArgumentBuilder<CommandSourceStack> builder = LiteralArgumentBuilder.literal(label);
        if (!command.getChildren().isEmpty()) {
            for (CommandDescription child : command.getChildren()) {
                child.getLabels().forEach(childLabel -> builder.then(createNode(childLabel, child)));
            }
            builder.then(RequiredArgumentBuilder.argument(FALLBACK, StringArgumentType.greedyString()));
        }
        return builder.build();
    }
}

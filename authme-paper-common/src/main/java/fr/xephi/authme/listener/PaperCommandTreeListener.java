package fr.xephi.authme.listener;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import fr.xephi.authme.command.CommandDescription;
import fr.xephi.authme.command.CommandInitializer;
import fr.xephi.authme.permission.PermissionsManager;
import fr.xephi.authme.platform.PaperBrigadierCommandRegistrar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import javax.inject.Inject;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Removes the subcommands a player has no permission for from the command tree sent to the client,
 * so that they are not suggested by the tab completion.
 * <p>
 * The commands themselves are registered without a Brigadier requirement: the server would otherwise reject the input
 * with its own syntax error and players would no longer be told that they lack the permission.
 */
public class PaperCommandTreeListener implements Listener {

    private static final String COMMAND_NAMESPACE = "authme:";

    @Inject
    private CommandInitializer commandInitializer;

    @Inject
    private PermissionsManager permissionsManager;

    PaperCommandTreeListener() {
    }

    @EventHandler
    public void onSendCommands(AsyncPlayerSendCommandsEvent<?> event) {
        // Paper fires this event twice for the same tree: first asynchronously, then on the main thread
        if (event.isAsynchronous() || !event.hasFiredAsync()) {
            for (CommandDescription command : commandInitializer.getCommands()) {
                removeForbiddenChildren(event.getPlayer(), event.getCommandNode(), command);
            }
        }
    }

    private void removeForbiddenChildren(Player player, RootCommandNode<?> root, CommandDescription command) {
        Set<String> forbiddenLabels = command.getChildren().stream()
            .filter(child -> !permissionsManager.hasPermission(player, child.getPermission()))
            .flatMap(child -> child.getLabels().stream())
            .collect(Collectors.toSet());

        for (String label : command.getLabels()) {
            removeChildren(root.getChild(label), forbiddenLabels);
            removeChildren(root.getChild(COMMAND_NAMESPACE + label), forbiddenLabels);
        }
    }

    private static void removeChildren(CommandNode<?> node, Set<String> labels) {
        // The label may belong to another plugin's command, which does not have our fallback argument
        if (node != null && node.getChild(PaperBrigadierCommandRegistrar.FALLBACK_ARGUMENT_NAME) != null) {
            node.getChildren().removeIf(child -> labels.contains(child.getName()));
        }
    }
}

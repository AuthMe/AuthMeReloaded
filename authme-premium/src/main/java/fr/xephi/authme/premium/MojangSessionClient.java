package fr.xephi.authme.premium;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client for Mojang's {@code hasJoined} session endpoint.
 */
public class MojangSessionClient {

    private static final String HAS_JOINED_URL = "https://sessionserver.mojang.com/session/minecraft/hasJoined";
    private static final Pattern UUID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");

    private final Consumer<String> warningLogger;

    public MojangSessionClient(Consumer<String> warningLogger) {
        this.warningLogger = warningLogger;
    }

    /**
     * Checks that the player has joined the server with the given server id.
     *
     * @param username the player name
     * @param serverId the server id derived from the login handshake
     * @return the Mojang UUID on a valid session, or empty on any failure
     */
    public Optional<UUID> hasJoined(String username, String serverId) {
        try {
            HttpURLConnection connection = (HttpURLConnection)
                new URL(HAS_JOINED_URL + "?username=" + username + "&serverId=" + serverId).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NO_CONTENT || code == HttpURLConnection.HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            if (code != HttpURLConnection.HTTP_OK) {
                warningLogger.accept("Mojang hasJoined returned " + code + " for '" + username + "'");
                return Optional.empty();
            }
            return parseUuid(readBody(connection), username);
        } catch (IOException e) {
            warningLogger.accept("Failed to contact Mojang session server for '" + username + "': " + e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<UUID> parseUuid(String body, String username) {
        Matcher matcher = UUID_PATTERN.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String raw = matcher.group(1);
        String dashed = raw.substring(0, 8) + "-" + raw.substring(8, 12) + "-"
            + raw.substring(12, 16) + "-" + raw.substring(16, 20) + "-" + raw.substring(20);
        try {
            return Optional.of(UUID.fromString(dashed));
        } catch (IllegalArgumentException e) {
            warningLogger.accept("Mojang returned an unparseable UUID for '" + username + "': " + raw);
            return Optional.empty();
        }
    }

    private static String readBody(HttpURLConnection connection) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
        }
        return builder.toString();
    }
}

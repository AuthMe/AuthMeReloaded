package fr.xephi.authme.listener.packetevents;

import fr.xephi.authme.premium.MojangSessionClient;
import org.bukkit.Server;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Checks Mojang sessions through the session service of the server, or queries Mojang directly if it cannot be used.
 */
final class ServerSessionClient extends MojangSessionClient {

    private static final String[] SESSION_SERVICE_CLASSES = {
        "com.mojang.authlib.minecraft.SessionService", "com.mojang.authlib.minecraft.MinecraftSessionService"};

    private final Object minecraftServer;
    private final Field field;
    private final Method recordAccessor;
    private final Method hasJoinedServer;
    private final Consumer<String> warningLogger;

    private ServerSessionClient(Object minecraftServer, Field field, Method recordAccessor, Method hasJoinedServer,
                                Consumer<String> warningLogger) {
        super(warningLogger);
        this.minecraftServer = minecraftServer;
        this.field = field;
        this.recordAccessor = recordAccessor;
        this.hasJoinedServer = hasJoinedServer;
        this.warningLogger = warningLogger;
    }

    /**
     * Creates a session client using the session service of the given Bukkit server.
     *
     * @param server        the Bukkit server
     * @param warningLogger logger for warnings
     * @return the session client
     */
    static MojangSessionClient create(Server server, Consumer<String> warningLogger) {
        Object minecraftServer;
        try {
            minecraftServer = server.getClass().getMethod("getServer").invoke(server);
        } catch (ReflectiveOperationException | RuntimeException e) {
            warningLogger.accept("Cannot access the Minecraft server, querying Mojang directly: " + e);
            minecraftServer = null;
        }
        return fromMinecraftServer(minecraftServer, warningLogger);
    }

    /**
     * Creates a session client using the session service held by the given server, or a client querying Mojang
     * directly if the server holds no supported session service.
     *
     * @param minecraftServer the Minecraft server instance, or null
     * @param warningLogger   logger for warnings
     * @return the session client
     */
    static MojangSessionClient fromMinecraftServer(Object minecraftServer, Consumer<String> warningLogger) {
        if (minecraftServer == null) {
            return new MojangSessionClient(warningLogger);
        }
        try {
            List<Class<?>> sessionServiceTypes = loadSessionServiceTypes(minecraftServer.getClass().getClassLoader());
            for (Class<?> type = minecraftServer.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    for (Class<?> sessionServiceType : sessionServiceTypes) {
                        Method accessor = findRecordAccessor(field.getType(), sessionServiceType);
                        if (accessor != null || sessionServiceType.isAssignableFrom(field.getType())) {
                            field.setAccessible(true);
                            if (accessor != null) {
                                accessor.setAccessible(true);
                            }
                            Method hasJoinedServer = sessionServiceType.getMethod("hasJoinedServer",
                                String.class, String.class, InetAddress.class);
                            return new ServerSessionClient(minecraftServer, field, accessor, hasJoinedServer,
                                warningLogger);
                        }
                    }
                }
            }
            warningLogger.accept("Found no session service on the server, querying Mojang directly");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            warningLogger.accept("Cannot use the session service of the server, querying Mojang directly: " + e);
        }
        return new MojangSessionClient(warningLogger);
    }

    @Override
    public Optional<UUID> hasJoined(String username, String serverId) {
        Object sessionService;
        try {
            Object value = field.get(minecraftServer);
            sessionService = recordAccessor == null || value == null ? value : recordAccessor.invoke(value);
        } catch (ReflectiveOperationException e) {
            warningLogger.accept("Cannot read the session service of the server, querying Mojang directly: " + e);
            return super.hasJoined(username, serverId);
        }
        if (sessionService == null) {
            return super.hasJoined(username, serverId);
        }
        try {
            Object result = hasJoinedServer.invoke(sessionService, username, serverId, null);
            return Optional.ofNullable(result == null ? null : profileId(result));
        } catch (InvocationTargetException e) {
            warningLogger.accept("Failed to contact the session server for '" + username + "': " + e.getCause());
            return Optional.empty();
        } catch (ReflectiveOperationException e) {
            warningLogger.accept("Cannot use the session service of the server, querying Mojang directly: " + e);
            return super.hasJoined(username, serverId);
        }
    }

    private static List<Class<?>> loadSessionServiceTypes(ClassLoader classLoader) {
        List<Class<?>> types = new ArrayList<>();
        for (String name : SESSION_SERVICE_CLASSES) {
            try {
                types.add(Class.forName(name, false, classLoader));
            } catch (ClassNotFoundException e) {
                continue;
            }
        }
        return types;
    }

    private static Method findRecordAccessor(Class<?> type, Class<?> sessionServiceType) {
        if (!type.isRecord()) {
            return null;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            if (sessionServiceType.isAssignableFrom(component.getType())) {
                return component.getAccessor();
            }
        }
        return null;
    }

    private static UUID profileId(Object profileResult) throws ReflectiveOperationException {
        Object profile = invoke(profileResult, "profile");
        if (profile == null) {
            return null;
        }
        Object id = hasMethod(profile, "id") ? invoke(profile, "id") : invoke(profile, "getId");
        return (UUID) id;
    }

    private static boolean hasMethod(Object target, String name) {
        try {
            target.getClass().getMethod(name);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static Object invoke(Object target, String name) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }
}

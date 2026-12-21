package com.mojang.authlib.minecraft;

import java.net.InetAddress;

/**
 * Test double for the session service of authlib 13+ (Minecraft 26.4+).
 */
public interface SessionService {

    Object hasJoinedServer(String profileName, String serverId, InetAddress address);
}

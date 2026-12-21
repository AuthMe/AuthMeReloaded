package com.mojang.authlib.minecraft;

import java.net.InetAddress;

/**
 * Test double for authlib's session service.
 */
public interface MinecraftSessionService {

    Object hasJoinedServer(String profileName, String serverId, InetAddress address);
}

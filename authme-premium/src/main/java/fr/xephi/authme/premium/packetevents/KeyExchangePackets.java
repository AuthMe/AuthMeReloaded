package fr.xephi.authme.premium.packetevents;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientEncryptionResponse;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerApplyOptions;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerEncryptionRequest;

/**
 * Minecraft 26.4+ login packets. Kept apart from {@link PremiumVerificationPacketListener} so that the
 * PacketEvents 2.15+ API it references is only loaded on servers using that protocol.
 */
final class KeyExchangePackets {

    private static final byte APPLY_ENCRYPTION_OPTION = 1;

    private KeyExchangePackets() {
    }

    static boolean isOptionsApplied(PacketReceiveEvent event) {
        return event.getPacketType() == PacketType.Login.Client.OPTIONS_APPLIED;
    }

    static void sendEncryptionRequest(User user, long salt, String serverId, byte[] publicKey) {
        user.sendPacket(new WrapperLoginServerEncryptionRequest(salt, serverId, publicKey, true));
    }

    static ClientKeyResponse readEncryptionResponse(PacketReceiveEvent event) {
        WrapperLoginClientEncryptionResponse wrapper = new WrapperLoginClientEncryptionResponse(event);
        return new ClientKeyResponse(wrapper.getClientKeyBytes().clone(), wrapper.getSignature().clone());
    }

    static void sendApplyEncryption(User user) {
        user.sendPacket(new WrapperLoginServerApplyOptions(APPLY_ENCRYPTION_OPTION));
    }

    record ClientKeyResponse(byte[] publicKey, byte[] signature) {
    }
}

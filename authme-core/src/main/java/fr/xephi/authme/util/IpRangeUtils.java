package fr.xephi.authme.util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collection;

/**
 * Utilities to match IP addresses against a list of IPs or CIDR ranges.
 */
public final class IpRangeUtils {

    private IpRangeUtils() {
    }

    /**
     * Checks whether the given IP matches any of the entries (plain IP or CIDR, IPv4 or IPv6).
     * Hostnames are never resolved.
     *
     * @param ip      the IP to check
     * @param entries list of IPs or CIDR ranges (e.g. "203.0.113.10", "192.168.0.0/24", "2001:db8::/32")
     * @return true if the IP matches at least one entry
     */
    public static boolean matchesAny(String ip, Collection<String> entries) {
        if (ip == null || entries == null || entries.isEmpty()) {
            return false;
        }
        byte[] address = toBytes(ip);
        if (address == null) {
            return false;
        }
        for (String entry : entries) {
            if (matches(address, entry)) {
                return true;
            }
        }
        return false;
    }

    static boolean matches(byte[] address, String entry) {
        if (entry == null || entry.trim().isEmpty()) {
            return false;
        }
        String value = entry.trim();
        String base = value;
        int prefix = -1;
        int slash = value.indexOf('/');
        if (slash >= 0) {
            base = value.substring(0, slash);
            try {
                prefix = Integer.parseInt(value.substring(slash + 1));
            } catch (NumberFormatException e) {
                return false;
            }
        }

        byte[] network = toBytes(base);
        if (network == null || network.length != address.length) {
            return false;
        }
        int maxBits = network.length * 8;
        if (prefix < 0) {
            prefix = maxBits;
        } else if (prefix > maxBits) {
            return false;
        }

        int fullBytes = prefix / 8;
        int remainingBits = prefix % 8;
        for (int i = 0; i < fullBytes; i++) {
            if (network[i] != address[i]) {
                return false;
            }
        }
        if (remainingBits == 0) {
            return true;
        }
        int mask = (0xFF << (8 - remainingBits)) & 0xFF;
        return (network[fullBytes] & mask) == (address[fullBytes] & mask);
    }

    private static byte[] toBytes(String literal) {
        String value = literal.trim();
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        int zoneIndex = value.indexOf('%');
        if (zoneIndex >= 0) {
            value = value.substring(0, zoneIndex);
        }

        if (value.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            String[] parts = value.split("\\.");
            byte[] bytes = new byte[4];
            for (int i = 0; i < 4; i++) {
                int octet = Integer.parseInt(parts[i]);
                if (octet > 255) {
                    return null;
                }
                bytes[i] = (byte) octet;
            }
            return bytes;
        }

        // IPv6 literal only: never pass anything that could be a hostname to InetAddress (no DNS lookups)
        if (value.indexOf(':') >= 0 && value.matches("[0-9a-fA-F:.]+")) {
            try {
                return InetAddress.getByName(value).getAddress();
            } catch (UnknownHostException e) {
                return null;
            }
        }
        return null;
    }
}

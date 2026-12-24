package com.manacommunity.parking.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Identifies gate cameras and EV chargers, which have no user login. Each society has its own secret,
 * and the secret alone decides which society a device speaks for.
 */
@Component
public class DeviceKeys {

    private static final int MIN_LENGTH = 32;

    private final Map<Long, byte[]> gates;
    private final Map<Long, byte[]> chargers;

    public DeviceKeys(@Value("${app.devices.gate-keys:}") String gateKeys,
                      @Value("${app.devices.charger-keys:}") String chargerKeys) {
        this.gates = parse("app.devices.gate-keys", gateKeys);
        this.chargers = parse("app.devices.charger-keys", chargerKeys);
    }

    public Long gateCommunity(String key) {
        return communityOf(gates, key);
    }

    public Long chargerCommunity(String key) {
        return communityOf(chargers, key);
    }

    private static Long communityOf(Map<Long, byte[]> keys, String key) {
        if (key != null) {
            byte[] sent = key.getBytes(StandardCharsets.UTF_8);
            for (Map.Entry<Long, byte[]> entry : keys.entrySet()) {
                if (MessageDigest.isEqual(entry.getValue(), sent)) return entry.getKey();
            }
        }
        throw new BadCredentialsException("Unknown or missing device key");
    }

    /** Stops the service from starting on a bad setting. Messages never contain the setting's value. */
    private static Map<Long, byte[]> parse(String setting, String value) {
        Map<Long, byte[]> keys = new LinkedHashMap<>();
        for (String entry : value.split(",")) {
            if (entry.isBlank()) continue;
            int colon = entry.indexOf(':');
            String community = colon < 0 ? "" : entry.substring(0, colon).trim();
            if (!community.matches("[0-9]{1,18}")) {
                throw new IllegalStateException(setting + " must look like communityId:secret,communityId:secret");
            }
            String secret = entry.substring(colon + 1).trim();
            if (secret.length() < MIN_LENGTH) {
                throw new IllegalStateException(setting + ": the secret of community " + community
                        + " needs at least " + MIN_LENGTH + " characters");
            }
            byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
            if (keys.values().stream().anyMatch(other -> MessageDigest.isEqual(other, bytes))
                    || keys.put(Long.valueOf(community), bytes) != null) {
                throw new IllegalStateException(setting + ": community " + community
                        + " repeats a community or a secret; each society needs its own");
            }
        }
        return keys;
    }
}

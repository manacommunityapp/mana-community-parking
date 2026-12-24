package com.manacommunity.parking.unit;

import com.manacommunity.parking.security.DeviceKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceKeysTest {

    private static final String A = "a".repeat(32), B = "b".repeat(32);

    @Test
    void theSecretDecidesTheSociety() {
        DeviceKeys keys = new DeviceKeys("7:" + A + ", 8:" + B, "");
        assertThat(keys.gateCommunity(A)).isEqualTo(7L);
        assertThat(keys.gateCommunity(B)).isEqualTo(8L);
        assertThatThrownBy(() -> keys.gateCommunity(A + "x")).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> keys.gateCommunity(null)).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> keys.chargerCommunity(A)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void withoutKeysEveryDeviceIsRefused() {
        DeviceKeys keys = new DeviceKeys("", "");
        assertThatThrownBy(() -> keys.gateCommunity("")).isInstanceOf(BadCredentialsException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "secretsecretsecretsecretsecretsecret",
            "x:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "7:short-secret",
            "7:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa,8:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "7:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa,7:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"})
    void badSettingsStopTheServiceWithoutPrintingTheSecret(String setting) {
        assertThatThrownBy(() -> new DeviceKeys(setting, ""))
                .isInstanceOf(IllegalStateException.class)
                .message().doesNotContain("secretsecret", "aaaa", "bbbb", "short-secret");
    }
}

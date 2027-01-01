package fr.xephi.authme.util;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Test for {@link IpRangeUtils}.
 */
class IpRangeUtilsTest {

    @Test
    void shouldMatchExactIpv4Address() {
        List<String> entries = Collections.singletonList("203.0.113.10");

        assertThat(IpRangeUtils.matchesAny("203.0.113.10", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("203.0.113.11", entries), equalTo(false));
    }

    @Test
    void shouldMatchIpv4CidrRanges() {
        List<String> entries = Arrays.asList("192.168.0.0/24", "10.0.0.0/8", "172.16.0.0/12");

        assertThat(IpRangeUtils.matchesAny("192.168.0.1", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("192.168.0.255", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("192.168.1.1", entries), equalTo(false));
        assertThat(IpRangeUtils.matchesAny("10.200.3.4", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("172.31.255.255", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("172.32.0.1", entries), equalTo(false));
    }

    @Test
    void shouldMatchIpv6AddressesAndRanges() {
        List<String> entries = Arrays.asList("2001:db8::10", "2001:db8:abcd::/48");

        assertThat(IpRangeUtils.matchesAny("2001:db8::10", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("2001:0db8:0000:0000:0000:0000:0000:0010", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("2001:db8::11", entries), equalTo(false));
        assertThat(IpRangeUtils.matchesAny("2001:db8:abcd:1234::1", entries), equalTo(true));
        assertThat(IpRangeUtils.matchesAny("2001:db8:abce::1", entries), equalTo(false));
    }

    @Test
    void shouldMatchEverythingForZeroPrefix() {
        assertThat(IpRangeUtils.matchesAny("94.32.34.5", Collections.singletonList("0.0.0.0/0")), equalTo(true));
    }

    @Test
    void shouldNotMatchAcrossAddressFamilies() {
        assertThat(IpRangeUtils.matchesAny("2001:db8::1", Collections.singletonList("0.0.0.0/0")), equalTo(false));
        assertThat(IpRangeUtils.matchesAny("10.0.0.1", Collections.singletonList("::/0")), equalTo(false));
    }

    @Test
    void shouldIgnoreInvalidEntries() {
        List<String> entries = Arrays.asList("", "  ", "not-an-ip", "example.com", "999.1.1.1",
            "1.2.3.4/33", "1.2.3.4/abc", null);

        assertThat(IpRangeUtils.matchesAny("1.2.3.4", entries), equalTo(false));
        assertThat(IpRangeUtils.matchesAny("999.1.1.1", entries), equalTo(false));
    }

    @Test
    void shouldHandleEmptyOrNullInput() {
        assertThat(IpRangeUtils.matchesAny("1.2.3.4", Collections.emptyList()), equalTo(false));
        assertThat(IpRangeUtils.matchesAny("1.2.3.4", null), equalTo(false));
        assertThat(IpRangeUtils.matchesAny(null, Collections.singletonList("1.2.3.4")), equalTo(false));
    }

    @Test
    void shouldTrimEntries() {
        assertThat(IpRangeUtils.matchesAny("1.2.3.4", Collections.singletonList("  1.2.3.0/24 ")), equalTo(true));
    }
}

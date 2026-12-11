package com.investary.research.download;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayDeque;
import java.util.Deque;

import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RestrictedAddressDnsResolverTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254", "100.64.0.1",
            "0.0.0.0", "224.0.0.1", "255.255.255.255", "192.0.2.10", "198.18.0.1", "198.19.255.1", "192.0.0.8", "198.51.100.7",
            "203.0.113.9", "100.127.255.254", "240.0.0.1",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "2001:db8::1"})
    void restrictedAddresses(String address) throws Exception {
        assertThat(RestrictedAddressDnsResolver.isRestricted(InetAddress.getByName(address))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"203.113.131.1", "8.8.8.8", "172.32.0.1", "172.15.255.255", "100.128.0.1", "100.63.255.255", "169.253.0.1",
            "192.169.0.1", "192.0.1.1", "192.0.3.1", "198.17.0.1", "198.20.0.1", "198.51.101.1", "203.0.114.1", "223.255.255.254",
            "2606:4700::6810:85e5", "2001:db9::1", "2001:da8::1", "64:ff9b::808:808", "64:ff9c::a00:1", "64:ff9b:1::a00:1"})
    void publicAddresses(String address) throws Exception {
        assertThat(RestrictedAddressDnsResolver.isRestricted(InetAddress.getByName(address))).isFalse();
    }

    /**
     * The JDK turns "::ffff:a.b.c.d" text into an Inet4Address, so IPv4-mapped and IPv4-compatible IPv6 addresses are
     * built from raw bytes: a resolver may return them that way.
     */
    @Test
    void embeddedIpv4AddressesAreCheckedInsideIpv6() throws Exception {
        assertThat(RestrictedAddressDnsResolver.isRestricted(ipv6(0xff, 0xff, 127, 0, 0, 1))).as("mapped loopback").isTrue();
        assertThat(RestrictedAddressDnsResolver.isRestricted(ipv6(0xff, 0xff, 8, 8, 8, 8))).as("mapped public").isFalse();
        assertThat(RestrictedAddressDnsResolver.isRestricted(ipv6(0, 0, 10, 0, 0, 1))).as("compatible private").isTrue();
        assertThat(RestrictedAddressDnsResolver.isRestricted(ipv6(0, 0, 8, 8, 4, 4))).as("compatible public").isFalse();
        assertThat(RestrictedAddressDnsResolver.isRestricted(ipv6(0xff, 0xfe, 10, 0, 0, 1))).as("not a mapping prefix").isFalse();
    }

    @Test
    void anEmptyAnswerIsAnUnknownHost() {
        var resolver = new RestrictedAddressDnsResolver(fixed(), false);
        assertThatThrownBy(() -> resolver.resolve("nothing.example")).isInstanceOf(UnknownHostException.class);

        DnsResolver nulls = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) {
                return null;
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return "canonical." + host;
            }
        };
        var nullResolver = new RestrictedAddressDnsResolver(nulls, true);
        assertThatThrownBy(() -> nullResolver.resolve("null.example")).isInstanceOf(UnknownHostException.class);
    }

    @Test
    void socketAddressesKeepThePortAndCanonicalNamesAreDelegated() throws Exception {
        var resolver = new RestrictedAddressDnsResolver(fixed("8.8.8.8", "1.1.1.1"), false);

        assertThat(resolver.resolve("public.example", 8443)).extracting(a -> a.getAddress().getHostAddress() + ":" + a.getPort())
                .containsExactly("8.8.8.8:8443", "1.1.1.1:8443");
        assertThat(resolver.resolveCanonicalHostname("public.example")).isEqualTo("public.example");
        assertThatThrownBy(() -> new RestrictedAddressDnsResolver(fixed("10.0.0.1"), false).resolve("private.example", 443))
                .isInstanceOf(BlockedAddressException.class);
    }

    private static InetAddress ipv6(int b10, int b11, int a, int b, int c, int d) throws UnknownHostException {
        byte[] bytes = new byte[16];
        bytes[10] = (byte) b10;
        bytes[11] = (byte) b11;
        bytes[12] = (byte) a;
        bytes[13] = (byte) b;
        bytes[14] = (byte) c;
        bytes[15] = (byte) d;
        return java.net.Inet6Address.getByAddress(null, bytes, -1);
    }

    @Test
    void rejectsHostWhenAnyResolvedAddressIsRestricted() {
        var resolver = new RestrictedAddressDnsResolver(fixed("8.8.8.8", "10.0.0.5"), false);

        assertThatThrownBy(() -> resolver.resolve("mixed.example")).isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void checksEveryResolutionSoDnsRebindingIsBlocked() throws Exception {
        Deque<String> answers = new ArrayDeque<>();
        answers.add("8.8.8.8");
        answers.add("127.0.0.1");
        DnsResolver rebinding = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                return new InetAddress[] {InetAddress.getByName(answers.removeFirst())};
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };
        var resolver = new RestrictedAddressDnsResolver(rebinding, false);

        assertThat(resolver.resolve("rebind.example")).extracting(InetAddress::getHostAddress).containsExactly("8.8.8.8");
        assertThatThrownBy(() -> resolver.resolve("rebind.example")).isInstanceOf(BlockedAddressException.class);
    }

    @Test
    void privateNetworksCanBeAllowedForLocalTesting() throws Exception {
        var resolver = new RestrictedAddressDnsResolver(fixed("127.0.0.1"), true);

        assertThat(resolver.resolve("localhost")).hasSize(1);
    }

    private static DnsResolver fixed(String... addresses) {
        return new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                InetAddress[] result = new InetAddress[addresses.length];
                for (int i = 0; i < addresses.length; i++) {
                    result[i] = InetAddress.getByName(addresses[i]);
                }
                return result;
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };
    }
}

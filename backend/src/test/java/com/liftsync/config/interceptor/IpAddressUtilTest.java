package com.liftsync.config.interceptor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import com.liftsync.util.IpAddressUtil;

import static org.assertj.core.api.Assertions.assertThat;

// The address the rate limiter keys on (RateLimiterInterceptor.resolveClientKey).
class IpAddressUtilTest {

    private static MockHttpServletRequest from(String peer) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        return request;
    }

    @Test
    @DisplayName("A client connecting straight in can't choose its address with a header")
    void directClient_headersIgnored() {
        MockHttpServletRequest request = from("203.0.113.9");
        request.addHeader("X-Forwarded-For", "6.6.6.6");
        request.addHeader("X-Real-IP", "6.6.6.6");
        request.addHeader("HTTP_CLIENT_IP", "6.6.6.6");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("Behind our proxy, the address it appended wins over what the client sent")
    void behindProxy_rightmostUntrustedEntry() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("X-Forwarded-For", "6.6.6.6, 203.0.113.9");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("Two proxies of ours are skipped")
    void behindTwoProxies_skipsOurHops() {
        MockHttpServletRequest request = from("127.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.9, 10.0.0.2");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("A compressed IPv6 client is read as is")
    void behindProxy_ipv6Client() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("X-Forwarded-For", "2001:db8::1");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("2001:db8::1");
    }

    @Test
    @DisplayName("A phone on the dev LAN keeps its private address")
    void devLan_privateClient() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("X-Forwarded-For", "192.168.1.50");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("192.168.1.50");
    }

    @Test
    @DisplayName("Without X-Forwarded-For, the proxy's X-Real-IP is used")
    void behindProxy_realIpFallback() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("X-Real-IP", "203.0.113.9");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("A malformed or ambiguous entry is never looked up, and the proxy's address stands")
    void behindProxy_garbageEntry() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("X-Forwarded-For", "evil.example.com, 010.0.0.1");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("172.18.0.5");
    }

    @Test
    @DisplayName("Headers no proxy of ours sets are ignored")
    void behindProxy_otherHeadersIgnored() {
        MockHttpServletRequest request = from("172.18.0.5");
        request.addHeader("Proxy-Client-IP", "6.6.6.6");
        request.addHeader("HTTP_CLIENT_IP", "6.6.6.6");

        assertThat(IpAddressUtil.getClientIpAddress(request)).isEqualTo("172.18.0.5");
    }
}

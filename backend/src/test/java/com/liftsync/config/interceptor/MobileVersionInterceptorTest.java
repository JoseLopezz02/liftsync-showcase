package com.liftsync.config.interceptor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.config.mobile.MobileAppProperties;
import com.liftsync.exception.UpgradeRequiredException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MobileVersionInterceptorTest {

    private final MobileVersionInterceptor interceptor = new MobileVersionInterceptor(
            new MobileAppProperties("2.0.0", "2.1.0", false), mock(MessageResolver.class));

    private boolean preHandle(String platform, String version) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/config");
        if (platform != null) request.addHeader("X-Client-Platform", platform);
        if (version != null) request.addHeader("X-Client-Version", version);

        return interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    @DisplayName("A request without X-Client-Platform passes instead of failing")
    void missingPlatform_passes() {
        assertThat(preHandle(null, null)).isTrue();
    }

    @Test
    @DisplayName("The web client is never version-gated")
    void web_passes() {
        assertThat(preHandle("web", "1.0.1")).isTrue();
    }

    @Test
    @DisplayName("A native build below the minimum supported version must upgrade")
    void outdatedNative_isRejected() {
        assertThatThrownBy(() -> preHandle("ios", "1.9.9"))
                .isInstanceOf(UpgradeRequiredException.class);
        assertThat(preHandle("android", "2.0.0")).isTrue();
    }
}

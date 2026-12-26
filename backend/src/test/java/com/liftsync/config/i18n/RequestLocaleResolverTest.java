package com.liftsync.config.i18n;

import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import static org.assertj.core.api.Assertions.assertThat;

class RequestLocaleResolverTest {

    private final RequestLocaleResolver resolver = new RequestLocaleResolver(InternationalizationConfig.SUPPORTED_LOCALES);

    private Locale resolveWith(String lang, String acceptLanguage) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(DispatcherServlet.LOCALE_RESOLVER_ATTRIBUTE, resolver);
        if (acceptLanguage != null) request.addHeader("Accept-Language", acceptLanguage);
        if (lang != null) request.setParameter("lang", lang);

        LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
        interceptor.setParamName("lang");
        interceptor.setIgnoreInvalidLocale(true);
        interceptor.preHandle(request, new MockHttpServletResponse(), new Object());

        return resolver.resolveLocale(request);
    }

    @Test
    @DisplayName("?lang= overrides Accept-Language for the request instead of failing")
    void lang_overridesTheHeader() throws Exception {
        assertThat(resolveWith("es", "en")).isEqualTo(Locale.of("es"));
    }

    @Test
    @DisplayName("Without ?lang= the header decides")
    void noLang_headerDecides() throws Exception {
        assertThat(resolveWith(null, "es-ES")).isEqualTo(Locale.of("es"));
    }

    @Test
    @DisplayName("An unsupported or malformed ?lang= is ignored")
    void unsupportedLang_isIgnored() throws Exception {
        assertThat(resolveWith("fr", "es")).isEqualTo(Locale.of("es"));
        assertThat(resolveWith("!!", null)).isEqualTo(Locale.ENGLISH);
    }
}

package com.liftsync.service.locale;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;

@Service
public class LocaleService {

    public String getCurrentLocaleString() {
        return LocaleContextHolder.getLocale().toString();
    }

    public Locale getCurrentLocale() {
        return LocaleContextHolder.getLocale();
    }

    public boolean invalidLocale(String locale){
        return locale == null || (!locale.equals("en") && !locale.equals("es"));
    }

    public void setLocale(Locale locale){
        LocaleContextHolder.setLocale(locale);
    }

    public void setLocale(String locale){
        LocaleContextHolder.setLocale(Locale.forLanguageTag(locale));
    }

    public String revolveLocale(String locale){
        return "es".equals(locale) ? "es" : "en";
    }

    public String toLanguage(String locale) {
        return locale != null && locale.trim().toLowerCase(Locale.ROOT).startsWith("es") ? "es" : "en";
    }


    public String requestedLanguage() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }

        String header = attributes.getRequest().getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        if (header == null || header.isBlank()) {
            return null;
        }

        return toLanguage(getCurrentLocale().getLanguage());
    }
}

package com.liftsync.cache;

import com.liftsync.model.user.MetricsWindow;

import java.util.Locale;

/**
 * Utility class for generating cache keys for various cache entries.
 */
public final class CacheKeyUtils {

    private CacheKeyUtils() {
    }

    public static String athleteMetrics(Long athleteId, Long coachId, MetricsWindow window) {
        if (athleteId == null || coachId == null || window == null) {
            return null;
        }

        return athleteId + ":" + coachId + ":" + window.name();
    }

    /** The language a localized cache entry is stored under: the same choice the exercise names make. */
    public static String language(Locale locale) {
        return locale != null && "es".equals(locale.getLanguage()) ? "es" : "en";
    }

    /** This one dedicated to public id */
    public static String appendLocaleToKey(String publicId, Locale locale) {
        if (publicId == null) {
            return null;
        }

        return publicId + ":" + language(locale);
    }

}

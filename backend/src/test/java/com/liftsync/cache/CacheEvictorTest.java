package com.liftsync.cache;

import com.liftsync.config.TransactionManager;
import com.liftsync.config.cache.Caches;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CacheEvictorTest {

    @Test
    @DisplayName("A template's preview is evicted in every language, under the public id it was cached with")
    void evictBlockModalPreview_evictsEveryLanguage() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(Caches.BLOCK_MODAL_PREVIEW);
        @SuppressWarnings("unchecked")
        ObjectProvider<CacheManager> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(cacheManager);
        CacheEvictor evictor = new CacheEvictor(provider, mock(TransactionManager.class));

        var cache = cacheManager.getCache(Caches.BLOCK_MODAL_PREVIEW);
        cache.put(CacheKeyUtils.appendLocaleToKey("template-1", Locale.ENGLISH), "en");
        cache.put(CacheKeyUtils.appendLocaleToKey("template-1", Locale.of("es")), "es");
        cache.put(CacheKeyUtils.appendLocaleToKey("template-2", Locale.of("es")), "other");

        evictor.evictBlockModalPreviewByTemplateId("template-1");

        assertThat(cache.get("template-1:en")).isNull();
        assertThat(cache.get("template-1:es")).isNull();
        assertThat(cache.get("template-2:es")).isNotNull();
    }

    @Test
    @DisplayName("Any language but Spanish shares the English entry, the same choice the exercise names make")
    void language_fallsBackToEnglish() {
        assertThat(CacheKeyUtils.language(Locale.of("es", "ES"))).isEqualTo("es");
        assertThat(CacheKeyUtils.language(Locale.FRENCH)).isEqualTo("en");
        assertThat(CacheKeyUtils.language(null)).isEqualTo("en");
    }
}

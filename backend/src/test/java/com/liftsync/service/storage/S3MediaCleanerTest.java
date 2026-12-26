package com.liftsync.service.storage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.liftsync.config.TransactionManager;
import com.liftsync.service.log.SystemLogService;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class S3MediaCleanerTest {

    private final S3Service s3Service = mock(S3Service.class);
    private final TransactionManager transactionManager = mock(TransactionManager.class);

    private final S3MediaCleaner cleaner =
            new S3MediaCleaner(s3Service, transactionManager, mock(SystemLogService.class));

    @Test
    @DisplayName("deleteNow deletes each present key once, right away")
    void deleteNow_deletesThePresentKeysRightAway() {
        when(s3Service.deleteAll(List.of("avatar", "video"))).thenReturn(List.of());

        cleaner.deleteNow(Arrays.asList("avatar", null, "", "video", "avatar"));

        verify(s3Service).deleteAll(List.of("avatar", "video"));
        verifyNoInteractions(transactionManager);
    }

    @Test
    @DisplayName("deleteNow throws when S3 keeps any object, so the caller rolls back")
    void deleteNow_whenS3RefusesAKey_thenThrows() {
        when(s3Service.deleteAll(List.of("avatar", "video"))).thenReturn(List.of("video"));

        assertThatThrownBy(() -> cleaner.deleteNow(List.of("avatar", "video")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("video");
    }

    @Test
    @DisplayName("deleteNow with no keys never calls S3")
    void deleteNow_withoutKeys_callsNothing() {
        cleaner.deleteNow(Arrays.asList(null, " "));

        verifyNoInteractions(s3Service);
    }
}

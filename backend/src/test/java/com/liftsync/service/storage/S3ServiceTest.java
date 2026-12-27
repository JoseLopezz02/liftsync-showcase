package com.liftsync.service.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.service.log.SystemLogService;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3ServiceTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private S3Presigner s3Presigner;

    @Mock
    private ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    @Mock
    private SystemLogService systemLogService;

    @Mock
    private MessageResolver messageResolver;

    private S3Service s3Service;

    @BeforeEach
    void setUp() {
        s3Service = new S3Service(s3Client, "liftsync-bucket", s3Presigner, "eu-west-1",
                redisTemplateProvider, systemLogService, messageResolver);
    }

    private static List<String> keysOf(DeleteObjectsRequest request) {
        return request.delete().objects().stream().map(ObjectIdentifier::key).toList();
    }

    @Test
    @DisplayName("Keys go in batches of the DeleteObjects limit, without blanks or repeats")
    void deleteAll_batchesTheKeys() {
        when(s3Client.deleteObjects(any(DeleteObjectsRequest.class))).thenReturn(DeleteObjectsResponse.builder().build());

        List<String> keys = new ArrayList<>(IntStream.range(0, S3Service.MAX_KEYS_PER_DELETE + 1)
                .mapToObj(index -> "block-video/originals/" + index + ".mp4")
                .toList());
        keys.add(null);
        keys.add("");
        keys.add(keys.getFirst());

        List<String> refused = s3Service.deleteAll(keys);

        ArgumentCaptor<DeleteObjectsRequest> requests = ArgumentCaptor.forClass(DeleteObjectsRequest.class);
        verify(s3Client, times(2)).deleteObjects(requests.capture());

        assertThat(requests.getAllValues()).allSatisfy(request -> {
            assertThat(request.bucket()).isEqualTo("liftsync-bucket");
            assertThat(request.delete().quiet()).isTrue();
        });
        assertThat(keysOf(requests.getAllValues().get(0))).hasSize(S3Service.MAX_KEYS_PER_DELETE);
        assertThat(keysOf(requests.getAllValues().get(1))).containsExactly("block-video/originals/1000.mp4");
        assertThat(refused).isEmpty();
    }

    @Test
    @DisplayName("Keys S3 refused come back to the caller")
    void deleteAll_returnsTheRefusedKeys() {
        when(s3Client.deleteObjects(any(DeleteObjectsRequest.class))).thenReturn(DeleteObjectsResponse.builder()
                .errors(S3Error.builder().key("b.mp4").code("AccessDenied").build())
                .build());

        assertThat(s3Service.deleteAll(List.of("a.mp4", "b.mp4"))).containsExactly("b.mp4");
    }

    @Test
    @DisplayName("No keys, no request")
    void deleteAll_withoutKeys_sendsNothing() {
        assertThat(s3Service.deleteAll(List.of())).isEmpty();

        verify(s3Client, never()).deleteObjects(any(DeleteObjectsRequest.class));
    }
}

package com.liftsync.service.storage;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.BadRequestException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Service
public class S3Service {

    /** Redis key namespace for manually-managed signed-URL entries (not a Spring @Cacheable cache). */
    private static final String SIGNED_URLS_KEY_PREFIX = "signedUrls";

    /** The most keys one DeleteObjects request accepts. */
    static final int MAX_KEYS_PER_DELETE = 1000;

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final String bucket;
    private final String region;
    private final StringRedisTemplate redisTemplate;
    private final SystemLogService systemLogService;
    private final MessageResolver messageResolver;

    public S3Service(S3Client s3Client,
                     @Value("${aws.s3.bucket}") String bucket,
                     S3Presigner s3Presigner,
                     @Value("${aws.region}") String region,
                     ObjectProvider<StringRedisTemplate> redisTemplateProvider,
                     SystemLogService systemLogService,
                     MessageResolver messageResolver) {

        this.systemLogService = systemLogService;
        this.region = region;
        this.s3Presigner = s3Presigner;
        this.bucket = bucket;
        this.s3Client = s3Client;
        this.redisTemplate = redisTemplateProvider.getIfAvailable();
        this.messageResolver = messageResolver;
    }

    private void upload(MultipartFile file, String key) throws IOException {

        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(file.getContentType())
                .build();

        s3Client.putObject(
                request,
                RequestBody.fromBytes(file.getBytes())
        );

    }

    /**
     * Deletes an object from S3 by its key.
     *
     * @param key the S3 object key to delete
     */
    public void delete(String key) {
        if (key == null || key.isEmpty()) {
            return; // Nothing to delete
        }
        s3Client.deleteObject(builder -> builder.bucket(bucket).key(key).build());
    }

    /**
     * One request per {@value #MAX_KEYS_PER_DELETE} keys. DeleteObjects answers 200 even when some keys
     * fail, so the keys S3 refused are returned rather than thrown.
     */
    public List<String> deleteAll(Collection<String> keys) {
        List<ObjectIdentifier> objects = keys.stream()
                .filter(key -> key != null && !key.isEmpty())
                .distinct()
                .map(key -> ObjectIdentifier.builder().key(key).build())
                .toList();

        List<String> refused = new ArrayList<>();
        for (int from = 0; from < objects.size(); from += MAX_KEYS_PER_DELETE) {
            List<ObjectIdentifier> batch = objects.subList(from, Math.min(from + MAX_KEYS_PER_DELETE, objects.size()));

            DeleteObjectsResponse response = s3Client.deleteObjects(DeleteObjectsRequest.builder()
                    .bucket(bucket)
                    .delete(Delete.builder().objects(batch).quiet(true).build())
                    .build());

            response.errors().forEach(error -> refused.add(error.key()));
        }

        return refused;
    }

    public S3ObjectMetadata getS3Object(String key){
        return findObjectMetadata(key)
                .orElseThrow(() -> new BadRequestException(
                        messageResolver.getMessage("error.chat.media.object.missing")));
    }


    public Optional<S3ObjectMetadata> findObjectMetadata(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }

        try {
            HeadObjectResponse response = s3Client.headObject(
                    builder -> builder.bucket(bucket).key(key).build());

            return Optional.of(new S3ObjectMetadata(response.contentLength(), response.contentType()));

        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (S3Exception ex) {

            systemLogService.error(
                    LogReason.S3_PROCESS,
                    S3Service.class,
                    "Failed to retrieve metadata for S3 object with key {}: {}",
                    key,
                    ex.getMessage()
            );

            //Treat not found and forbidden to not throw a 500
            int status = ex.statusCode();
            if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.FORBIDDEN.value()) {
                return Optional.empty();
            }

            throw ex;
        }
    }


    public String uploadCoachTitle(MultipartFile coachTitle, String key) {

        try {

            upload(coachTitle, key);
            return key;

        }catch (IOException e){
            throw new RuntimeException(e);
        }

    }

    public String uploadAvatar(MultipartFile avatar, String key) {

        try {
            upload(avatar, key);
            return key;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public String uploadCoachingLogo(MultipartFile coachingLogo, String key) {
        try {

            upload(coachingLogo, key);
            return key;

        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public String buildPublicUrl(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }

        return "https://" + bucket + ".s3." + region + ".amazonaws.com/" + key;
    }

    public String generateSignedUrl(String key, Duration duration) {
        if (key == null || key.isEmpty()) {
            return null;
        }

        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("Signed URL duration must be greater than zero");
        }

        String cacheKey = buildSignedUrlCacheKey(key, duration);
        String cachedUrl = getCachedSignedUrl(cacheKey);
        if (cachedUrl != null) {
            return cachedUrl;
        }

        String signedUrl = buildSignedUrl(key, duration);
        cacheSignedUrl(cacheKey, signedUrl, duration);

        return signedUrl;
    }

    private String buildSignedUrl(String key, Duration duration) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .build();

        GetObjectPresignRequest presignRequest =
                GetObjectPresignRequest.builder()
                        .signatureDuration(duration)
                        .getObjectRequest(getObjectRequest)
                        .build();

        PresignedGetObjectRequest presignedRequest =
                s3Presigner.presignGetObject(presignRequest);

        return presignedRequest.url().toString();
    }

    public String generatePresignedUploadUrl(String key, String contentType, Duration duration) {
        if (key == null || key.isEmpty()) {
            throw new BadRequestException("S3 key is required");
        }

        if (contentType == null || contentType.isBlank()) {
            throw new BadRequestException("Content type is required");
        }

        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new BadRequestException("Signed URL duration must be greater than zero");
        }

        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(duration)
                .putObjectRequest(putObjectRequest)
                .build();

        PresignedPutObjectRequest presignedRequest = s3Presigner.presignPutObject(presignRequest);
        return presignedRequest.url().toString();
    }

    private String buildSignedUrlCacheKey(String key, Duration duration) {
        return SIGNED_URLS_KEY_PREFIX + "::" + duration.toSeconds() + "::" + key;
    }

    private String getCachedSignedUrl(String cacheKey) {
        if (redisTemplate == null) {
            return null;
        }

        try {
            return redisTemplate.opsForValue().get(cacheKey);
        } catch (Exception ex) {
            systemLogService.warn(
                    LogReason.SIGNED_URL_CACHE,
                    S3Service.class,
                    "Failed to retrieve cached signed URL for key {}: {}",
                    cacheKey,
                    ex.getMessage()
            );
            return null;
        }
    }

    private void cacheSignedUrl(String cacheKey, String signedUrl, Duration signedUrlDuration) {
        if (redisTemplate == null || signedUrl == null) {
            return;
        }

        try {
            redisTemplate.opsForValue().set(cacheKey, signedUrl, resolveCacheTtl(signedUrlDuration));
        } catch (Exception ex) {
            // Fallback gracefully: signed URL generation should still work even if Redis is unavailable.

            systemLogService.warn(
                    LogReason.SIGNED_URL_CACHE,
                    S3Service.class,
                    "Failed to cache signed URL for key {}: {}",
                    cacheKey,
                    ex.getMessage()
            );
        }
    }

    private Duration resolveCacheTtl(Duration signedUrlDuration) {
        long durationSeconds = signedUrlDuration.toSeconds();
        long safetyMarginSeconds = Math.clamp(durationSeconds / 10, 5, 60);

        long ttlSeconds = Math.max(1, durationSeconds - safetyMarginSeconds);

        return Duration.ofSeconds(ttlSeconds);
    }


    /**
     * Uploads a questionnaire response photo to S3.
     * - assignmentId already implies the athlete (one assignment per athlete)
     * - questionId identifies which question the photo answers
     */
    public String uploadQuestionnaireRespPhoto(MultipartFile photo, String key) {

        try {
            upload(photo, key);
            return key;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Get the file from the bucket and be able to accede on disk
     */
    public ResponseInputStream<GetObjectResponse> openDownloadStream(String key){
        return s3Client.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
    }

    /**
     * Uploads a file to an S3 bucket with the specified key and content type.
     */
    public void uploadFile(String key, String contentType, File source){
         s3Client.putObject(PutObjectRequest.builder()
                .bucket(bucket).key(key).contentType(contentType).build(),
                RequestBody.fromFile(source));

    }


}


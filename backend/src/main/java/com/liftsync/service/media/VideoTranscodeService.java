package com.liftsync.service.media;

import tools.jackson.databind.ObjectMapper;
import com.liftsync.config.rabbitmq.properties.VideoUploadProperties;
import com.liftsync.dto.mapper.media.VideoProbeMapper;
import com.liftsync.config.video.VideoProcessingProperties;
import com.liftsync.dto.response.media.VideoProbeDTO;
import com.liftsync.exception.VideoUploadException;
import com.liftsync.messaging.video.ChatContentUpload;
import com.liftsync.messaging.video.ExerciseVideoUpload;
import com.liftsync.model.block.ExerciseVideo;
import com.liftsync.model.chat.ChatContent;
import tools.jackson.databind.JsonNode;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.block.BlockVideoNotifier;
import com.liftsync.service.block.ExerciseVideoService;
import com.liftsync.service.chat.ChatContentNotifier;
import com.liftsync.service.chat.ChatService;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.storage.S3Service;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class VideoTranscodeService {


    private final ExerciseVideoService exerciseVideoService;
    private final BlockVideoNotifier blockVideoNotifier;
    private final S3Service s3Service;
    private final SystemLogService systemLogService;
    private final ChatService chatService;
    private final VideoProbeMapper videoProbeMapper;
    private final ObjectMapper objectMapper;

    /** Resolved once at startup - see resolveThreadBudget. */
    private final String encoderThreads;
    private final String filterThreads;
    private final ChatContentNotifier chatContentNotifier;


    public VideoTranscodeService(ExerciseVideoService exerciseVideoService,
                                 BlockVideoNotifier blockVideoNotifier,
                                 S3Service s3Service,
                                 SystemLogService systemLogService,
                                 VideoProcessingProperties videoProcessingProperties,
                                 VideoUploadProperties videoUploadProperties,
                                 ChatService chatService,
                                 ObjectMapper objectMapper,
                                 VideoProbeMapper videoProbeMapper, ChatContentNotifier chatContentNotifier) {
        this.exerciseVideoService = exerciseVideoService;
        this.blockVideoNotifier = blockVideoNotifier;
        this.s3Service = s3Service;
        this.systemLogService = systemLogService;
        this.chatService = chatService;
        this.objectMapper = objectMapper;
        this.videoProbeMapper = videoProbeMapper;

        int threads = resolveThreadBudget(videoProcessingProperties, videoUploadProperties);
        this.encoderThreads = String.valueOf(threads);

        // Never more filter threads than the process is allowed overall.
        this.filterThreads = String.valueOf(Math.min(videoProcessingProperties.filterThreads(), threads));
        this.chatContentNotifier = chatContentNotifier;
    }


    /**
     * Specifies the video-encoding codec to be used during video processing or transcoding.
     * <p>
     * In this case, the value "libx264" specifies the H.264 video codec, which is
     * widely used for its balance between compression efficiency and video quality.
     */
    private static final String VIDEO_ENCODE = "libx264";

    /**
     * Specifies the audio-encoding codec to be used during video processing or transcoding.
     * <p>
     * The value "aac" indicates the Advanced Audio Coding (AAC) codec, which is a standardized,
     * efficient, and widely supported codec for audio compression.
     *
     */
    private static final String AUDIO_ENCODE = "aac";

    public static final String VIDEO_FORMAT = ".mp4";
    public static final String THUMBNAIL_FORMAT = ".jpg";
    public static final String LOG_FORMAT = ".log";

    private static final String VIDEO_CONTENT_TYPE = "video/mp4";
    private static final String THUMBNAIL_CONTENT_TYPE = "image/jpeg";
    private static final String INPUT_TEMP_START_NAME = "video-input-temp-";
    private static final String OUTPUT_TEMP_START_NAME = "video-output-temp-";
    private static final String THUMBNAIL_TEMP_START_NAME = "video-thumbnail-temp-";
    private static final String LOG_TEMP_START_NAME = "ffmpeg-log-temp-";
    private static final Duration FFMPEG_TIMEOUT = Duration.ofMinutes(2);

    /** ffprobe reads headers, it does not decode - anything slower than this is hung, not busy. */
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(15);
    private static final RoundingMode DEFAULT_VIDEO_ROUNDING = RoundingMode.HALF_UP;

    private static final String ERROR_PROCESSING_FFMPEG_VIDEO = "FFmpeg completed without producing a video";
    private static final String ERROR_PROCESSING_FFMPEG_THUMBNAIL = "FFmpeg completed without producing a thumbnail";

    public static final String RETRY_LIMIT_EXHAUSTED_REASON =
            "Video processing retry limit exhausted before a new attempt could start.";
    

    /**
     * Fit inside a square box rather than pinning one axis: phone clips arrive in
     * both orientations, and capping width alone would leave a portrait video
     * taller than a landscape one is wide.
     *
     * <p>{@code decrease} never upscales a source that is already smaller, and
     * {@code force_divisible_by=2} keeps both dimensions even - H.264 with
     * yuv420p rejects odd ones.
     *
     * <p>This cap is what bounds encode cost. Without it a 4K phone clip is
     * encoded at 4K, which is what pushes a job past FFMPEG_TIMEOUT.
     *
     */
    private static final String SCALE_FILTER =
            "scale='min(1280,iw)':'min(1280,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2";

    /** Same fit, sized for a card preview. Runs on the already-scaled output. */
    private static final String THUMBNAIL_SCALE_FILTER =
            "scale='min(640,iw)':'min(640,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2";


    /**
     * Clamp the configured thread count to what this container can actually run.
     *
     * <p>{@code availableProcessors()} is cgroup-aware, so it reports the
     * container's CPU limit rather than the host's core count - it is the only
     * point in this pipeline that sees the real budget. Every concurrent listener
     * runs its own ffmpeg, so the per-process allowance is that budget divided by
     * the listener concurrency.
     *
     * <p>Clamped rather than rejected: an over-provisioned value still produces
     * correct video, just slowly and at the expense of the web threads, and
     * failing startup over it would block a deployment for a tuning mistake.
     */
    private int resolveThreadBudget(VideoProcessingProperties videoProperties,
                                    VideoUploadProperties queueProperties) {

        int availableCpus = Runtime.getRuntime().availableProcessors();

        int concurrency = Math.max(1, queueProperties.maxConcurrency());
        int allowedPerProcess = Math.max(1, availableCpus / concurrency);
        int configured = videoProperties.threads();

        if (configured > allowedPerProcess) {
            systemLogService.warn(
                    LogReason.VIDEO_PROCESSING,
                    VideoTranscodeService.class,
                    "Clamping ffmpeg threads {} -> {}: {} CPUs visible to this container shared across {} concurrent workers",
                    configured,
                    allowedPerProcess,
                    availableCpus,
                    concurrency
            );

            return allowedPerProcess;
        }

        return configured;
    }

    public void transcodeChatContent(ChatContentUpload chatContentUpload) throws IOException {
        ChatContent content = chatService.findChatContentById(chatContentUpload.getVideoId());

        Path input = null;
        Path output = null;
        Path thumbnail = null;
        Path ffmpegLog = null;
        String processedKey = null;
        String thumbnailKey = null;
        boolean ready = false;
        
        try{
            
            input = createTemporaryInput();
            output = createTemporaryOutput();
            thumbnail = createTemporaryThumbnail();
            ffmpegLog = Files.createTempFile(LOG_TEMP_START_NAME, LOG_FORMAT);


            downloadOriginal(content.getMediaKey(), input);

            validateInputProbe(startProbe(input, ffmpegLog));

            Process process = startChatContentFFmpeg(input, output, ffmpegLog);

            waitForSuccessfulCompletion(process, ffmpegLog);
            validateFileSizeOrThrow(output, ERROR_PROCESSING_FFMPEG_VIDEO);


            VideoProbeDTO probeOutput = startProbe(output, ffmpegLog);

            Process thumbnailProcess = startThumbnailFFmpeg(output, thumbnail, ffmpegLog, thumbnailSeek(probeOutput));

            waitForSuccessfulCompletion(thumbnailProcess, ffmpegLog);
            validateFileSizeOrThrow(thumbnail, ERROR_PROCESSING_FFMPEG_THUMBNAIL);


            processedKey = chatService.buildChatContentProcessedKey(chatContentUpload.getVideoId());
            thumbnailKey = chatService.buildChatContentThumbnailKey(chatContentUpload.getVideoId());

            s3Service.uploadFile(processedKey, VIDEO_CONTENT_TYPE, output.toFile());
            s3Service.uploadFile(thumbnailKey, THUMBNAIL_CONTENT_TYPE, thumbnail.toFile());

            ready = chatService.markChatContentUploadReady(content, processedKey, thumbnailKey, probeOutput);

        }finally {

            if (!ready) {
                deleteAllUploadedFiles(processedKey, thumbnailKey);
            }
            deleteTemporaryFiles(input, output, thumbnail, ffmpegLog);
            
        }
        
        
        if(ready){
            chatContentNotifier.broadcastReady(content.getId(), thumbnailKey);
        }
    }

    /**
     * The two things about a source that can only be answered by reading it.
     *
     * <p>Deliberately not a codec whitelist. HEVC is the single most common thing an
     * iPhone uploads and the whole reason this pipeline exists - rejecting it here
     * would fail the case the encode is for. The codec is an input to how we encode,
     * never a reason to refuse.
     */
    private void validateInputProbe(VideoProbeDTO probe) {
        if (!probe.hasVideoStream()) {
            throw new VideoUploadException(
                    "Uploaded file carries no video stream despite being declared as video");
        }

        BigDecimal duration = probe.durationSeconds();


        if (duration != null && duration.compareTo(BigDecimal.valueOf(MediaService.MAX_VIDEO_SECONDS)) > 0) {
            throw new VideoUploadException(
                    "Video is " + duration.setScale(0, DEFAULT_VIDEO_ROUNDING) + "s, over the "
                            + MediaService.MAX_VIDEO_SECONDS + "s limit");
        }
    }

    /**
     * Read a file's headers without decoding it.
     *
     * <p>stderr goes to the ffmpeg log rather than being merged into stdout the way
     * newProcess does it: here stdout is the JSON payload, and one warning folded
     * into it turns a perfectly good probe into a parse error.
     *
     * <p>stdout is drained before waiting on the process. A full pipe blocks the
     * writer, so waiting first would deadlock on any file with enough streams to
     * overflow the buffer.
     */
    private VideoProbeDTO startProbe(Path path, Path ffmpegLog) throws IOException {
        List<String> command = List.of(
                "ffprobe",
                "-v", "error",
                "-show_format",
                "-show_streams",
                "-of", "json",
                path.toString()
        );

        Process probe = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.appendTo(ffmpegLog.toFile()))
                .start();

        JsonNode root;
        try (InputStream stdout = probe.getInputStream()) {
            root = objectMapper.readTree(stdout);
        } finally {
            waitForSuccessfulCompletion(probe, ffmpegLog, PROBE_TIMEOUT);
        }

        return videoProbeMapper.toDTO(root);
    }



    private BigDecimal thumbnailSeek(VideoProbeDTO probe) {
        BigDecimal duration = probe.durationSeconds();
        return duration == null ? BigDecimal.ZERO : middleOf(duration);
    }

    /**
     * During the ffmpeg job there are two file created,
     * if the process is not marked as finished delete both files to prevent orphans
     */
    private void deleteAllUploadedFiles(String processedKey, String thumbnailKey) {
        deleteUploadedFile(processedKey);
        deleteUploadedFile(thumbnailKey);
    }


    public void transcodeExerciseVideo(ExerciseVideoUpload exerciseVideoUpload) throws IOException {
        ExerciseVideo exerciseVideo = exerciseVideoService.findById(exerciseVideoUpload.exerciseVideoId());

        Path input = null;
        Path output = null;
        Path thumbnail = null;
        Path ffmpegLog = null;
        String processedKey = null;
        String thumbnailKey = null;
        boolean ready = false;

        try {
            input = createTemporaryInput();
            output = createTemporaryOutput();
            thumbnail = createTemporaryThumbnail();
            ffmpegLog = Files.createTempFile(LOG_TEMP_START_NAME, LOG_FORMAT);

            downloadOriginal(exerciseVideo.getOriginalKey(), input);
            Process process = startExerciseFFmpeg(
                    input,
                    output,
                    ffmpegLog,
                    exerciseVideo
            );

            waitForSuccessfulCompletion(process, ffmpegLog);
            validateFileSizeOrThrow(output, ERROR_PROCESSING_FFMPEG_VIDEO);


            Process thumbnailProcess = startThumbnailFFmpeg(
                    output,
                    thumbnail,
                    ffmpegLog,
                    middleOf(subtractDuration(exerciseVideo.getTrimEnd(), exerciseVideo.getTrimStart()))
            );

            waitForSuccessfulCompletion(thumbnailProcess, ffmpegLog);
            validateFileSizeOrThrow(thumbnail, ERROR_PROCESSING_FFMPEG_THUMBNAIL);


            processedKey = exerciseVideoService.buildProcessedKey(exerciseVideo.getId());
            thumbnailKey = exerciseVideoService.buildThumbnailKey(exerciseVideo.getId());

            s3Service.uploadFile(processedKey, VIDEO_CONTENT_TYPE, output.toFile());
            s3Service.uploadFile(thumbnailKey, THUMBNAIL_CONTENT_TYPE, thumbnail.toFile());

            ready = exerciseVideoService.markReady(exerciseVideo, processedKey, thumbnailKey);
        } finally {
            if (!ready) {
                deleteAllUploadedFiles(processedKey, thumbnailKey);
            }
            deleteTemporaryFiles(input, output, thumbnail, ffmpegLog);
        }

        if (ready) {
            blockVideoNotifier.broadcastReady(exerciseVideo.getId());
        }
    }

    private void validateFileSizeOrThrow(Path output, String msg) throws IOException {
        if (Files.size(output) == 0) {
            throw new VideoUploadException(msg);
        }
    }

    private void downloadOriginal(String originalKey, Path input) throws IOException {
        try (ResponseInputStream<GetObjectResponse> stream =
                     s3Service.openDownloadStream(originalKey)) {
            Files.copy(stream, input, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path createTemporaryOutput() throws IOException {
        return Files.createTempFile(OUTPUT_TEMP_START_NAME, VIDEO_FORMAT);
    }

    private Path createTemporaryInput() throws IOException {
        return Files.createTempFile(INPUT_TEMP_START_NAME, VIDEO_FORMAT);
    }

    private Path createTemporaryThumbnail() throws IOException {
        return Files.createTempFile(THUMBNAIL_TEMP_START_NAME, THUMBNAIL_FORMAT);
    }

    private void waitForSuccessfulCompletion(Process process, Path ffmpegLog) {
        waitForSuccessfulCompletion(process, ffmpegLog, FFMPEG_TIMEOUT);
    }

    private void waitForSuccessfulCompletion(Process process, Path ffmpegLog, Duration timeout) {
        try {
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
                throw new VideoUploadException("FFmpeg timed out after " + timeout.toSeconds() + " seconds");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();

            throw new VideoUploadException("Interrupted while waiting for FFmpeg: " + e);
        }

        if (process.exitValue() != 0) {
            throw new VideoUploadException("FFmpeg exited with code " + process.exitValue()
                    + ": " + readFFmpegLog(ffmpegLog));
        }
    }

    /**
     * No trim and no crop: a chat attachment has no editor behind it, so the whole
     * middle of the command is the scale cap and nothing else.
     */
    private Process startChatContentFFmpeg(Path input,
                                           Path output,
                                           Path ffmpegLog) throws IOException {

        List<String> command = new ArrayList<>(baseCommand());

        command.addAll(List.of(
                "-i", input.toString(),
                "-map", "0:v:0",
                "-map", "0:a?",
                "-vf", SCALE_FILTER
        ));

        command.addAll(encodeOptions(output));

        return newProcess(command, ffmpegLog.toFile());
    }

    private Process startExerciseFFmpeg(Path input,
                                        Path output,
                                        Path ffmpegLog,
                                        ExerciseVideo exerciseVideo) throws IOException {

        BigDecimal duration = subtractDuration(exerciseVideo.getTrimEnd(), exerciseVideo.getTrimStart());

        List<String> command = new ArrayList<>(baseCommand());

        command.addAll(List.of(
                // -ss has to precede -i to seek the input rather than decode and
                // discard everything before the trim point.
                "-ss", exerciseVideo.getTrimStart().toPlainString(),
                "-i", input.toString(),
                "-t", duration.toPlainString(),
                "-map", "0:v:0",
                "-map", "0:a?",
                "-vf", buildVideoFilterChain(exerciseVideo)
        ));

        command.addAll(encodeOptions(output));

        return newProcess(command, ffmpegLog.toFile());
    }

    /**
     * Global and decoder options, shared by every encode.
     *
     * <p>Everything here has to precede -i. The split is not cosmetic: -threads
     * before the input sizes the DECODER pool, and the identical flag in
     * encodeOptions sizes the encoder - position is the only thing that
     * distinguishes them, so neither half can absorb the other.
     */
    private List<String> baseCommand() {
        return List.of(
                "ffmpeg",
                "-nostdin",
                "-hide_banner",
                "-loglevel", "error",
                "-y",
                "-filter_threads", filterThreads,
                // Before -i this is the DECODER pool: a 4K source is not free to
                // read, and it auto-sizes to host cores just like the encoder does.
                "-threads", encoderThreads
        );
    }

    /**
     * Encoder options and output, shared by every encode. Everything here has to
     * follow -i, and it is what makes the result playable everywhere - see the
     * pix_fmt and faststart notes.
     */
    private List<String> encodeOptions(Path output) {
        return List.of(
                "-c:v", VIDEO_ENCODE,
                "-preset", "medium",
                // After the input this is the ENCODER pool. Same flag, different
                // codec context - position is what distinguishes them.
                "-threads", encoderThreads,
                "-crf", "23",
                "-pix_fmt", "yuv420p", //Important for old devices/browser (pixel format and color sampling)
                "-c:a", AUDIO_ENCODE,
                "-movflags", "+faststart", // Start before finish download
                output.toString()
        );
    }

    private Process newProcess(List<String> command, File logFile) throws IOException {
        return new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(logFile)
                .start();
    }


    private Process startThumbnailFFmpeg(Path processedVideo,
                                         Path thumbnail,
                                         Path ffmpegLog,
                                         BigDecimal seekSeconds) throws IOException {

        List<String> command = List.of(
                "ffmpeg",
                "-nostdin",
                "-hide_banner",
                "-loglevel", "error",
                "-y",
                // Decoder pool only - a single-frame JPEG needs no encoder threads.
                "-threads", encoderThreads,
                "-ss", seekSeconds.toPlainString(),
                "-i", processedVideo.toString(),
                "-frames:v", "1",
                "-vf", THUMBNAIL_SCALE_FILTER,
                "-q:v", "3",
                thumbnail.toString()
        );

        return newProcess(command, ffmpegLog.toFile());
    }

    private BigDecimal subtractDuration(BigDecimal trimEnd, BigDecimal trimStart){
        return trimEnd.subtract(trimStart);
    }

    /** Poster frame comes from the middle of the clip rather than frame zero, which is often black. */
    private BigDecimal middleOf(BigDecimal duration) {
        return duration.divide(BigDecimal.valueOf(2), DEFAULT_VIDEO_ROUNDING);
    }


    /**
     * One chain for the whole encode. FFmpeg applies a single -vf per output
     * stream, so crop and scale have to be comma-joined here rather than passed
     * as two flags - a second -vf silently replaces the first instead of adding
     * to it.
     *
     * <p>Crop runs first so the scale resamples only the pixels that survive it.
     * The scale is unconditional: an uncropped 4K clip is exactly the case that
     * needs capping.
     */
    private String buildVideoFilterChain(ExerciseVideo exerciseVideo) {
        List<String> filters = new ArrayList<>();

        if (exerciseVideo.hasCrop()) {
            filters.add(buildCropFilter(exerciseVideo));
        }

        filters.add(SCALE_FILTER);

        return String.join(",", filters);
    }

    private String buildCropFilter(ExerciseVideo exerciseVideo) {
        return "crop="
                + evenPixelExpression("iw", exerciseVideo.getCropWidth()) + ":"
                + evenPixelExpression("ih", exerciseVideo.getCropHeight()) + ":"
                + evenPixelExpression("iw", exerciseVideo.getCropX()) + ":"
                + evenPixelExpression("ih", exerciseVideo.getCropY());
    }

    private String evenPixelExpression(String dimension, BigDecimal normalizedValue) {
        return "trunc(" + dimension + "*" + normalizedValue.toPlainString() + "/2)*2";
    }


    private String readFFmpegLog(Path ffmpegLog) {
        try {
            String log = Files.readString(ffmpegLog, StandardCharsets.UTF_8).trim();
            return log.isEmpty() ? "no FFmpeg error output" : log;
        } catch (IOException ex) {
            return "could not read FFmpeg error output";
        }
    }

    /**
     * Always runs, success or failure - unlike the uploaded S3 objects, which are
     * only swept when the job did not reach READY. A retry that skips this leaks
     * a full copy of the source into the container on every attempt.
     */
    private void deleteTemporaryFiles(Path... paths) {
        for (Path path : paths) {
            deleteTemporaryFile(path);
        }
    }

    private void deleteTemporaryFile(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ex) {
                // Cleanup must not hide the FFmpeg/S3 exception that caused this job to fail.
                systemLogService.error(
                        LogReason.VIDEO_PROCESSING_ERROR,
                        VideoTranscodeService.class,
                        "Could not delete temporary video file {}",
                        path,
                        ex
                );
            }
        }
    }

    private void deleteUploadedFile(String key) {
        if (key != null) {
            try {
                s3Service.delete(key);
            } catch (RuntimeException ex) {
                systemLogService.error(
                        LogReason.VIDEO_PROCESSING_WARNING,
                        VideoTranscodeService.class,
                        "Could not delete incomplete video-processing object {}",
                        key,
                        ex
                );
            }
        }
    }

}

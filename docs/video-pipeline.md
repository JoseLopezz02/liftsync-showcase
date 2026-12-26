# Video pipeline

Athletes film their sets and their coach reviews the clip. Three things make that harder than it sounds:

- Phones can record HEVC, and not every browser can play it.
- The original can be up to 500 MB, too much to pass through the API.
- Encoding uses a lot of CPU, so it can't happen inside a request.

So the phone uploads straight to S3, and a RabbitMQ worker runs FFmpeg to produce an H.264 MP4 and a poster image.

```mermaid
sequenceDiagram
    participant App as Athlete's app
    participant API
    participant S3
    participant DB as MySQL
    participant MQ as RabbitMQ
    participant W as Video worker

    App->>API: Ask for an upload URL
    API-->>App: Presigned URL and key
    App->>S3: Upload the original
    App->>API: Submit key, trim and crop
    API->>S3: Read the real size and type
    API->>DB: Save as PROCESSING, commit
    API->>MQ: Publish the job
    MQ->>W: Deliver the job
    W->>DB: Claim an attempt
    W->>S3: Download the original
    W->>W: Encode with FFmpeg
    W->>S3: Upload MP4 and poster
    W->>DB: Mark READY if nothing changed
    W-->>App: Tell the open screen by WebSocket
```

## The API never handles the file

The API signs an upload URL for one S3 key that it builds itself. When the app submits the clip, the API checks that the key belongs to that exercise and asks S3 for the real size. The size the app declared is only a hint. The trim and the crop are checked too: the final clip lasts 60 seconds at most.

The job is published [after the commit](messaging.md#publish-after-the-commit). The worker finds the video by its id, so a job published inside the transaction could arrive before the row exists.

## Claim an attempt before encoding

RabbitMQ can deliver the same message twice, and an encode is expensive. Before FFmpeg starts, the worker claims an attempt in the database:

```java
if(videoProcessing.getVideoStatus() != VideoStatus.PROCESSING){
    return ProcessingAttemptClaim.obsolete();
}

int currAttempt = videoProcessing.getProcessingAttemptCount();
if(currAttempt >= maxAttempts){
    videoProcessing.setFailureReason(RETRY_LIMIT_EXHAUSTED_REASON);
    videoProcessing.setVideoStatus(VideoStatus.FAILED);

    return ProcessingAttemptClaim.exhausted(currAttempt);
}
```

<sub>From the private service layer.</sub>

Otherwise the counter goes up by one and FFmpeg starts. The row is read with `PESSIMISTIC_WRITE` in a transaction of its own (`REQUIRES_NEW`). That has two effects:

- The lock lasts for a short read and write, not for the whole encode.
- The attempt is saved before FFmpeg starts. If a clip crashes the process, that attempt still counts, so the clip can't crash it forever.

An upload gets two attempts. The claim doesn't stop a second delivery from starting while the first one is still encoding. It limits how many can start, and the next step makes sure only one result is published.

## Publish the result only if nothing changed

A new clip can arrive while the old one is being encoded, for example from another device. The worker publishes its result with one conditional update:

```sql
UPDATE ExerciseVideo ex
        SET ex.processing.videoStatus = 'READY',
            ex.processing.processedKey = :processedKey,
            ex.processing.thumbnailKey = :thumbnailKey,
            ex.durationSeconds = :durationSeconds,
            ex.processing.failureReason = null
        WHERE ex.id = :id
           AND ex.processing.videoStatus = 'PROCESSING'
           AND ex.originalKey = :originalKey
```

<sub>JPQL, from the private repository layer.</sub>

If no row changed, someone else finished first or there is a newer clip. The worker then deletes the files it uploaded, so S3 doesn't fill up with results nobody can see.

## Leave CPU for the API

By default FFmpeg uses every core it finds. The worker shares the server with the API, so a few uploads at once could leave no CPU for normal requests. Two videos are encoded at a time, and in production each FFmpeg gets one thread to decode, one for the filters and one to encode.

The service checks the thread count at startup against the CPUs it can really use. `availableProcessors()` also respects a container's CPU limit, which FFmpeg doesn't:

```java
int availableCpus = Runtime.getRuntime().availableProcessors();

int concurrency = Math.max(1, queueProperties.maxConcurrency());
int allowedPerProcess = Math.max(1, availableCpus / concurrency);
int configured = videoProperties.threads();
```

A value above the budget is lowered and logged. It doesn't stop the startup, because a tuning mistake shouldn't block a deploy.

The scale filter fits the video inside a 1280 px box. Portrait and landscape clips get the same treatment, small clips are never enlarged, and a 4K source is encoded at 1280 px, which limits the work.

## Treat FFmpeg as a process that can hang

- It has two minutes. After that it is stopped, and killed if it is still there five seconds later.
- Temporary files are deleted on success and on failure. Otherwise every retry would leave a copy of the video in the container.
- FFmpeg's own error text becomes the failure reason, so a failed video can be diagnosed without repeating it.

## One listener for two kinds of video

This page is about training videos. Chat videos share the queue, the listener and the encoder. [`VideoUploadListener`](../backend/src/main/java/com/liftsync/messaging/video/VideoUploadListener.java) owns the protocol: validate, claim, retry, dead-letter. A [`VideoJobHandler`](../backend/src/main/java/com/liftsync/messaging/video/handler/VideoJobHandler.java) owns what depends on the kind of video. The registry is built from the Spring beans, so a third kind needs a new handler and no change in the listener.

## What happens when something fails

| Failure | Result |
|---|---|
| The message is delivered twice | At most two encodes start, and at most one result is published |
| The process dies during an encode | When the API is running again, RabbitMQ delivers the job again and the second attempt is used |
| FFmpeg fails or hangs | One retry after 20 seconds, then the video is marked as failed, the job goes to the dead-letter queue and the open screen is told |
| The athlete uploads a newer clip | The old result isn't published and its files are deleted |
| The message is invalid | Dead-letter queue straight away |
| Many uploads at once | Two encode at a time and the rest wait in the queue |

## Limits

- The worker shares the server with the API. Two encodes at a time is enough for a private beta. With more videos I would move it to its own process. The queue already allows that, but the worker would also need a way to reach the open WebSocket connections.
- There is no transactional outbox. If the process dies between the commit and the publish, or RabbitMQ can't be reached at that moment, the video stays in "processing". Nothing looks for those videos yet.

## Code

[`messaging/video`](../backend/src/main/java/com/liftsync/messaging/video) · [`VideoTranscodeService`](../backend/src/main/java/com/liftsync/service/media/VideoTranscodeService.java) · [`VideoProcessingProperties`](../backend/src/main/java/com/liftsync/config/video/VideoProcessingProperties.java) · [`deploy/Dockerfile`](../deploy/Dockerfile)

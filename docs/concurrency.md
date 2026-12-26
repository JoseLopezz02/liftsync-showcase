# Concurrent edits

A coach and an athlete work on the same training block, sometimes at the same time. The coach changes next week's plan while the athlete logs today's sets. Workers and scheduled jobs write to the same tables. Each kind of conflict has its own tool:

| Conflict | Tool | Why |
|---|---|---|
| Two people edit the same block | Version number that travels to the client and back | The edits are minutes apart, so no database lock can cover them |
| Two workers take the same video | Row lock in a short transaction | The attempts have to be counted exactly |
| Two results for the same video | Conditional `UPDATE`, then check the row count | One statement, and nothing is locked during the encode |
| A scheduled job meets a user | Up to three attempts | The conflict is rare and the job can safely start again |

## The version travels with the request

Four entities carry a JPA `@Version`: training blocks, scheduled blocks, the athlete's personal data and assigned questionnaires.

`@Version` alone isn't enough. It detects a change between the moment the server loads the row and the moment it saves it. If the coach opened the editor ten minutes ago, the server loads the newest row, sees no conflict, and can overwrite what the athlete did in those ten minutes.

So the client sends back the version it last saw, and the server compares the two first:

```java
if (currentVersion == null || requestVersion.longValue() != currentVersion.longValue()) {
    throw new ConflictException(messageResolver.getMessage(conflictMessageKey));
}
```

A stale version gets a 409, and every successful save returns the new version. JPA's own check covers the last few milliseconds, between this comparison and the commit, and also ends in a 409.

## A change in a child has to move the parent's version

A block is a tree: weeks, days, exercises, sets. When the athlete logs a set, only the set's row changes. The block's row stays the same, so JPA doesn't increase its version, and the coach's next save could overwrite the set without any error.

So every save of an athlete's block stamps the block's own row as well. For the athlete it is the time of their last activity. For the coach it is the modification date, through a method in [`FullAudited`](../backend/src/main/java/com/liftsync/model/audit/FullAudited.java):

```java
// @UpdateTimestamp only stamps a dirty row, and a change that reached only the children leaves it clean.
public void touch() {
    lastModification = Instant.now();
}
```

The timestamp and the version move in the same `UPDATE`. [`EntityVersionLockHelper`](../backend/src/main/java/com/liftsync/util/EntityVersionLockHelper.java) flushes right away, so a conflict appears inside the service, where it can become a clear message, and not at the commit.

## One statement instead of a lock

Two places need "only one of you wins" without holding a lock:

- **Publishing a video result.** The update only applies if the video is still being processed and the original file is the same one. [Video pipeline](video-pipeline.md#publish-the-result-only-if-nothing-changed)
- **Rotating a refresh token.** The update only applies if the token is still active. [Security](security.md#refresh-tokens)

The code checks how many rows changed. One means it won. Zero means it lost: the video worker deletes its files, and the refresh request gets no new refresh token.

## Side effects wait for the commit

Clearing a cache, publishing a message or deleting a file in S3 can't be rolled back. They run [after the commit](messaging.md#publish-after-the-commit), so a transaction that fails doesn't publish or delete anything. There are two exceptions. Deleting an account [removes its files first](scheduling.md#files-before-rows), on purpose. Small images that go through the API, such as avatars, are uploaded before the commit, so a failed save can leave a file behind.

## Limits

- The whole block is the unit of conflict. If the coach and the athlete change different days of the same block at the same moment, the second save gets a 409. The alternative is a version per day, which means more state in both apps. I expect conflicts to be rare enough that one version is simpler. After a 409 the mobile app reads the new version and sends the changed sets again. The coach's editor does the same, but only if nothing it would overwrite has changed.
- The athlete's web page sends every logged value of the block on each save. After a conflict, or when the tab is shown again, it reads only the new version number, so a tab left open can overwrite sets logged later from the phone. The mobile app sends only the sets that changed.
- A new endpoint that forgets the version compiles, works and loses updates silently. Nothing catches that automatically, so it has to be checked by hand.

## Code

[`VersionValidationHelper`](../backend/src/main/java/com/liftsync/util/VersionValidationHelper.java) · [`EntityVersionLockHelper`](../backend/src/main/java/com/liftsync/util/EntityVersionLockHelper.java) · [`FullAudited`](../backend/src/main/java/com/liftsync/model/audit/FullAudited.java) · [`TransactionManager`](../backend/src/main/java/com/liftsync/config/TransactionManager.java) · [`dto/request/common`](../backend/src/main/java/com/liftsync/dto/request/common)

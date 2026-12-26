# Scheduled jobs

[`SchedulingConfig`](../backend/src/main/java/com/liftsync/scheduling/SchedulingConfig.java) holds every schedule. All times are UTC.

| When | Job |
|---|---|
| Midnight on Fridays | Create next week for every active training block |
| Every midnight | Assign the questionnaires that are due and close inactive blocks |
| Every minute | Create the training blocks a coach scheduled for that moment |
| Every minute | Delete the accounts whose waiting period has ended |
| Every minute | Clean up idle rate limiters |
| 03:00 | Stop questionnaires nobody answers |
| 04:00 | Delete expired refresh tokens |

The code of the training and questionnaire jobs is private. This page explains how they are built.

## One failure doesn't stop the rest

Midnight runs several jobs one after another. Each one runs in its own `try`, so an error in the first is saved in the logs and the next still runs:

```java
private void runOnItsOwn(String job, Runnable task) {
    try {
        task.run();
    } catch (RuntimeException e) {
        systemLogService.error(LogReason.SCHEDULED_JOB, SchedulingConfig.class,
                "Midnight job {} failed: {}", job, e.getMessage(), e);
    }
}
```

The same idea applies inside the jobs that create weeks and blocks. Each block has its own transaction, on a pool of four threads, so one that fails doesn't affect the others. The pool is smaller than the database connection pool, so the jobs can't take every connection from the users.

An athlete can be logging a set at midnight, just when the job copies the week. That is an [optimistic lock conflict](concurrency.md). The job waits half a second and starts again, up to three attempts.

When the application stops, the pool waits for the running items before the database connections close.

## Delete in small batches

Deleting every expired token in one statement would hold locks on a table that every login writes to. [`TokenCleanup`](../backend/src/main/java/com/liftsync/scheduling/TokenCleanup.java) deletes 1,000 rows per transaction, up to 500 batches a night. If it reaches that limit it logs a warning, because there are still rows waiting.

## Files before rows

An account has files in S3 as well as rows in the database. If the rows went first and S3 failed, nobody would know which files are left. So the files are deleted before the commit:

```java
List<String> refused = s3Service.deleteAll(toDelete);
if (!refused.isEmpty()) {
    throw new IllegalStateException(
            "S3 refused to delete " + refused.size() + " of " + toDelete.size() + " objects: " + refused);
}
```

If S3 refuses any of them, the exception rolls the transaction back. The rows are still there with the file names, and a later run tries again. Deleting a file that is already gone isn't an error in S3, so repeating the job is safe. S3 also answers 200 when some files fail, so the code reads the list of errors and not only the status.

An account that keeps failing waits 1, 2, 4 minutes and so on, up to a day, so one broken account doesn't fill the logs every minute.

## Limits

The scheduler runs inside the API. With two instances every job would run twice, so a shared lock would have to come first.

Assigning questionnaires and closing inactive blocks still run in one transaction each, so one bad record stops that job until it is fixed.

## Code

[`scheduling`](../backend/src/main/java/com/liftsync/scheduling) · [`S3MediaCleaner`](../backend/src/main/java/com/liftsync/service/storage/S3MediaCleaner.java) · [`SchedulingConfigTest`](../backend/src/test/java/com/liftsync/scheduling/SchedulingConfigTest.java) · [`TokenCleanupTest`](../backend/src/test/java/com/liftsync/scheduling/TokenCleanupTest.java)

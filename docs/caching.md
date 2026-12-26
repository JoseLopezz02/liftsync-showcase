# Caching with Redis

LiftSync has 15 caches, with lifetimes from 2 minutes for user data to 48 hours for the exercise catalogue. Redis is an optimization: when it fails, the data comes from MySQL.

## Every cache declares its type

[`Caches`](../backend/src/main/java/com/liftsync/config/cache/Caches.java) lists each cache with the Java type it stores:

```java
register(CacheSpec.of(USER_DTO_BY_PUBLIC_ID, UserDTO.class));
register(CacheSpec.of(USER_DTO_BY_ID, UserDTO.class));
register(CacheSpec.of(ATHLETE_PERSONAL_INFO_DTO, AthletePersonalInfoDTO.class));
```

A common setup stores the class name inside each Redis value. Then moving or renaming a class makes the stored entries unreadable. Here Redis holds plain JSON and the type comes from the code.

If someone adds a cache name and forgets its type, the application doesn't start with the cache on, and the error names the missing one.

## Clear the cache after the commit

If a cache is cleared inside the transaction, this can happen:

1. The coach's save clears the cache. It isn't committed yet.
2. Another request finds the cache empty, reads the old row and stores it again.
3. The save commits.
4. Everyone sees the old data until the entry expires.

[`CacheEvictor`](../backend/src/main/java/com/liftsync/cache/CacheEvictor.java) clears it [after the commit](messaging.md#publish-after-the-commit), so a request that finds the cache empty reads the new row:

```java
public void evictUserDtoByIdAfterCommit(Long userId) {
    transactionManager.runAfterCommit(() -> evictUserDtoById(userId));
}
```

Some entries depend on the language or on a time range. The evictor removes every variant, so an update never leaves the Spanish version old and the English one new.

## When Redis fails

Spring throws the Redis error to the caller by default. [`CacheErrorHandler`](../backend/src/main/java/com/liftsync/config/cache/CacheErrorHandler.java) saves the error in the logs and lets the request continue to the database.

## Signed links

Every private image needs a signed S3 link, and a list of athletes needs many. [`S3Service`](../backend/src/main/java/com/liftsync/service/storage/S3Service.java) keeps each link in Redis for a little less than its real life:

```java
long safetyMarginSeconds = Math.clamp(durationSeconds / 10, 5, 60);
```

A link taken from this cache always has some time left. While the link is cached the app gets the same URL each time, so it can reuse the image it already downloaded.

## Changing what is stored

Keys start with `liftsync:<version>:<cache>`. If a stored type changes in a way that old entries can't be read, raising the version makes the application ignore them. Nobody has to empty Redis during a deploy.

## Limits

Old data can still stay in the cache in two cases. A request can read the old row just before the commit and store it just after the eviction, or Redis can fail during the eviction. The entry's lifetime limits how long that lasts: between 2 and 15 minutes for most of the data that users edit.

The configuration doesn't set a Redis timeout yet, so the client's default of 60 seconds applies. If Redis stops while the application is running, each read waits that long before it goes to MySQL.

## Code

[`config/cache`](../backend/src/main/java/com/liftsync/config/cache) · [`cache`](../backend/src/main/java/com/liftsync/cache) · [`CacheEvictorTest`](../backend/src/test/java/com/liftsync/cache/CacheEvictorTest.java)

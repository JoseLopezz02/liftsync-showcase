# Security

LiftSync stores personal data, and a coach may only see their own athletes. Every protected request goes through the same steps before it reaches a controller:

| Step | Question | If the answer is no |
|---|---|---|
| [`JwtAuthenticationFilter`](../backend/src/main/java/com/liftsync/config/security/JwtAuthenticationFilter.java) | Is the token valid and the account active? | 401 |
| [`SecurityConfig`](../backend/src/main/java/com/liftsync/config/security/SecurityConfig.java) | Is the path public, or is the caller signed in? | 401 |
| [`UserOwnershipInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/UserOwnershipInterceptor.java) | Can this role use this path? If it carries the caller's id, is it really theirs? | 403 |
| [`CoachingRelationshipInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/CoachingRelationshipInterceptor.java) | Does this coach train this athlete? | 403 |
| [`MobileVersionInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/MobileVersionInterceptor.java) | Is this version of the app still supported? | 426 |
| [`RateLimiterInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/ratelimit/RateLimiterInterceptor.java) | Is the caller within the limit? | 429 |

Public paths live in one list, [`SecurityPaths`](../backend/src/main/java/com/liftsync/config/security/SecurityPaths.java), which Spring Security and the interceptors share. A new endpoint is protected until someone adds it there. Anything outside `/api` is denied.

## Roles and ownership in one table

The rules are read from top to bottom, the most specific first:

```java
new Rule("/api/athletes/food-logs/**", null, EnumSet.of(Role.ATHLETE), false),
// ...
new Rule("/api/athletes/**", null, EnumSet.of(Role.ATHLETE, Role.COACH), false),
```

The last rule lets coaches in, because they read some of the athletes' data. The first pattern that matches decides, so that broad rule never opens the food log to a coach. [`UserOwnershipInterceptorTest`](../backend/src/test/java/com/liftsync/config/interceptor/UserOwnershipInterceptorTest.java) covers that case.

The second question, whether this coach trains this athlete, is one annotation on the endpoint: `@RequireCoachingRelationship`. The check runs before the controller. A few endpoints that athletes and coaches share make their own check at the start of the handler.

Ids in the API's paths are UUIDs and never the numeric database ids, so nobody can walk through records by adding one.

## Refresh tokens

Access tokens last 15 minutes. A refresh token is a random 256-bit value that lasts 30 days, and the database stores only its SHA-256 hash. Using it revokes it and creates the next one.

Two tabs can refresh at the same moment with the same token. One statement decides who wins:

```sql
UPDATE RefreshToken rt
    SET rt.revoked = true, rt.revokedAt = :now
WHERE rt.tokenHash = :tokenHash
    AND rt.revoked = false
    AND rt.expiryDate > :now
```

<sub>JPQL, from the private repository layer.</sub>

| Who uses the token | What they get |
|---|---|
| The first request | A new access token and a new refresh token |
| Another request within 30 seconds | A new access token only |
| Anyone after that | 401, and a `REFRESH_TOKEN_REPLAY` entry in the logs |

The 30 seconds keep a user with two tabs signed in. After that, a used token counts as a replay.

Browsers keep the refresh token in an `HttpOnly`, `SameSite=Lax` cookie that JavaScript can't read and that is only sent to the refresh endpoint. The mobile app keeps it in the Keychain on iOS and the Keystore on Android.

## Sign in with Google, Microsoft and Apple

Apple is the different one. It has no fixed client secret: the backend signs a short-lived one with its private key for each exchange, so there is no secret that expires after six months and breaks the login. When an account is deleted, the backend also revokes its Apple token, which the App Store requires.

## Codes sent by email

A code lasts 15 minutes and is stored hashed with BCrypt. The third wrong guess blocks the codes of that email for 10 minutes, and a new code doesn't restart the count while the last one is still valid.

## Rate limiting

`@RateLimit` on an endpoint sets a sliding window per user, or per IP address for anonymous calls. The default is 10 requests per minute. The answer is a 429 with a `Retry-After` header.

The IP address matters because a client can send any `X-Forwarded-For` it wants. [`IpAddressUtil`](../backend/src/main/java/com/liftsync/util/IpAddressUtil.java) only reads that header when the connection comes from our own proxy, and reads it from right to left, so the address our proxy added wins over anything the client wrote.

## Limits

- Rate limits are kept in memory. That is correct for one instance. With two, each would count on its own and the counters would have to move to Redis.
- A replayed refresh token is rejected and logged, but it doesn't end the user's other sessions.
- If the answer to a refresh is lost on the way, the phone keeps a token that is already used. After the 30 seconds it counts as a replay, so the user has to sign in again.
- The JWT filter and the token interceptor each load the caller, so a protected request starts with two small queries before the controller runs, and with four when the coaching check applies.

## Code

[`config/security`](../backend/src/main/java/com/liftsync/config/security) · [`config/interceptor`](../backend/src/main/java/com/liftsync/config/interceptor) · [`RateLimit`](../backend/src/main/java/com/liftsync/validation/annotation/RateLimit.java) · [`IpAddressUtilTest`](../backend/src/test/java/com/liftsync/config/interceptor/IpAddressUtilTest.java)

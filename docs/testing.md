# Tests and measured performance

The backend has 704 tests. The deploy runs all of them, with a real MySQL, before it builds the application. If one fails, nothing is deployed.

| Kind | Tests | What it checks |
|---|---:|---|
| Unit tests with JUnit 6 and Mockito | 371 | Business rules, refresh tokens, email codes, push delivery, cache eviction, scheduled jobs |
| Controller tests with `@WebMvcTest` | 126 | Paths, status codes, validation and JSON |
| Full application with MySQL | 37 | Food search, diets and food logs, on a schema that Flyway builds from the migrations. One of them checks that the application starts |
| Endpoint timing | 170 | Response time, one test for each endpoint |

In the last full run, on 27 December 2026, all of them passed and none was skipped.

## A time limit for 170 endpoints

A slow query can reach production without failing any test. [`EndpointPerformanceTest`](../backend/src/test/java/com/liftsync/performance/EndpointPerformanceTest.java) turns response time into something the build checks.

It starts the whole application with MySQL, fills it with realistic data and calls each endpoint with a real JWT, through the real security steps. The coach has 25 athletes, a training block has 8 weeks and 768 sets, and the chat has 300 messages.

Each endpoint is called once to warm up and then five times against the clock. The median decides:

| Kind of endpoint | Objective | Limit |
|---|---:|---:|
| Read | 100 ms | 500 ms |
| Write | 200 ms | 1,000 ms |
| Password check (BCrypt) | 300 ms | 1,500 ms |
| Heavy work, such as a PDF | 500 ms | 2,500 ms |

A median over the limit fails the build. Between the objective and the limit, the build passes and the report marks the endpoint as `REGULAR`. I expect the GitHub runner to be slower than a development machine, so the workflow multiplies both by two.

## The report also says what it doesn't cover

The test asks Spring for every registered path and compares the list with its own cases:

```java
return registered.stream()
        .filter(endpoint -> !covered.contains(endpoint) && !EXCLUDED.containsKey(endpoint))
        .toList();
```

The API has 184 endpoints. Seven are excluded on purpose: three wait for Google or Microsoft, and four share their code with one that is measured. Another seven don't have a case yet, all from the newest features: Sign in with Apple, user reports, blocking and suspensions. The report names them, but a missing case doesn't fail the build.

## What the report shows

In the report of 18 December 2026, all 170 endpoints are within their objective, on a development machine. Half of them answer in 7 ms or less, and 147 in under 50 ms. Some examples:

| Endpoint | Median | SQL statements |
|---|---:|---:|
| `GET /api/athletes/today` | 8.7 ms | 17 |
| `GET /api/foods/search` | 24.4 ms | 3 |
| `GET /api/coaches/athletes` | 63.4 ms | 115 |
| `POST /api/login` | 73.5 ms | 5 |
| `PUT /api/coaches/athletes/{athleteId}/diets/{dietId}` | 116.0 ms | 473 |
| `POST /api/pdfs/diets/{dietId}` | 346.6 ms | 50 |

The last column is the useful one, because the times depend on the machine. On 27 December, with the computer busy, they were about 2.5 times higher: nine endpoints went over their objective and none over its limit. The number of statements was the same in all 170. The warm-up call runs with the [query tracer](api-conventions.md#finding-repeated-queries), so the report shows the statements behind each time. Saving a diet is fast enough today, but it writes its foods one by one, and the coach's athlete list loads each athlete separately. Those are the next ones to improve, and the report will show the difference.

## What it doesn't measure

It isn't a load test. One caller makes one request at a time, inside the same process, so the HTTP server and the network aren't in the numbers. Redis is off, so that a development machine and the GitHub runner do the same work. Calls to S3 are replaced, and nothing is sent to RabbitMQ or Firebase. The numbers are good for comparing one version with the next, not for promising a response time to a user.

## Mistakes that would only show up in production

Some tests exist because the error they prevent is silent:

- [`RabbitMessageConverterTest`](../backend/src/test/java/com/liftsync/messaging/RabbitMessageConverterTest.java): a class the consumer isn't allowed to read. Publishing works and consuming doesn't.
- [`TransactionManagerTest`](../backend/src/test/java/com/liftsync/config/TransactionManagerTest.java): a task that fails after the commit must not stop the ones behind it.
- [`UserOwnershipInterceptorTest`](../backend/src/test/java/com/liftsync/config/interceptor/UserOwnershipInterceptorTest.java): a broad access rule must not open what a specific one closed.
- [`IpAddressUtilTest`](../backend/src/test/java/com/liftsync/config/interceptor/IpAddressUtilTest.java): a client must not choose its own IP address and avoid the rate limit.
- [`MobileNotificationDispatcherTest`](../backend/src/test/java/com/liftsync/messaging/notification/MobileNotificationDispatcherTest.java): a retry must not send the same push twice to a phone that already got it.

## Code

[`performance`](../backend/src/test/java/com/liftsync/performance) · [all published tests](../backend/src/test/java/com/liftsync) · [`deploy-backend.yml`](../.github/workflows/deploy-backend.yml)

This repository has the tests that exist for the published code. The queue listeners, the video worker, the rate limiter and the WebSocket tickets don't have their own tests yet. The tests of the private services and controllers are not here, and neither are the test data and the list of endpoint cases, because they describe the domain model.

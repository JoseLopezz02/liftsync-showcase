# LiftSync backend showcase

LiftSync is a coaching platform for strength coaches and their athletes: training blocks, nutrition, questionnaires, progress and chat, on the web, iOS and Android. I designed and built its backend and its mobile apps, and I run it at [liftsync.es](https://www.liftsync.es). It is in private beta, in English and Spanish.

The full repository is private because it is a real product. This one has the backend code I can share, copied from the real project, and a short explanation of each decision.

**Java 21 · Spring Boot 4.1 · MySQL 8.4 · Redis · RabbitMQ · FFmpeg · AWS S3 · WebSocket · Docker · GitHub Actions**

![Four screens of the iOS app: the coach's home, a workout with its logged sets, the chat, and the athlete's home](docs/images/app.png)

## Where to start

If you only have a few minutes, read one of these:

1. [Video pipeline](docs/video-pipeline.md). A clip goes from the phone to S3 and a RabbitMQ worker encodes it with FFmpeg. An old clip never replaces a newer one.
2. [Concurrent edits](docs/concurrency.md). A coach and an athlete edit the same training block, and the server refuses a save that carries an old version.
3. [Tests and measured performance](docs/testing.md). One test calls 170 endpoints against a real MySQL and fails the build if any of them is too slow.
4. [One backend, three clients](docs/mobile.md). What the API needed when the iOS and Android apps arrived.

## In numbers

| December 2026 | |
|---|---|
| REST endpoints | 184 |
| Tests | 690, and all of them run before every backend deploy |
| Response time | Half of the 170 measured endpoints answer in 7 ms or less, on a development machine and without counting the network |
| Database | 40 entities and 56 Flyway migrations |
| Work outside the request | 3 RabbitMQ flows: email, push notifications and video |
| Code | About 37,000 lines of Java, plus 14,600 of tests |

## Architecture

```mermaid
flowchart TB
    Clients["Web (React)<br/>iOS and Android (React Native)"] -->|REST and WebSocket| Nginx[nginx]
    Nginx --> API[Spring Boot API]

    API --> MySQL[(MySQL)]
    API --> Redis[(Redis)]
    API -->|signs URLs, uploads small files| S3[(Amazon S3)]
    API -->|after the commit| MQ[[RabbitMQ]]

    MQ --> Email[Email consumer]
    MQ --> Push[Push consumer]
    MQ --> Video["Video worker (FFmpeg)"]

    Email --> SMTP[Mail server]
    Push --> FCM[Firebase]
    Video --> S3
    Clients -.->|upload video directly| S3
```

The consumers run in the same process as the API. One server is enough for a private beta, and the queues already separate the work for the day a consumer needs its own.

## What I built

| Area | The problem | What I did |
|---|---|---|
| [Video](docs/video-pipeline.md) | Phones can record HEVC, and not every browser can play it | Direct upload to S3, FFmpeg in a worker, two attempts at most, and the result is published only if the clip is still the current one |
| [Messaging](docs/messaging.md) | The mail server or Firebase can be down | Retries that wait inside RabbitMQ, a dead-letter queue, and messages that leave only after the commit |
| [Concurrency](docs/concurrency.md) | Two people edit the same block | A version number that goes to the client and back, and a 409 when it is old |
| [Security](docs/security.md) | A coach may only see their own athletes | Every path is closed by default, the role rules are in one table, and a refresh token is replaced when it is used |
| [Real time](docs/realtime.md) | A token in a WebSocket URL ends up in the logs | Tickets that work once, for 30 seconds and for one path |
| [Caching](docs/caching.md) | A cache cleared too early stores the old data again | Eviction after the commit, and a Redis error falls back to MySQL |
| [Scheduled jobs](docs/scheduling.md) | One broken record can stop a whole night's work | One transaction per block, retries when a user is editing, and deletes in small batches |
| [Performance](docs/testing.md) | A slow query can reach production without failing any test | A time limit for 170 endpoints, and a report with the SQL behind each one |
| [Mobile](docs/mobile.md) | An installed app can stay on an old version for months | A minimum supported version, and one API client shared by the web and the apps |
| [API conventions](docs/api-conventions.md) | Three clients need answers they can rely on | Errors that carry their own HTTP status, messages in two languages, and logs that survive a rollback |

## Deploy and operations

- **Deploy.** I start each one by hand in GitHub Actions. [The workflow](.github/workflows/deploy-backend.yml) runs the tests against the same MySQL version as production, builds the JAR and starts the containers on a Linux server with Docker Compose, behind nginx.
- **Database.** Flyway applies the migrations at startup, and the application refuses to start if the code and the tables don't match. There is a backup every day, kept for seven days.
- **Versions.** MySQL and RabbitMQ are pinned to an exact version, so a deploy never upgrades them by surprise.
- **Network.** MySQL, Redis and RabbitMQ only listen on the server itself.

## Known limits

The first three are choices for a private beta, and I know what each one costs. The last one is work I haven't done yet:

- **One instance.** WebSocket sessions, tickets, rate limits and the scheduler live in memory. A second instance would need Redis for the tickets and the rate limits, a channel between instances for the messages, and a shared lock for the scheduler.
- **No transactional outbox.** If the process dies between a commit and its message, or RabbitMQ can't be reached at that moment, that message is lost.
- **A short stop on each deploy.** It stops and starts every container, MySQL included, so the API is down until they are healthy again.
- **Too many queries in some endpoints.** Saving a whole diet runs 473 SQL statements. It takes 116 ms today, and it is the first one I would improve.

## What is in this repository

| Folder | Content |
|---|---|
| [`backend/`](backend/src/main/java/com/liftsync) | Security, messaging, video, caching, WebSocket, scheduling and errors, with [tests for part of it](backend/src/test/java/com/liftsync) |
| [`packages/core/`](packages/core/src) | The API client that the web and the apps share |
| [`frontend/`](frontend/src/core/bootstrap.js), [`mobile/`](mobile/src/core/bootstrap.ts) | How each one configures that client |
| [`deploy/`](deploy/Dockerfile), [`.github/`](.github/workflows) | The Docker image and the workflows |
| [`docs/`](docs) | The explanations |

It is an extract, so it doesn't build on its own. The business services, the repositories and the domain model are private. The docs quote a few lines from them and say so. The code is the original except for lower-case package names and a few unused imports I removed. The React entry point and the translation files in `frontend/` are older examples from the first version of this showcase.

## About me

I'm José López, a backend software engineer in Mallorca, Spain. I work at Conjurer Services SA, as part of the backend team for IKEA's e-commerce in the Canary and Balearic Islands, the Caribbean and Central America. LiftSync is my own product.

[LinkedIn](https://linkedin.com/in/jose-lopez-backend) · [jjoselopezbt@gmail.com](mailto:jjoselopezbt@gmail.com) · [liftsync.es](https://www.liftsync.es)

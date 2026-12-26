# Messaging with RabbitMQ

Emails (11 types), push notifications (15 types) and video encoding leave the request and go through RabbitMQ. The three flows follow the same rules.

```mermaid
flowchart LR
    P[Publisher] -->|after commit| X[Exchange]
    X --> Q[Queue]
    Q --> C[Consumer]
    C -->|temporary error| RX[Retry exchange]
    RX --> RQ[Retry queue]
    RQ -->|after 20 seconds| X
    C -->|invalid, or no retries left| DX[Dead-letter exchange]
    DX --> DQ[Dead-letter queue]
```

[`MessagingTopology`](../backend/src/main/java/com/liftsync/messaging/common/MessagingTopology.java) builds those exchanges and queues for any flow. The topology of a new flow is a block of configuration, a properties record and one bean:

```java
@Bean
public Declarables videoTopology(VideoUploadProperties properties) {
    return MessagingTopology.declarables(properties);
}
```

## Retries wait in the broker

```java
var retryQueue = QueueBuilder.durable(properties.retryQueue())
        .withArguments(Map.of(
                "x-message-ttl", properties.retryDelayMs(),
                "x-dead-letter-exchange", properties.exchange(),
                "x-dead-letter-routing-key", properties.routingKey()
        ))
        .build();
```

A message sits in the retry queue until its time runs out, and RabbitMQ sends it back to the main exchange. No consumer thread sleeps while it waits, and restarting the API doesn't lose the retry.

## Two kinds of failure

| Failure | Example | What happens |
|---|---|---|
| Temporary | The mail server or Firebase doesn't answer | Retry after 20 seconds, up to three times for email and push and once for video. Then the dead-letter queue |
| Permanent | A template variable is missing | Straight to the dead-letter queue, because it would fail the same way again |

The retry count and the failure reason travel in the message headers. Each message that is retried or dead-lettered is also recorded in the [`system_log`](api-conventions.md#logs-that-survive-a-rollback) table, so there is a trace even after the queue is emptied.

The consumer publishes the retry copy first and rejects the original after. If the process dies between the two, RabbitMQ delivers the original again. In that case the worst result is a duplicate, not a lost message.

## Publish after the commit

A consumer can be faster than the transaction that created the message. If the job goes out before the commit, the consumer looks for a row that isn't visible yet. If the transaction rolls back, an email goes out about something that never happened.

[`TransactionManager`](../backend/src/main/java/com/liftsync/config/TransactionManager.java) runs a task only when the commit succeeds, or at once if there is no transaction:

```java
TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                runLogged(task);
            }
        });
```

If the task fails, the error is logged and not thrown. The data is already saved, so an error response would make the client repeat something that worked. The tasks registered after it still run.

Cache eviction and most S3 deletes use the same method, for the same reason.

## Push notifications

[`MobileNotificationDispatcher`](../backend/src/main/java/com/liftsync/messaging/notification/MobileNotificationDispatcher.java) sends one notification to all of a user's phones:

- Each phone gets the text in its own language. Every language is rendered before the first send, so a broken template sends nothing.
- A missing preference means that the notification is on, so a new type reaches existing users without a data migration. The apps don't have a screen to turn one off yet.
- An image link is signed when the push is sent, not when it is queued, so a retry never carries an expired link.
- When Firebase reports a phone as unregistered, for example because the app was uninstalled, its row is deleted.

A retry goes to every phone again, so it only happens when no phone got the push:

```java
if(failure != null && !delivered) throw failure;
```

## Only known classes are accepted

The video listener receives an interface, so the converter reads the concrete class from a header. Spring AMQP 4 only creates classes from packages the application lists. When a package is missing, publishing still works and every consumer of that message fails. [`RabbitMessageConverterTest`](../backend/src/test/java/com/liftsync/messaging/RabbitMessageConverterTest.java) sends real payloads through the converter, so that mistake fails a test before it reaches production.

## Limits

- There is no transactional outbox, and publisher confirms are off. If the process dies after the commit and before the publish, or RabbitMQ can't take the message, that message is lost.
- An email or a push can be sent twice if the process dies at the wrong moment. Video has [a claim](video-pipeline.md#claim-an-attempt-before-encoding) because an encode is expensive.

## Code

[`messaging/common`](../backend/src/main/java/com/liftsync/messaging/common) · [`messaging/email`](../backend/src/main/java/com/liftsync/messaging/email) · [`messaging/notification`](../backend/src/main/java/com/liftsync/messaging/notification) · [`messaging/video`](../backend/src/main/java/com/liftsync/messaging/video) · [`config/rabbitmq`](../backend/src/main/java/com/liftsync/config/rabbitmq)

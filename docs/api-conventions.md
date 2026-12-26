# API conventions

Three clients use this API: the web app, iOS and Android. They depend on every endpoint behaving the same way.

## Paths

- Resources are nouns in lower case, plural for collections: `/api/coaches/athletes/{athleteId}/blocks`.
- The HTTP method is the verb. There is no `/create` or `/delete`.
- A verb at the end is only for actions a method can't express, such as `/duplicate` or `/reorder`.
- For most paths, the first segment decides which role can call them. `/api/coaches/**` is for coaches and `/api/admin/**` for administrators, and the [role rules](security.md#roles-and-ownership-in-one-table) rely on that.

## Errors

An exception carries its own HTTP status:

```java
public class ConflictException extends ApiException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
```

One method in [`GlobalExceptionHandler`](../backend/src/main/java/com/liftsync/config/GlobalExceptionHandler.java) turns almost all of them into a response, so a new exception type needs no new handler. The two that carry a list of errors have their own. Classes are named after the status and not after the entity: `NotFoundException`, not `BlockNotFoundException`. The domain goes in the message key, for example `error.block.notfound`.

Errors that Spring MVC raises itself, such as malformed JSON or a missing parameter, use the same JSON shape and are translated too. An unexpected error returns a generic message, and the details stay in the logs.

## Two languages

The messages that users read exist in English and Spanish: 685 on the backend, including emails and push notifications. A few access errors are only in English. A request is answered in the language of its `Accept-Language` header. A push uses the language of the phone that receives it. When an administrator approves a coach, the email goes out in the coach's language and not in the administrator's.

## Logs that survive a rollback

Most warnings and errors are saved in a `system_log` table with a reason, the class and, if there is an exception, its stack trace. Some of them happen inside a transaction that is about to fail, and a normal insert would disappear with it. The writer uses its own transaction:

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public void write(SystemLog systemLog) {
    systemLogRepository.save(systemLog);
}
```

If the insert fails, the request continues, because the line is already in the container's output.

## Finding repeated queries

In development I can wrap any piece of code between `QueryUtil.start()` and `QueryUtil.stop()`, and [the tool](../backend/src/main/java/com/liftsync/util/query/QueryUtil.java) prints every SQL statement it ran. Equal statements are grouped and counted, with the line of code that caused them. A query inside a loop appears as `x25` and the line to fix. The [endpoint timing test](testing.md) uses the same tool. It is off in production.

## Database changes

Flyway owns the schema: 56 migrations so far, and production starts Hibernate in `validate` mode, so the application refuses to start if the code and the tables don't match. MySQL is pinned to the same exact version in development, CI and production.

## Code

[`config/GlobalExceptionHandler`](../backend/src/main/java/com/liftsync/config/GlobalExceptionHandler.java) · [`exception`](../backend/src/main/java/com/liftsync/exception) · [`config/i18n`](../backend/src/main/java/com/liftsync/config/i18n) · [`service/log`](../backend/src/main/java/com/liftsync/service/log) · [`util/query`](../backend/src/main/java/com/liftsync/util/query)

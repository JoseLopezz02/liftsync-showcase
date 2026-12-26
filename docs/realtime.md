# Real-time updates

Chat messages and finished training videos arrive over WebSocket. LiftSync uses Spring's plain WebSocket support, without STOMP: there are two endpoints, one JSON message at a time, and no topics to subscribe to.

## No JWT in the URL

A browser can't add an `Authorization` header to a WebSocket connection. The usual workaround is to put the token in the URL, and URLs end up in proxy and server logs.

LiftSync uses a ticket instead:

```mermaid
sequenceDiagram
    participant Client
    participant API
    Client->>API: Ask for a ticket, with the JWT in the header
    API-->>Client: Random ticket, valid for 30 seconds
    Client->>API: Open the WebSocket with the ticket in the URL
    API->>API: Use up the ticket and check access
    API-->>Client: Connected
```

```java
WebSocketTicket found = tickets.remove(ticket);
if (found == null || found.expiresAt().isBefore(Instant.now())) {
    return null;
}

return found.path().equals(path) ? found.userId() : null;
```

`remove` reads and deletes in one step, so two connections can't use the same ticket. A ticket for the chat doesn't open the training block endpoint. By the time someone reads one in a log, it has been used or has expired.

## Access is checked before the connection opens

[`AuthHandshakeInterceptor`](../backend/src/main/java/com/liftsync/config/websocket/AuthHandshakeInterceptor.java) checks that the account is active and that the user belongs to that chat room or can see that block. If not, the connection never opens. The user and room are stored in the session, so later messages can't claim to be from someone else.

Receiving messages isn't checked again, so an open socket would keep getting them after an account is suspended. That is why the backend closes the user's sockets when an account is suspended or deactivated, and a room's sockets when the coaching ends.

## Sessions that don't leak

[`WebSocketSessionRegistry`](../backend/src/main/java/com/liftsync/config/websocket/WebSocketSessionRegistry.java) keeps the open sessions and covers three problems:

- **Two threads writing at once.** A session can't be written by two threads at the same time. Each one is wrapped in Spring's `ConcurrentWebSocketSessionDecorator`, which queues the messages.
- **Slow phones.** When a client can't receive a message in five seconds, or has 512 KB waiting, the wrapper stops sending to it. Otherwise its queue would grow without a limit.
- **Dead connections.** When a connection closes, its session is removed by id, not by value. The map holds the wrapper and the container returns the original session, so a removal by value would never match and the list would only grow.

## A refused message doesn't close the chat

When a message is refused, for example because the text is too long, only the sender gets an error message, in their language. The socket stays open. Closing it would lose the reason and make the app reconnect.

## Limits

Sessions and tickets are kept in memory, so this works with one instance of the API. With two, tickets would have to move to Redis, and a message would need a channel that reaches the other instance.

A client that falls too far behind stays connected, but it gets nothing more until it reconnects.

## Code

[`config/websocket`](../backend/src/main/java/com/liftsync/config/websocket) · [`WebSocketTicketService`](../backend/src/main/java/com/liftsync/service/auth/WebSocketTicketService.java) · [`ChatWebSocketHandlerTest`](../backend/src/test/java/com/liftsync/config/websocket/ChatWebSocketHandlerTest.java)

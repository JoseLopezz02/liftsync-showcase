package com.liftsync.config.websocket;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;


public class WebSocketSessionRegistry {

    /*
     * Sized for the current traffic of LiftSync: a send that cannot drain within
     * the time limit, or a backlog past the buffer limit, means the peer is gone
     * or too slow to keep. The decorator closes it rather than letting the queue
     * grow without bound.
     */
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int BUFFER_SIZE_LIMIT_BYTES = 512 * 1024; // 512KB

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public void register(WebSocketSession session) {
        sessions.put(
                session.getId(),
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT_BYTES)
        );
    }

    /**
     * Removal is by key, never by value: the map holds the decorator while the
     * container hands back the raw session on close, and the decorator does not
     * override equals - so a value-matching remove would never fire and the entry
     * would outlive the connection.
     */
    public void remove(WebSocketSession session) {
        sessions.remove(session.getId());
    }

    /**
     * Send to every open session whose handshake attribute matches, pruning any
     * that are closed or refuse the write. Without that pruning the handler is a
     * singleton holding dead sessions for the life of the process.
     *
     * <p>The attribute filter is the authorisation boundary: it is what stops one
     * routine's event reaching a viewer of a different one.
     */
    public void broadcast(String attributeName, Object attributeValue, TextMessage message) {
        for (Map.Entry<String, WebSocketSession> entry : sessions.entrySet()) {
            WebSocketSession session = entry.getValue();

            if (!session.isOpen()) {
                sessions.remove(entry.getKey(), session);
                continue;
            }

            if (!Objects.equals(attributeValue, session.getAttributes().get(attributeName))) {
                continue;
            }

            try {
                session.sendMessage(message);
            } catch (IOException | IllegalStateException ex) {
                sessions.remove(entry.getKey(), session);
            }
        }
    }


    // Through the registered decorator: a raw session must not be written while a broadcast writes it.
    public void sendTo(WebSocketSession session, TextMessage message) {
        WebSocketSession registered = sessions.get(session.getId());
        if (registered == null || !registered.isOpen()) {
            return;
        }

        try {
            registered.sendMessage(message);
        } catch (IOException | IllegalStateException ex) {
            sessions.remove(session.getId(), registered);
        }
    }


    public void closeAll(String attributeName, Object attributeValue, CloseStatus status) {
        for (Map.Entry<String, WebSocketSession> entry : sessions.entrySet()) {
            WebSocketSession session = entry.getValue();

            if (!Objects.equals(attributeValue, session.getAttributes().get(attributeName))) {
                continue;
            }

            sessions.remove(entry.getKey(), session);

            try {
                if (session.isOpen()) {
                    session.close(status);
                }
            } catch (IOException | IllegalStateException ex) {
                // Already gone: there is nothing left to close.
            }
        }
    }
}

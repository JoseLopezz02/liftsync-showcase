package com.liftsync.config.websocket;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;

@Component
public class BlockWebSocketHandler extends TextWebSocketHandler {

    static final String BLOCK_ID_ATTRIBUTE = "blockId";
    private static final String USER_ID_ATTRIBUTE = "userId";

    /** Own registry - block sessions are never broadcast to from the chat endpoint. */
    private final WebSocketSessionRegistry sessions = new WebSocketSessionRegistry();

    private final MessageResolver messageResolver;
    private final SystemLogService systemLogService;

    public BlockWebSocketHandler(MessageResolver messageResolver,
                                SystemLogService systemLogService) {

        this.messageResolver = messageResolver;
        this.systemLogService = systemLogService;
    }


    @Override
    public void afterConnectionEstablished(@NonNull WebSocketSession session) throws IOException {
        try {

            Long userId = (Long) session.getAttributes().get(USER_ID_ATTRIBUTE);
            String blockId = (String) session.getAttributes().get(BLOCK_ID_ATTRIBUTE);
            if (userId == null || blockId == null) {
                session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                        messageResolver.getMessage("error.websocket.auth.context")));
                return;
            }

            sessions.register(session);
        }catch (Exception e) {

            systemLogService.error(
                    LogReason.BLOCK_WEB_SOCKET,
                    BlockWebSocketHandler.class,
                    e.getMessage()
            );

            session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                    messageResolver.getMessage("error.websocket.connection")));

        }
    }


    public void broadcastToBlock(String blockId, String payload) {
        sessions.broadcast(BLOCK_ID_ATTRIBUTE, blockId, new TextMessage(payload));
    }


    public void closeSessionsOf(Long userId) {
        sessions.closeAll(USER_ID_ATTRIBUTE, userId, CloseStatus.POLICY_VIOLATION);
    }

    @Override
    public void afterConnectionClosed(@NonNull WebSocketSession session,
                                      @NonNull CloseStatus status) {
        sessions.remove(session);
    }

}

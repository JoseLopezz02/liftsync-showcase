package com.liftsync.config.websocket;

import java.io.IOException;
import java.util.Locale;

import org.jspecify.annotations.NonNull;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.dto.response.chat.ChatMessageDTO;
import com.liftsync.dto.response.chat.ChatSocketErrorDTO;
import com.liftsync.exception.ApiException;
import com.liftsync.model.chat.ChatRoom;
import com.liftsync.model.log.LogReason;
import com.liftsync.model.user.User;
import com.liftsync.service.chat.ChatService;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.user.UserService;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    static final String ROOM_ID_ATTRIBUTE = "roomId";
    private static final String USER_ID_ATTRIBUTE = "userId";

    /** Own registry - chat sessions are never broadcast to from the block endpoint. */
    private final WebSocketSessionRegistry sessions = new WebSocketSessionRegistry();

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final ChatService chatService;
    private final UserService userService;
    private final MessageResolver messageResolver;
    private final SystemLogService systemLogService;

    public ChatWebSocketHandler(ChatService chatService,
                                UserService userService,
                                MessageResolver messageResolver,
                                SystemLogService systemLogService) {
        this.chatService = chatService;
        this.userService = userService;
        this.messageResolver = messageResolver;
        this.systemLogService = systemLogService;
    }


    @Override
    public void afterConnectionEstablished(@NonNull WebSocketSession session) throws Exception {
        try {

            Long userId = (Long) session.getAttributes().get(USER_ID_ATTRIBUTE);
            Long roomId = (Long) session.getAttributes().get(ROOM_ID_ATTRIBUTE);
            if (userId == null || roomId == null) {
                session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                        messageResolver.getMessage("error.websocket.auth.context")));
                return;
            }

            sessions.register(session);
        }catch (Exception e) {

            systemLogService.error(
                    LogReason.CHAT_WEB_SOCKET,
                    ChatWebSocketHandler.class,
                    e.getMessage()
            );

            session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                    messageResolver.getMessage("error.websocket.connection")));

        }
    }

    @Override
    public void handleTextMessage(WebSocketSession session, TextMessage message)
            throws IOException {

        String payload = message.getPayload();
        ChatMessageDTO chatMessageDTO = MAPPER.readValue(payload, ChatMessageDTO.class);

        Long userId = (Long) session.getAttributes().get(USER_ID_ATTRIBUTE);
        Long roomId = (Long) session.getAttributes().get(ROOM_ID_ATTRIBUTE);
        if (userId == null || roomId == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                    messageResolver.getMessage("error.websocket.auth.context")));
            return;
        }

        User user = userService.findUserById(userId);
        ChatRoom room;
        try {
            room = chatService.findRoomById(roomId);
        } catch (RuntimeException ex) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason(messageResolver
                    .getMessage("error.chat.websocket.context.invalid")));
            return;
        }

        if (user == null || !user.isActive() || room == null) {

            session.close(CloseStatus.NOT_ACCEPTABLE.withReason(
                    messageResolver.getMessage("error.chat.websocket.context.invalid")));

            return;
        }

        String outJson;

        LocaleContextHolder.setLocale(Locale.forLanguageTag(user.getDefaultLocale()));
        try {

            outJson = chatService.resolveChatMessageByType(chatMessageDTO, user, room);

        } catch (JacksonException ex) {

            systemLogService.error(
                    LogReason.CHAT_WEB_SOCKET,
                    ChatWebSocketHandler.class,
                    ex.getMessage()
            );

            session.close(CloseStatus.BAD_DATA.withReason(ex.getMessage()));
            return;
        } catch (ApiException ex) {

            sendError(session, ex.getMessage());
            return;
        } catch (RuntimeException ex) {

            systemLogService.error(
                    LogReason.CHAT_WEB_SOCKET,
                    ChatWebSocketHandler.class,
                    "Chat message not saved userId={} roomId={}: {}", userId, roomId, ex.getMessage(), ex
            );

            sendError(session, messageResolver.getMessage("error.chat.notsent"));
            return;
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }

        sessions.broadcast(ROOM_ID_ATTRIBUTE, roomId, new TextMessage(outJson));
    }

    // Only the sender hears why, and the socket stays open: closing it lost the reason and made the
    // client reconnect.
    private void sendError(WebSocketSession session, String message) {
        sessions.sendTo(session, new TextMessage(MAPPER.writeValueAsString(ChatSocketErrorDTO.of(message))));
    }

    public void broadcastToChat(String roomId, String payload){
        sessions.broadcast(ROOM_ID_ATTRIBUTE, roomId, new TextMessage(payload));
    }


    public void closeSessionsOf(Long userId) {
        sessions.closeAll(USER_ID_ATTRIBUTE, userId, CloseStatus.POLICY_VIOLATION);
    }

    public void closeSessionsOfRoom(Long roomId) {
        sessions.closeAll(ROOM_ID_ATTRIBUTE, roomId, CloseStatus.POLICY_VIOLATION);
    }

    @Override
    public void afterConnectionClosed(@NonNull WebSocketSession session, @NonNull CloseStatus status) {
        sessions.remove(session);
    }
}

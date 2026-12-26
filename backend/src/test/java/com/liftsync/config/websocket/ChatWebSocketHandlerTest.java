package com.liftsync.config.websocket;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.BadRequestException;
import com.liftsync.model.chat.ChatRoom;
import com.liftsync.model.user.User;
import com.liftsync.service.chat.ChatService;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.user.UserService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatWebSocketHandlerTest {

    private static final String CHAT_FRAME = "{\"type\":\"CHAT\",\"chatContent\":{\"content\":\"hi\"}}";

    private final ChatService chatService = mock(ChatService.class);
    private final UserService userService = mock(UserService.class);
    private final WebSocketSession session = mock(WebSocketSession.class);
    private final User sender = new User();
    private final ChatRoom room = new ChatRoom();

    private ChatWebSocketHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        StaticMessageSource messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        handler = new ChatWebSocketHandler(chatService, userService, new MessageResolver(messages),
                mock(SystemLogService.class));

        Map<String, Object> attributes = new HashMap<>();
        attributes.put("userId", 1L);
        attributes.put("roomId", 2L);
        when(session.getId()).thenReturn("s1");
        when(session.getAttributes()).thenReturn(attributes);
        when(session.isOpen()).thenReturn(true);

        sender.setActive(true);
        when(userService.findUserById(1L)).thenReturn(sender);
        when(chatService.findRoomById(2L)).thenReturn(room);

        handler.afterConnectionEstablished(session);
    }

    @Test
    @DisplayName("A refused message answers the sender with an ERROR frame and keeps the socket open")
    void handleTextMessage_whenRefused_thenErrorFrameAndStaysOpen() throws Exception {
        when(chatService.resolveChatMessageByType(any(), eq(sender), eq(room)))
                .thenThrow(new BadRequestException("error.chat.media.key.required"));

        handler.handleTextMessage(session, new TextMessage(CHAT_FRAME));

        JsonNode frame = sentFrame();
        assertThat(frame.get("type").asString()).isEqualTo("ERROR");
        assertThat(frame.get("message").asString()).isEqualTo("error.chat.media.key.required");
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    @DisplayName("An unexpected failure answers with the generic not-sent message instead of a 1011 close")
    void handleTextMessage_whenUnexpectedFailure_thenGenericErrorFrame() throws Exception {
        when(chatService.resolveChatMessageByType(any(), eq(sender), eq(room)))
                .thenThrow(new IllegalStateException("db down"));

        handler.handleTextMessage(session, new TextMessage(CHAT_FRAME));

        JsonNode frame = sentFrame();
        assertThat(frame.get("type").asString()).isEqualTo("ERROR");
        assertThat(frame.get("message").asString()).isEqualTo("error.chat.notsent");
        verify(session, never()).close(any(CloseStatus.class));
    }

    private JsonNode sentFrame() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<WebSocketMessage<?>> sent = ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(session).sendMessage(sent.capture());
        return JsonMapper.builder().build().readTree((String) sent.getValue().getPayload());
    }
}

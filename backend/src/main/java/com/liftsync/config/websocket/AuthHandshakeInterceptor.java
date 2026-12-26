package com.liftsync.config.websocket;

import com.liftsync.config.security.SecurityPaths;
import com.liftsync.model.chat.ChatRoom;
import com.liftsync.model.log.LogReason;
import com.liftsync.model.user.User;
import com.liftsync.service.chat.ChatService;
import com.liftsync.service.auth.WebSocketTicketService;
import com.liftsync.service.block.BlockService;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.user.UserService;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeFailureException;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

@Component
public class AuthHandshakeInterceptor implements HandshakeInterceptor {

    private final WebSocketTicketService webSocketTicketService;
    private final UserService userService;
    private final ChatService chatService;
    private final BlockService blockService;
    private final SystemLogService systemLogService;

    public AuthHandshakeInterceptor(WebSocketTicketService webSocketTicketService,
                                    UserService userService,
                                    ChatService chatService,
                                    BlockService blockService,
                                    SystemLogService systemLogService) {
        this.chatService = chatService;
        this.userService = userService;
        this.webSocketTicketService = webSocketTicketService;
        this.blockService = blockService;
        this.systemLogService = systemLogService;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            @NonNull ServerHttpResponse response,
            @NonNull WebSocketHandler wsHandler,
            @NonNull Map<String, Object> attributes) throws HandshakeFailureException {

        MultiValueMap<String, String> params = UriComponentsBuilder
                .fromUri(request.getURI())
                .build()
                .getQueryParams();

        String path = request.getURI().getPath();

        try {

            Long userId = webSocketTicketService.redeem(params.getFirst("ticket"), path);
            if (userId == null) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }

            User user = userService.findUserById(userId);
            if (user == null || !user.isActive()) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }

            if (SecurityPaths.CHAT_WS_PATH.equals(path)) {
                return authorizeChat(params, user, attributes, response);
            }

            if (SecurityPaths.BLOCKS_WS_PATH.equals(path)) {
                return authorizeBlock(params, user, attributes, response);
            }

            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;

        } catch (Exception ex) {
            systemLogService.error(
                    LogReason.WEB_SOCKET,
                    AuthHandshakeInterceptor.class,
                    ex.getMessage()
            );

            response.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
            return false;
        }
    }

    private boolean authorizeChat(MultiValueMap<String, String> params,
                                  User user,
                                  Map<String, Object> attributes,
                                  ServerHttpResponse response) {

        String roomPublicId = params.getFirst("roomId");
        if (roomPublicId == null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        ChatRoom room = chatService.findRoomByPublicId(roomPublicId);
        if (room == null) {
            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;
        }

        if (chatService.isNotParticipantInRoom(user.getId(), room.getId())) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        attributes.put("userId", user.getId());
        attributes.put("roomId", room.getId());
        return true;
    }

    private boolean authorizeBlock(MultiValueMap<String, String> params,
                                   User user,
                                   Map<String, Object> attributes,
                                   ServerHttpResponse response) {
        String blockId = params.getFirst("blockId");
        if (blockId == null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        if (!blockService.isUserAuthorizedForBlock(blockId, user.getId(), user.getRole())) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        attributes.put("userId", user.getId());
        attributes.put("blockId", blockId);
        return true;
    }

    @Override
    public void afterHandshake(
            @NonNull ServerHttpRequest request,
            @NonNull ServerHttpResponse response,
            @NonNull WebSocketHandler wsHandler,
            Exception exception) {

        if(exception != null){
            systemLogService.error(
                    LogReason.WEB_SOCKET,
                    AuthHandshakeInterceptor.class,
                    exception.getMessage()
            );
        }

    }

}

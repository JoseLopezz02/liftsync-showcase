package com.liftsync.config.websocket;

import com.liftsync.config.security.SecurityPaths;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;

import java.util.Arrays;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    @Value("${env.frontend.allowed-origins}")
    private String allowedOrigins;

    private final AuthHandshakeInterceptor authInterceptor;
    private final ChatWebSocketHandler chatHandler;
    private final BlockWebSocketHandler blockHandler;

    public WebSocketConfig(AuthHandshakeInterceptor authInterceptor,
                           ChatWebSocketHandler chatHandler,
                           BlockWebSocketHandler blockHandler) {
        this.authInterceptor = authInterceptor;
        this.chatHandler = chatHandler;
        this.blockHandler = blockHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String[] origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .toArray(String[]::new);

        registry
                .addHandler(chatHandler, SecurityPaths.CHAT_WS_PATH)
                .addInterceptors(authInterceptor)
                .setAllowedOrigins(origins);

        registry
                .addHandler(blockHandler, SecurityPaths.BLOCKS_WS_PATH)
                .addInterceptors(authInterceptor)
                .setAllowedOrigins(origins);
    }

}

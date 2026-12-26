package com.liftsync.config.security;


public enum WebSocketScope {

    CHAT(SecurityPaths.CHAT_WS_PATH),
    BLOCKS(SecurityPaths.BLOCKS_WS_PATH);

    private final String path;

    WebSocketScope(String path) {
        this.path = path;
    }

    public String path() {
        return this.path;
    }
}

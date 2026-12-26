package com.liftsync.service.auth;

import java.time.Instant;

public record WebSocketTicket(Long userId, String path, Instant expiresAt) {}

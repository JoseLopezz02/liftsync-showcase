package com.liftsync.service.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.liftsync.util.SecureTokenGenerator;


@Service
public class WebSocketTicketService {

    static final Duration TTL = Duration.ofSeconds(30);

    private final Map<String, WebSocketTicket> tickets = new ConcurrentHashMap<>();


    public String issue(Long userId, String path) {
        purgeExpired();

        String ticket = SecureTokenGenerator.generate();

        tickets.put(ticket, new WebSocketTicket(userId, path, Instant.now().plus(TTL)));

        return ticket;
    }

    public Long redeem(String ticket, String path) {
        if (ticket == null) {
            return null;
        }

        WebSocketTicket found = tickets.remove(ticket);
        if (found == null || found.expiresAt().isBefore(Instant.now())) {
            return null;
        }

        return found.path().equals(path) ? found.userId() : null;
    }

    public long ttlSeconds() {
        return TTL.toSeconds();
    }

    private void purgeExpired() {
        Instant now = Instant.now();

        tickets.values().removeIf(ticket -> ticket.expiresAt().isBefore(now));
    }
}

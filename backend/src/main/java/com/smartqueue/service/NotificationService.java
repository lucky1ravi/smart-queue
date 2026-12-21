package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.NotificationRepository;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class NotificationService {
    private final NotificationRepository repo;
    private final EventPublisher events;
    private final EmailService email;

    public NotificationService(NotificationRepository repo, EventPublisher events, EmailService email) {
        this.repo = repo; this.events = events; this.email = email;
    }

    /** Stores an in-app notification, pushes it over WebSocket and (optionally) e-mails it. */
    public void notify(AppUser user, String type, String message, Long tokenId) {
        if (user == null) return;
        Notification n = new Notification();
        n.setUser(user); n.setType(type); n.setMessage(message); n.setTokenId(tokenId);
        repo.save(n);
        events.toUser(user.getId(), view(n));
        email.send(user.getEmail(), "Smart Queue: " + type.replace('_', ' ').toLowerCase(), message);
    }

    public static Map<String, Object> view(Notification n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId()); m.put("type", n.getType()); m.put("message", n.getMessage());
        m.put("tokenId", n.getTokenId()); m.put("read", n.isRead()); m.put("createdAt", n.getCreatedAt());
        return m;
    }
}

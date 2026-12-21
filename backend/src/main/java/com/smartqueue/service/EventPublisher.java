package com.smartqueue.service;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Map;

/** Pushes WebSocket events, but only after the DB transaction has committed. */
@Service
public class EventPublisher {
    private final SimpMessagingTemplate ws;
    public EventPublisher(SimpMessagingTemplate ws) { this.ws = ws; }

    public void queueChanged(Long orgId, Long departmentId, String reason) {
        afterCommit(() -> ws.convertAndSend("/topic/org/" + orgId + "/queue",
                Map.of("type", "QUEUE_UPDATED", "departmentId", departmentId == null ? 0 : departmentId, "reason", reason)));
    }

    public void toUser(Long userId, Object payload) {
        afterCommit(() -> ws.convertAndSendToUser(String.valueOf(userId), "/queue/notifications", payload));
    }

    private void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { r.run(); }
            });
        } else r.run();
    }
}

package com.smartqueue.service;
import org.slf4j.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.CompletableFuture;

@Component
public class Jobs {
    private static final Logger log = LoggerFactory.getLogger(Jobs.class);
    private final QueueService queue; private final PredictionService prediction;
    public Jobs(QueueService queue, PredictionService prediction) { this.queue = queue; this.prediction = prediction; }

    /** "Queue delayed" notifications. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void delays() { try { queue.checkDelays(); } catch (Exception e) { log.warn("delay check failed", e); } }

    /** Close yesterday's unserved tokens: every night, and at start-up in case the server was off overnight. */
    @Scheduled(cron = "0 5 0 * * *", zone = "${app.timezone:}")
    @EventListener(ApplicationReadyEvent.class)
    public void expireOldTokens() {
        try { int n = queue.expireOldTokens(); if (n > 0) log.info("Expired {} unserved tokens from previous days", n); }
        catch (Exception e) { log.warn("expiring old tokens failed", e); }
    }

    /** Re-train the waiting-time model with the latest completed tokens every night. */
    @Scheduled(cron = "0 30 2 * * *")
    public void nightlyRetrain() { log.info("Nightly ML retrain: {}", prediction.retrain()); }

    /** Also train once at start-up (in the background) so the model matches the data in the database. */
    @EventListener(ApplicationReadyEvent.class)
    public void trainOnStartup() {
        CompletableFuture.runAsync(() -> {
            try { Thread.sleep(4000); log.info("Start-up ML retrain: {}", prediction.retrain()); } catch (Exception ignored) {}
        });
    }
}

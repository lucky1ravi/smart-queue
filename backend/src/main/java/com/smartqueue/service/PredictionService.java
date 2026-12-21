package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.time.*;
import java.util.*;

/**
 * Waiting-time prediction.
 * 1. Asks the Python ML service (scikit-learn model trained on historical queue data).
 * 2. If the ML service is unreachable, falls back to the classic formula
 *       wait = peopleAhead * avgServiceMinutes / activeCounters
 */
@Service
public class PredictionService {
    private static final Logger log = LoggerFactory.getLogger(PredictionService.class);

    public record Estimate(int minutes, int peopleAhead, int activeCounters, double avgServiceMinutes, String source) {}

    private final CounterRepository counters;
    private final TokenRepository tokens;
    private final RestClient ml;
    private final boolean mlEnabled;
    private final ZoneId zone;
    private volatile long mlDownUntil = 0;

    public PredictionService(CounterRepository counters, TokenRepository tokens,
                             @Value("${app.ml.url:http://localhost:5000}") String url,
                             @Value("${app.ml.enabled:true}") boolean mlEnabled,
                             @Value("${app.timezone:}") String tz) {
        this.counters = counters; this.tokens = tokens; this.mlEnabled = mlEnabled;
        this.zone = tz == null || tz.isBlank() ? ZoneId.systemDefault() : ZoneId.of(tz);
        var f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(800); f.setReadTimeout(1500);
        this.ml = RestClient.builder().baseUrl(url).requestFactory(f).build();
    }

    public ZoneId zone() { return zone; }

    public int activeCounters(Department dept) {
        return (int) counters.findByBranchIdOrderByNumber(dept.getBranch().getId()).stream()
                .filter(Counter::isOperational)
                .filter(c -> c.getDepartment() == null || c.getDepartment().getId().equals(dept.getId()))
                .count();
    }

    /** Average minutes per customer for a service: recent history blended with the configured default. */
    public double avgServiceMinutes(ServiceType s) {
        List<QueueToken> done = tokens.findTop200ByServiceIdAndStatusAndCompletedAtAfterOrderByCompletedAtDesc(
                s.getId(), TokenStatus.COMPLETED, Instant.now().minus(Duration.ofDays(14)));
        double sum = 0; int n = 0;
        for (QueueToken t : done) {
            if (t.getStartedAt() == null || t.getCompletedAt() == null) continue;
            double m = Duration.between(t.getStartedAt(), t.getCompletedAt()).toSeconds() / 60.0;
            if (m >= 0.2 && m < 180) { sum += m; n++; }
        }
        double prior = s.getDefaultServiceMinutes(), w = 3;      // prior counts as 3 observations
        return Math.round(((prior * w + sum) / (w + n)) * 10) / 10.0;
    }

    public Estimate estimate(ServiceType service, int peopleAhead) {
        Department dept = service.getDepartment();
        int active = activeCounters(dept);
        double avg = avgServiceMinutes(service);
        int eff = Math.max(1, active);
        Integer predicted = peopleAhead == 0 ? Integer.valueOf(0) : callMl(peopleAhead, eff, avg);
        String source = "ML";
        if (predicted == null) {
            predicted = (int) Math.ceil(peopleAhead * avg / eff);
            source = "FORMULA";
        }
        return new Estimate(predicted, peopleAhead, active, avg, source);
    }

    private Integer callMl(int ahead, int counters, double avg) {
        if (!mlEnabled || System.currentTimeMillis() < mlDownUntil) return null;
        try {
            LocalDateTime now = LocalDateTime.now(zone);
            Map<String, Object> body = Map.of("queue_length", ahead, "active_counters", counters,
                    "avg_service_minutes", avg, "hour", now.getHour(), "day_of_week", now.getDayOfWeek().getValue() - 1);
            Map<?, ?> r = ml.post().uri("/predict").body(body).retrieve().body(Map.class);
            if (r != null && r.get("predicted_wait_minutes") instanceof Number n) return (int) Math.max(0, Math.round(n.doubleValue()));
        } catch (Exception e) {
            mlDownUntil = System.currentTimeMillis() + 30_000;      // don't hammer a dead service
            log.warn("ML service unavailable ({}); using formula for 30s", e.getMessage());
        }
        return null;
    }

    /** Sends completed tokens to the ML service as training rows. Returns the service's answer or an error map. */
    public Map<String, Object> retrain() {
        List<QueueToken> done = tokens.findTop5000ByStatusAndCompletedAtAfterOrderByCompletedAtDesc(
                TokenStatus.COMPLETED, Instant.now().minus(Duration.ofDays(60)));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (QueueToken t : done) {
            if (t.getCalledAt() == null || t.getAheadAtJoin() <= 0 || t.getType() == TokenType.APPOINTMENT) continue;
            LocalDateTime ts = LocalDateTime.ofInstant(t.getCreatedAt(), zone);
            double wait = Duration.between(t.getCreatedAt(), t.getCalledAt()).toSeconds() / 60.0;
            Map<String, Object> r = new HashMap<>();
            r.put("queue_length", t.getAheadAtJoin()); r.put("active_counters", Math.max(1, t.getCountersAtJoin()));
            r.put("avg_service_minutes", t.getAvgServiceAtJoin()); r.put("hour", ts.getHour());
            r.put("day_of_week", ts.getDayOfWeek().getValue() - 1); r.put("wait_minutes", Math.round(wait * 10) / 10.0);
            rows.add(r);
        }
        try {
            Map<?, ?> res = ml.post().uri("/train").body(Map.of("records", rows)).retrieve().body(Map.class);
            mlDownUntil = 0;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("sentRecords", rows.size());
            if (res != null) res.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        } catch (Exception e) {
            return Map.of("error", "ML service unreachable: " + e.getMessage(), "sentRecords", rows.size());
        }
    }
}

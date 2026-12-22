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
 * 1. Works out a base estimate: every counter becomes free when its current customer is done, then the people ahead
 *    are handed one by one to whichever counter is free first (for an idle department: ahead / counters rounds of service).
 * 2. Asks the Python ML service (scikit-learn model trained on historical queue data) to correct that base.
 * 3. If the ML service is unreachable, the base itself is the answer (source = FORMULA).
 * When a counter is free right now the wait is simply 0 and source is null: nothing was predicted.
 */
@Service
public class PredictionService {
    private static final Logger log = LoggerFactory.getLogger(PredictionService.class);

    public record Estimate(int minutes, int peopleAhead, int activeCounters, double avgServiceMinutes, String source, double workAhead) {}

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

    public int activeCounters(Department dept) { return operationalCounters(dept).size(); }

    private List<Counter> operationalCounters(Department dept) {
        return counters.findByBranchIdOrderByNumber(dept.getBranch().getId()).stream()
                .filter(Counter::isOperational)
                .filter(c -> c.getDepartment() == null || c.getDepartment().getId().equals(dept.getId()))
                .toList();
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
        List<Counter> open = operationalCounters(dept);
        int active = open.size(), eff = Math.max(1, active);
        double avg = avgServiceMinutes(service);
        double[] freeIn = new double[eff];                       // minutes until each counter is free (0 = idle)
        for (int i = 0; i < active; i++) freeIn[i] = remainingMinutes(open.get(i));
        double base = baseWait(freeIn, peopleAhead, avg);
        if (base <= 0) return new Estimate(0, peopleAhead, active, avg, null, 0);
        double workAhead = base * eff / avg;
        Integer predicted = callMl(workAhead, eff, avg);
        String source = "ML";
        if (predicted == null) {
            predicted = (int) Math.ceil(base);
            source = "FORMULA";
        }
        return new Estimate(predicted, peopleAhead, active, avg, source, workAhead);
    }

    /** Minutes until somebody joining behind `ahead` people is called, given when each counter becomes free. */
    public static double baseWait(double[] freeIn, int ahead, double avg) {
        PriorityQueue<Double> free = new PriorityQueue<>();
        for (double f : freeIn) free.add(f);
        for (int i = 0; i < ahead; i++) free.add(free.poll() + avg);
        return free.peek();
    }

    /** Expected minutes left for a customer being served; an overrunning service still counts as 20% of the average. */
    public static double remaining(double avg, double elapsedMinutes) { return Math.max(avg * 0.2, avg - elapsedMinutes); }

    private double remainingMinutes(Counter c) {
        return tokens.findByCounterIdAndStatusIn(c.getId(), List.of(TokenStatus.CALLED, TokenStatus.SERVING)).stream().mapToDouble(t ->
                remaining(avgServiceMinutes(t.getService()), t.getStartedAt() == null ? 0 : Duration.between(t.getStartedAt(), Instant.now()).toSeconds() / 60.0))
                .max().orElse(0);
    }

    private Integer callMl(double workAhead, int counters, double avg) {
        if (!mlEnabled || System.currentTimeMillis() < mlDownUntil) return null;
        try {
            LocalDateTime now = LocalDateTime.now(zone);
            Map<String, Object> body = Map.of("queue_length", workAhead, "active_counters", counters,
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
            double work = t.getWorkAheadAtJoin() != null ? t.getWorkAheadAtJoin() : t.getAheadAtJoin();
            if (t.getCalledAt() == null || work <= 0 || t.getType() == TokenType.APPOINTMENT) continue;
            if (t.getFirstCalledAt() == null && t.getNote() != null) continue;     // older transferred row: its first call was overwritten
            LocalDateTime ts = LocalDateTime.ofInstant(t.getCreatedAt(), zone);
            double wait = Duration.between(t.getCreatedAt(), t.waitEndedAt()).toSeconds() / 60.0;
            Map<String, Object> r = new HashMap<>();
            r.put("queue_length", work); r.put("active_counters", Math.max(1, t.getCountersAtJoin()));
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

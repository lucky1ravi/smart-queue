package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import java.util.stream.*;

/** Dashboard numbers, chart series, peak-hour analysis and smart counter recommendations. */
@Service
public class AnalyticsService {
    private final TokenRepository tokens;
    private final CounterRepository counters;
    private final DepartmentRepository depts;
    private final OrganizationRepository orgs;
    private final BranchRepository branches;
    private final FeedbackRepository feedback;
    private final QueueService queue;
    private final PredictionService prediction;
    private final int warnPerCounter, criticalPerCounter;

    public AnalyticsService(TokenRepository tokens, CounterRepository counters, DepartmentRepository depts,
                            OrganizationRepository orgs, BranchRepository branches, FeedbackRepository feedback, QueueService queue, PredictionService prediction,
                            @Value("${app.recommend.warn-per-counter:8}") int warn, @Value("${app.recommend.critical-per-counter:15}") int critical) {
        this.tokens = tokens; this.counters = counters; this.depts = depts; this.orgs = orgs; this.branches = branches; this.feedback = feedback;
        this.queue = queue; this.prediction = prediction; this.warnPerCounter = warn; this.criticalPerCounter = critical;
    }

    private ZoneId zone() { return prediction.zone(); }
    private LocalDateTime local(Instant i) { return LocalDateTime.ofInstant(i, zone()); }
    private Instant dayStart(LocalDate d) { return d.atStartOfDay(zone()).toInstant(); }

    private List<QueueToken> range(Long orgId, Long branchId, LocalDate from, LocalDate toInclusive) {
        var all = tokens.findByOrganizationIdAndCreatedAtBetween(orgId, dayStart(from), dayStart(toInclusive.plusDays(1)));
        return branchId == null ? all : all.stream().filter(t -> t.getBranch() != null && t.getBranch().getId().equals(branchId)).toList();
    }
    private List<Counter> countersOf(Long orgId, Long branchId) {
        return branchId == null ? counters.findByOrganizationIdOrderByNumber(orgId) : counters.findByBranchIdOrderByNumber(checkBranch(orgId, branchId));
    }
    private List<Department> deptsOf(Long orgId, Long branchId) {
        return branchId == null ? depts.findByOrganizationIdOrderByName(orgId) : depts.findByBranchIdOrderByName(checkBranch(orgId, branchId));
    }
    /** Verifies the branch belongs to the organization (an admin must never read another organization's branch). */
    private Long checkBranch(Long orgId, Long branchId) {
        Branch b = branches.findById(branchId).orElseThrow(() -> ApiException.notFound("Branch"));
        if (!b.getOrganization().getId().equals(orgId)) throw ApiException.forbidden("Not your branch");
        return branchId;
    }
    /** Hour range to chart: the branch's opening hours, or the widest range across all branches. */
    private int[] hours(Long orgId, Long branchId) {
        List<Branch> bs = branchId == null ? branches.findByOrganizationIdOrderByName(orgId) : List.of(branches.findById(checkBranch(orgId, branchId)).orElseThrow());
        int h0 = bs.stream().mapToInt(b -> b.getOpenTime().getHour()).min().orElse(9);
        int h1 = bs.stream().mapToInt(b -> b.getCloseTime().getHour()).max().orElse(17);
        return new int[]{h0, Math.max(h0 + 1, h1)};
    }
    private static double avg(Stream<Double> s) { return Math.round(s.mapToDouble(d -> d).average().orElse(0) * 10) / 10.0; }
    private static double waitMin(QueueToken t) { return Duration.between(t.getCreatedAt(), t.waitEndedAt()).toSeconds() / 60.0; }
    private static double serviceMin(QueueToken t) { return Duration.between(t.getStartedAt(), t.getCompletedAt()).toSeconds() / 60.0; }

    public Map<String, Object> summary(Long orgId, Long branchId) {
        LocalDate today = LocalDate.now(zone());
        List<QueueToken> td = range(orgId, branchId, today, today);
        List<QueueToken> waitingNow = tokens.findByOrganizationIdAndStatusIn(orgId, List.of(TokenStatus.WAITING)).stream()
                .filter(t -> branchId == null || (t.getBranch() != null && t.getBranch().getId().equals(branchId))).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customersToday", td.size());
        m.put("currentlyWaiting", waitingNow.size());
        m.put("completed", td.stream().filter(t -> t.getStatus() == TokenStatus.COMPLETED).count());
        m.put("cancelled", td.stream().filter(t -> t.getStatus() == TokenStatus.CANCELLED).count());
        m.put("activeCounters", countersOf(orgId, branchId).stream().filter(Counter::isOperational).count());
        m.put("avgWaitMinutes", avg(td.stream().filter(t -> t.getCalledAt() != null).map(QueueTokenWait::of)));
        m.put("avgServiceMinutes", avg(td.stream().filter(t -> t.getStatus() == TokenStatus.COMPLETED && t.getStartedAt() != null).map(t -> serviceMin(t))));
        List<Map<String, Object>> ph = peakHours(orgId, branchId);
        m.put("peakHour", ph.stream().max(Comparator.comparingDouble(x -> (double) x.get("avgCustomers")))
                .filter(x -> (double) x.get("avgCustomers") > 0).map(x -> (String) x.get("label")).orElse("-"));
        Map<String, Long> byDept = waitingNow.stream().collect(Collectors.groupingBy(t -> t.getDepartment().getName(), Collectors.counting()));
        m.put("longestQueue", byDept.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("-"));
        return m;
    }

    /** helper so avg() can use method refs on the wait time */
    private static final class QueueTokenWait { static Double of(QueueToken t) { return waitMin(t); } }

    public Map<String, Object> charts(Long orgId, Long branchId, int days) {
        LocalDate today = LocalDate.now(zone());
        List<QueueToken> hist = range(orgId, branchId, today.minusDays(days - 1L), today);
        List<QueueToken> td = hist.stream().filter(t -> local(t.getCreatedAt()).toLocalDate().equals(today)).toList();
        int[] hr = hours(orgId, branchId); int h0 = hr[0], h1 = hr[1];

        List<Map<String, Object>> perHour = new ArrayList<>(), waitPerHour = new ArrayList<>();
        for (int h = h0; h < h1; h++) {
            final int hh = h;
            List<QueueToken> inH = td.stream().filter(t -> local(t.getCreatedAt()).getHour() == hh).toList();
            perHour.add(Map.of("hour", h, "label", hourLabel(h), "count", inH.size()));
            waitPerHour.add(Map.of("hour", h, "label", hourLabel(h),
                    "avgWait", avg(inH.stream().filter(t -> t.getCalledAt() != null).map(QueueTokenWait::of))));
        }
        List<Map<String, Object>> daily = new ArrayList<>();
        for (int i = days - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            List<QueueToken> dd = hist.stream().filter(t -> local(t.getCreatedAt()).toLocalDate().equals(d)).toList();
            daily.add(Map.of("date", d.toString(), "count", dd.size(),
                    "completed", dd.stream().filter(t -> t.getStatus() == TokenStatus.COMPLETED).count(),
                    "cancelled", dd.stream().filter(t -> t.getStatus() == TokenStatus.CANCELLED).count()));
        }
        List<Map<String, Object>> queueLen = new ArrayList<>();
        for (Department d : deptsOf(orgId, branchId))
            queueLen.add(Map.of("department", branchId == null ? d.getName() + " · " + d.getBranch().getName() : d.getName(), "waiting", queue.waitingSorted(d.getId()).size()));

        // utilisation: busy minutes of each counter today / length of today's working window so far.
        // Window = from opening (or the first token, if earlier) to now (capped at closing time), at least 30 min.
        LocalDateTime open = today.atTime(hr[0], 0), close = today.atTime(Math.min(23, hr[1]), 0), nowL = LocalDateTime.now(zone());
        LocalDateTime first = td.stream().map(t -> local(t.getCreatedAt())).min(Comparator.naturalOrder()).orElse(open);
        LocalDateTime winStart = first.isBefore(open) ? first : open;
        LocalDateTime winEnd = nowL.isAfter(close) ? close : nowL;
        double openMin = Math.max(30, Duration.between(winStart, winEnd).toMinutes());
        List<Map<String, Object>> util = new ArrayList<>();
        for (Counter c : countersOf(orgId, branchId)) {
            double busy = td.stream().filter(t -> t.getCounter() != null && t.getCounter().getId().equals(c.getId()) && t.getCalledAt() != null)
                    .mapToDouble(t -> Duration.between(t.getCalledAt(), t.getCompletedAt() != null ? t.getCompletedAt() : Instant.now()).toSeconds() / 60.0).sum();
            util.add(Map.of("counter", (branchId == null ? c.getBranch().getName() + " · " : "") + "Counter " + c.getNumber(), "utilization", Math.min(100, Math.round(busy / openMin * 1000) / 10.0)));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customersPerHour", perHour); m.put("avgWaitPerHour", waitPerHour); m.put("queueLength", queueLen);
        m.put("dailyTraffic", daily); m.put("counterUtilization", util);
        m.put("completedVsCancelled", Map.of("completed", daily.stream().mapToLong(x -> (long) x.get("completed")).sum(),
                "cancelled", daily.stream().mapToLong(x -> (long) x.get("cancelled")).sum()));
        return m;
    }

    /** Busiest hours based on the last 28 days (average customers per hour). */
    public List<Map<String, Object>> peakHours(Long orgId, Long branchId) {
        LocalDate today = LocalDate.now(zone());
        List<QueueToken> hist = range(orgId, branchId, today.minusDays(27), today);
        long daysWithData = Math.max(1, hist.stream().map(t -> local(t.getCreatedAt()).toLocalDate()).distinct().count());
        int[] hr = hours(orgId, branchId); int h0 = hr[0], h1 = hr[1];
        double[] avgs = new double[24];
        for (int h = h0; h < h1; h++) { final int hh = h;
            avgs[h] = Math.round(hist.stream().filter(t -> local(t.getCreatedAt()).getHour() == hh).count() * 10.0 / daysWithData) / 10.0; }
        double max = Arrays.stream(avgs).max().orElse(0);
        List<Map<String, Object>> out = new ArrayList<>();
        for (int h = h0; h < h1; h++) {
            double r = max == 0 ? 0 : avgs[h] / max;
            String level = r >= 0.85 ? "VERY_HIGH" : r >= 0.6 ? "HIGH" : r >= 0.35 ? "MEDIUM" : "LOW";
            out.add(Map.of("hour", h, "label", hourLabel(h), "avgCustomers", avgs[h], "level", level));
        }
        return out;
    }

    /** Smart counter recommendation: long queue + too few counters => suggest opening another one. */
    public List<Map<String, Object>> recommendations(Long orgId, Long branchId) {
        List<Counter> all = countersOf(orgId, branchId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Department d : deptsOf(orgId, branchId)) {
            int waiting = queue.waitingSorted(d.getId()).size();
            List<Counter> serving = all.stream().filter(Counter::isOperational)
                    .filter(c -> c.getBranch().getId().equals(d.getBranch().getId()) && (c.getDepartment() == null || c.getDepartment().getId().equals(d.getId()))).toList();
            int active = serving.size();
            double perCounter = active == 0 ? waiting : (double) waiting / active;
            if (waiting == 0 || perCounter < warnPerCounter) continue;
            String severity = active == 0 || perCounter >= criticalPerCounter ? "CRITICAL" : "WARNING";
            List<Counter> spare = all.stream().filter(c -> !c.isOperational())
                    .filter(c -> c.getBranch().getId().equals(d.getBranch().getId()))
                    .filter(c -> c.getDepartment() == null || c.getDepartment().getId().equals(d.getId())).toList();
            // a switched-off counter with staff can be opened at once; any other spare counter needs a staff member first
            Counter ready = spare.stream().filter(c -> !c.isActive() && c.getStaff() != null && c.getStaff().isActive()).findFirst().orElse(null);
            String action = ready != null ? "Open Counter " + ready.getNumber() + "."
                    : spare.isEmpty() ? "Add a new counter for " + d.getName() + " and assign staff."
                    : "Assign an active staff member to Counter " + spare.get(0).getNumber() + (spare.get(0).isActive() ? "." : " and open it.");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("department", d.getName()); m.put("branch", d.getBranch().getName()); m.put("severity", severity); m.put("waiting", waiting); m.put("activeCounters", active);
            m.put("title", "⚠️ Long queue detected in " + d.getName() + " (" + d.getBranch().getName() + ")");
            m.put("message", "Current queue = " + waiting + ", active counters = " + active + ".");
            m.put("recommendation", action);
            m.put("counterId", ready == null ? null : ready.getId());       // set only when the counter can be opened right away
            out.add(m);
        }
        return out;
    }

    /** One row per branch for the "compare branches" table. */
    public List<Map<String, Object>> branchComparison(Long orgId) {
        LocalDate today = LocalDate.now(zone());
        List<QueueToken> all = range(orgId, null, today.minusDays(6), today);
        List<Feedback> fb = feedback.findByOrganizationIdOrderByCreatedAtDesc(orgId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Branch b : branches.findByOrganizationIdOrderByName(orgId)) {
            List<QueueToken> mine = all.stream().filter(t -> t.getBranch() != null && t.getBranch().getId().equals(b.getId())).toList();
            List<QueueToken> td = mine.stream().filter(t -> local(t.getCreatedAt()).toLocalDate().equals(today)).toList();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", b.getId()); m.put("name", b.getName()); m.put("active", b.isActive());
            m.put("customersToday", td.size());
            m.put("waitingNow", tokens.findByBranchIdAndStatusIn(b.getId(), List.of(TokenStatus.WAITING)).size());
            m.put("activeCounters", counters.findByBranchIdOrderByNumber(b.getId()).stream().filter(Counter::isOperational).count());
            m.put("avgWait7d", avg(mine.stream().filter(t -> t.getCalledAt() != null).map(QueueTokenWait::of)));
            m.put("customers7d", mine.size());
            m.put("rating", avg(fb.stream().filter(f -> f.getToken().getBranch() != null && f.getToken().getBranch().getId().equals(b.getId()))
                    .map(f -> (f.getServiceQuality() + f.getWaitingExperience() + f.getStaffBehaviour()) / 3.0)));
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> feedbackSummary(Long orgId) {
        List<Feedback> f = feedback.findByOrganizationIdOrderByCreatedAtDesc(orgId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", f.size());
        m.put("serviceQuality", avg(f.stream().map(x -> (double) x.getServiceQuality())));
        m.put("waitingExperience", avg(f.stream().map(x -> (double) x.getWaitingExperience())));
        m.put("staffBehaviour", avg(f.stream().map(x -> (double) x.getStaffBehaviour())));
        m.put("overall", avg(f.stream().map(x -> (x.getServiceQuality() + x.getWaitingExperience() + x.getStaffBehaviour()) / 3.0)));
        int[] dist = new int[5];
        f.forEach(x -> dist[Math.min(5, Math.max(1, Math.round((x.getServiceQuality() + x.getWaitingExperience() + x.getStaffBehaviour()) / 3f))) - 1]++);
        m.put("distribution", dist);
        return m;
    }

    static String hourLabel(int h) { int x = h % 12 == 0 ? 12 : h % 12; return x + (h < 12 ? " AM" : " PM"); }
}

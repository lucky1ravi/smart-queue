package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.security.AuthUser;
import com.smartqueue.service.PredictionService.Estimate;
import com.smartqueue.service.Views.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.*;
import java.util.stream.*;

/**
 * Heart of the system: issuing tokens and every staff action on the queue.
 * All state changes run under one lock + one DB transaction so two counters can never call the same token
 * and token numbers are never duplicated (single-instance deployment).
 */
@Service
public class QueueService {
    public static final List<TokenStatus> OPEN = List.of(TokenStatus.WAITING, TokenStatus.CALLED, TokenStatus.SERVING, TokenStatus.HELD);
    private static final List<TokenStatus> AT_COUNTER = List.of(TokenStatus.CALLED, TokenStatus.SERVING);

    private final TokenRepository tokens;
    private final ServiceTypeRepository services;
    private final CounterRepository counters;
    private final UserRepository users;
    private final FeedbackRepository feedback;
    private final PredictionService prediction;
    private final NotificationService notifications;
    private final EventPublisher events;
    private final TransactionTemplate tx;
    private final boolean enforceHours;
    private final ReentrantLock lock = new ReentrantLock();

    public QueueService(TokenRepository tokens, ServiceTypeRepository services, CounterRepository counters,
                        UserRepository users, FeedbackRepository feedback, PredictionService prediction,
                        NotificationService notifications, EventPublisher events, TransactionTemplate tx,
                        @org.springframework.beans.factory.annotation.Value("${app.enforce-opening-hours:true}") boolean enforceHours) {
        this.enforceHours = enforceHours;
        this.tokens = tokens; this.services = services; this.counters = counters; this.users = users;
        this.feedback = feedback; this.prediction = prediction; this.notifications = notifications;
        this.events = events; this.tx = tx;
    }

    private <T> T locked(Supplier<T> s) {
        lock.lock();
        try { return tx.execute(st -> s.get()); } finally { lock.unlock(); }
    }

    // ------------------------------------------------------------------ ordering helpers
    private static final Comparator<QueueToken> ORDER = Comparator
            .comparing((QueueToken t) -> !t.isPriority())          // appointment check-ins first
            .thenComparing(QueueToken::getQueuedAt).thenComparing(QueueToken::getId);

    private static int indexOf(List<QueueToken> list, Long id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).getId().equals(id)) return i;
        return -1;
    }

    public List<QueueToken> waitingSorted(Long departmentId) {
        return tokens.findByDepartmentIdAndStatus(departmentId, TokenStatus.WAITING).stream().sorted(ORDER).toList();
    }

    private Instant startOfToday() { return LocalDate.now(prediction.zone()).atStartOfDay(prediction.zone()).toInstant(); }

    // ------------------------------------------------------------------ issuing
    /** Can customers join this branch's queues by themselves right now? */
    public boolean isOpenNow(Branch b) {
        if (!b.isActive()) return false;
        LocalTime n = LocalTime.now(prediction.zone());
        return !enforceHours || (!n.isBefore(b.getOpenTime()) && n.isBefore(b.getCloseTime()));
    }

    /** A customer joins a queue from the app: only during the branch's opening hours. */
    public QueueToken takeToken(Long customerId, Long serviceId) {
        Branch b = services.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service")).getDepartment().getBranch();
        if (b.isActive() && !isOpenNow(b))
            throw ApiException.conflict(b.getName() + " is closed now. Opening hours: " + b.getOpenTime() + "-" + b.getCloseTime() + ". You can book an appointment instead.");
        return issueToken(customerId, serviceId, TokenType.WALK_IN, false, null);
    }

    /** Staff add a customer who has no phone or account. Allowed outside opening hours: the staff member decides at the door. */
    public QueueToken addWalkIn(Long staffId, Long serviceId, String guestName) {
        return locked(() -> {
            Counter c = counterOf(staffId);
            ServiceType s = services.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service"));
            if (!s.getDepartment().getBranch().getId().equals(c.getBranch().getId())) throw ApiException.forbidden("This service belongs to another branch");
            String name = guestName == null || guestName.isBlank() ? null : guestName.trim();
            return issueToken(null, serviceId, TokenType.WALK_IN, false, t -> t.setGuestName(name));
        });
    }

    /** customerId is null for a walk-in added by staff. */
    public QueueToken issueToken(Long customerId, Long serviceId, TokenType type, boolean priority, Consumer<QueueToken> hook) {
        return locked(() -> {
            ServiceType s = services.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service"));
            if (!s.isActive()) throw ApiException.bad("This service is currently not available");
            Department dept = s.getDepartment();
            if (!dept.getBranch().isActive()) throw ApiException.conflict("This branch is not accepting customers");
            AppUser customer = customerId == null ? null : users.findById(customerId).orElseThrow(() -> ApiException.notFound("Customer"));
            Organization org = dept.getOrganization();

            long mine = customer == null ? 0 : tokens.findByCustomerIdAndStatusIn(customerId, OPEN).stream()
                    .filter(t -> t.getOrganization().getId().equals(org.getId())).count();
            if (customer != null && mine >= org.getMaxActiveTokensPerCustomer())
                throw ApiException.conflict("You already have an active token at " + org.getName() + ". Cancel it first.");

            List<QueueToken> waiting = waitingSorted(dept.getId());
            if (org.getMaxQueueSize() > 0 && waiting.size() >= org.getMaxQueueSize())
                throw ApiException.conflict("The queue for " + dept.getName() + " is full right now. Please try later.");

            int ahead = priority ? (int) waiting.stream().filter(QueueToken::isPriority).count() : waiting.size();
            Estimate est = prediction.estimate(s, ahead);

            QueueToken t = new QueueToken();
            t.setOrganization(org); t.setBranch(dept.getBranch()); t.setDepartment(dept); t.setService(s); t.setCustomer(customer);
            t.setType(type); t.setPriority(priority);
            t.setSeq((int) tokens.countByServiceIdAndCreatedAtGreaterThanEqual(s.getId(), startOfToday()) + 1);
            t.setCode(s.getPrefix() + "-" + t.getSeq());
            t.setAheadAtJoin(ahead); t.setCountersAtJoin(est.activeCounters());
            t.setAvgServiceAtJoin(est.avgServiceMinutes()); t.setEstimatedWaitAtJoin(est.minutes());
            t.setWorkAheadAtJoin(est.workAhead());
            t.setApproachingNotified(ahead < org.getApproachingThreshold());   // already close: no extra ping
            t = tokens.save(t);
            if (hook != null) hook.accept(t);

            notifications.notify(customer, "TOKEN_CREATED", "🎫 Your token " + t.getCode() + " for " + s.getName() + " at "
                    + org.getName() + " is ready. " + ahead + " ahead, estimated wait " + est.minutes() + " min.", t.getId());
            events.queueChanged(org.getId(), dept.getId(), "TOKEN_ISSUED");
            return t;
        });
    }

    public QueueToken cancel(Long tokenId, AuthUser actor) {
        return locked(() -> {
            QueueToken t = tokens.findById(tokenId).orElseThrow(() -> ApiException.notFound("Token"));
            if (actor.role() == Role.CUSTOMER) {
                if (t.getCustomer() == null || !t.getCustomer().getId().equals(actor.id())) throw ApiException.forbidden("Not your token");
            } else if (!t.getOrganization().getId().equals(actor.orgId())) throw ApiException.forbidden("Not your organization's token");
            if (!t.getStatus().isOpen() && t.getStatus() != TokenStatus.SKIPPED) throw ApiException.conflict("Token is already " + t.getStatus());
            if (t.getStatus() == TokenStatus.SERVING) throw ApiException.conflict("Service already started - it cannot be cancelled");
            t.setStatus(TokenStatus.CANCELLED); t.setCompletedAt(Instant.now());
            tokens.save(t);
            if (actor.role() != Role.CUSTOMER) notifications.notify(t.getCustomer(), "CANCELLED", "Your token " + t.getCode() + " was cancelled by the organization.", t.getId());
            afterChange(t, "CANCELLED");
            return t;
        });
    }

    // ------------------------------------------------------------------ staff actions
    private Counter counterOf(Long staffId) {
        return counters.findByStaffId(staffId).filter(c -> c.getStaff().isActive()).orElseThrow(() -> ApiException.bad("No counter is assigned to you yet. Ask your administrator."));
    }

    private Optional<QueueToken> current(Counter c) {
        return tokens.findByCounterIdAndStatusIn(c.getId(), AT_COUNTER).stream().findFirst();
    }

    private List<QueueToken> candidates(Counter c) {
        if (c.getDepartment() != null) return waitingSorted(c.getDepartment().getId());
        return tokens.findByBranchIdAndStatusIn(c.getBranch().getId(), List.of(TokenStatus.WAITING))
                .stream().sorted(ORDER).toList();
    }

    public QueueToken callNext(Long staffId) {
        return locked(() -> {
            Counter c = counterOf(staffId);
            if (!c.isActive()) throw ApiException.conflict("Your counter is deactivated");
            if (current(c).isPresent()) throw ApiException.conflict("Finish, hold or skip the current token first");
            QueueToken t = candidates(c).stream().findFirst().orElseThrow(() -> ApiException.conflict("No customers are waiting"));
            return doCall(t, c);
        });
    }

    private QueueToken doCall(QueueToken t, Counter c) {
        t.setStatus(TokenStatus.CALLED); t.setCounter(c); t.setCalledAt(Instant.now()); t.setStartedAt(null);
        if (t.getFirstCalledAt() == null) t.setFirstCalledAt(t.getCalledAt());
        tokens.save(t);
        notifications.notify(t.getCustomer(), "CALLED", "🔔 Your token " + t.getCode() + " is being called. Please proceed to Counter " + c.getNumber() + ".", t.getId());
        afterChange(t, "CALLED");
        return t;
    }

    private QueueToken ownedByCounter(Long tokenId, Long staffId, TokenStatus... allowed) {
        Counter c = counterOf(staffId);
        QueueToken t = tokens.findById(tokenId).orElseThrow(() -> ApiException.notFound("Token"));
        if (t.getCounter() == null || !t.getCounter().getId().equals(c.getId())) throw ApiException.forbidden("This token is not at your counter");
        if (!Set.of(allowed).contains(t.getStatus())) throw ApiException.conflict("Token is " + t.getStatus() + ", action not possible");
        return t;
    }

    public QueueToken start(Long tokenId, Long staffId) {
        return locked(() -> {
            QueueToken t = ownedByCounter(tokenId, staffId, TokenStatus.CALLED);
            t.setStatus(TokenStatus.SERVING); t.setStartedAt(Instant.now());
            tokens.save(t); afterChange(t, "SERVING");
            return t;
        });
    }

    public QueueToken complete(Long tokenId, Long staffId) {
        return locked(() -> {
            QueueToken t = ownedByCounter(tokenId, staffId, TokenStatus.CALLED, TokenStatus.SERVING);
            if (t.getStartedAt() == null) t.setStartedAt(t.getCalledAt());
            t.setStatus(TokenStatus.COMPLETED); t.setCompletedAt(Instant.now());
            tokens.save(t);
            notifications.notify(t.getCustomer(), "COMPLETED", "✅ Service completed for token " + t.getCode() + ". Thank you! Please rate your experience.", t.getId());
            afterChange(t, "COMPLETED");
            return t;
        });
    }

    public QueueToken skip(Long tokenId, Long staffId) {
        return locked(() -> {
            QueueToken t = ownedByCounter(tokenId, staffId, TokenStatus.CALLED);
            t.setStatus(TokenStatus.SKIPPED); t.setCounter(null);
            tokens.save(t);
            notifications.notify(t.getCustomer(), "SKIPPED", "⚠️ You missed your turn for token " + t.getCode() + ". Please contact the counter staff to be re-queued.", t.getId());
            afterChange(t, "SKIPPED");
            return t;
        });
    }

    public QueueToken hold(Long tokenId, Long staffId) {
        return locked(() -> {
            QueueToken t = ownedByCounter(tokenId, staffId, TokenStatus.CALLED, TokenStatus.SERVING);
            t.setStatus(TokenStatus.HELD); t.setCounter(null);
            tokens.save(t);
            notifications.notify(t.getCustomer(), "HELD", "⏸ Token " + t.getCode() + " is on hold. Staff will recall you shortly.", t.getId());
            afterChange(t, "HELD");
            return t;
        });
    }

    /** Re-announces a called token, or puts a held/skipped token back into the queue. */
    public QueueToken recall(Long tokenId, Long staffId) {
        return locked(() -> {
            Counter c = counterOf(staffId);
            QueueToken t = tokens.findById(tokenId).orElseThrow(() -> ApiException.notFound("Token"));
            if (!t.getOrganization().getId().equals(c.getOrganization().getId())) throw ApiException.forbidden("Other organization");
            switch (t.getStatus()) {
                case CALLED, SERVING -> {
                    if (t.getCounter() == null || !t.getCounter().getId().equals(c.getId())) throw ApiException.forbidden("This token is not at your counter");
                    notifications.notify(t.getCustomer(), "CALLED", "🔔 Reminder: token " + t.getCode() + " - please proceed to Counter " + c.getNumber() + " now.", t.getId());
                }
                case HELD, SKIPPED -> {
                    // a held customer keeps their place; a skipped (no-show) customer goes to the back
                    if (t.getStatus() == TokenStatus.SKIPPED) t.setQueuedAt(Instant.now());
                    t.setStatus(TokenStatus.WAITING); t.setCounter(null); t.setApproachingNotified(false);
                    tokens.save(t);
                    notifications.notify(t.getCustomer(), "RECALLED", "↩️ Token " + t.getCode() + " is back in the queue.", t.getId());
                    afterChange(t, "RECALLED");
                }
                default -> throw ApiException.conflict("Token is " + t.getStatus() + ", cannot recall");
            }
            return t;
        });
    }

    public QueueToken transfer(Long tokenId, Long staffId, Long toServiceId) {
        return locked(() -> {
            QueueToken t = ownedByCounter(tokenId, staffId, TokenStatus.CALLED, TokenStatus.SERVING);
            ServiceType to = services.findById(toServiceId).orElseThrow(() -> ApiException.notFound("Service"));
            if (!to.getDepartment().getOrganization().getId().equals(t.getOrganization().getId())) throw ApiException.forbidden("Other organization");
        if (!to.getDepartment().getBranch().getId().equals(t.getBranch().getId())) throw ApiException.conflict("Tokens can only be transferred within the same branch");
            Long oldDept = t.getDepartment().getId();
            String from = t.getService().getName();
            t.setService(to); t.setDepartment(to.getDepartment()); t.setStatus(TokenStatus.WAITING);
            t.setCounter(null); t.setStartedAt(null); t.setCalledAt(null); t.setQueuedAt(Instant.now()); t.setApproachingNotified(false);
            t.setNote("Transferred from " + from);
            tokens.save(t);
            notifications.notify(t.getCustomer(), "TRANSFERRED", "🔁 Token " + t.getCode() + " was transferred to " + to.getName() + " (" + to.getDepartment().getName() + "). Please wait for your turn.", t.getId());
            afterChange(t, "TRANSFERRED");
            events.queueChanged(t.getOrganization().getId(), oldDept, "TRANSFERRED");
            return t;
        });
    }

    /** Puts the customer of a staff member who lost access back in the queue, at their old place. */
    public void releaseTokensOf(Long staffId) {
        locked(() -> {
            counters.findByStaffId(staffId).flatMap(this::current).ifPresent(t -> {
                t.setStatus(TokenStatus.WAITING); t.setCounter(null); t.setStartedAt(null);
                tokens.save(t);
                notifications.notify(t.getCustomer(), "RECALLED", "↩️ Counter closed. Token " + t.getCode() + " keeps its place and will be called again soon.", t.getId());
                afterChange(t, "RELEASED");
            });
            return null;
        });
    }

    /** Closes tokens left over from previous days, so they neither sit in today's queue nor block their owner. */
    public int expireOldTokens() {
        return locked(() -> {
            List<QueueToken> old = tokens.findByStatusInAndCreatedAtBefore(List.of(TokenStatus.WAITING, TokenStatus.CALLED,
                    TokenStatus.SERVING, TokenStatus.HELD, TokenStatus.SKIPPED), startOfToday());
            for (QueueToken t : old) {
                t.setStatus(TokenStatus.CANCELLED); t.setCompletedAt(Instant.now()); t.setNote("Expired at end of day");
                tokens.save(t);
                notifications.notify(t.getCustomer(), "CANCELLED", "Token " + t.getCode() + " at " + t.getOrganization().getName() + " expired at the end of the day.", t.getId());
            }
            old.stream().map(t -> t.getOrganization().getId()).distinct().forEach(o -> events.queueChanged(o, null, "EXPIRED"));
            return old.size();
        });
    }

    private void afterChange(QueueToken t, String reason) {
        refreshApproaching(t.getDepartment().getId());
        events.queueChanged(t.getOrganization().getId(), t.getDepartment().getId(), reason);
    }

    /** Pings customers whose turn is near (people ahead <= organisation threshold). */
    public void refreshApproaching(Long departmentId) {
        List<QueueToken> w = waitingSorted(departmentId);
        for (int i = 0; i < w.size(); i++) {
            QueueToken t = w.get(i);
            int threshold = t.getOrganization().getApproachingThreshold();
            if (i < threshold && !t.isApproachingNotified()) {
                t.setApproachingNotified(true); tokens.save(t);
                String msg = i == 0 ? "🔔 Your token " + t.getCode() + " is next! Please be ready."
                        : "🔔 Your token " + t.getCode() + " is approaching - " + i + " ahead of you. Please head to the counter area.";
                notifications.notify(t.getCustomer(), "APPROACHING", msg, t.getId());
            }
        }
    }

    /** Called by the scheduler: warns customers whose real wait exceeded the promise by 15+ minutes. */
    public void checkDelays() {
        locked(() -> {
            Instant now = Instant.now();
            for (QueueToken t : tokens.findByStatusIn(List.of(TokenStatus.WAITING))) {
                if (t.isDelayedNotified() || t.getCustomer() == null) continue;
                long waited = Duration.between(t.getCreatedAt(), now).toMinutes();
                if (waited >= t.getEstimatedWaitAtJoin() + 15) {
                    List<QueueToken> w = waitingSorted(t.getDepartment().getId());
                    int pos = Math.max(0, indexOf(w, t.getId()));
                    Estimate e = prediction.estimate(t.getService(), pos);
                    t.setDelayedNotified(true); tokens.save(t);
                    notifications.notify(t.getCustomer(), "DELAYED", "⏳ The queue is running slower than expected. Token " + t.getCode()
                            + " - about " + e.minutes() + " more minutes. Thanks for your patience.", t.getId());
                }
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ read models
    public Map<Long, Integer> positions(Long departmentId) {
        Map<Long, Integer> m = new HashMap<>();
        List<QueueToken> w = waitingSorted(departmentId);
        for (int i = 0; i < w.size(); i++) m.put(w.get(i).getId(), i);   // value = people ahead
        return m;
    }

    public TokenView view(QueueToken t) {
        int ahead = 0; Integer position = null; Estimate e = null;
        if (t.getStatus() == TokenStatus.WAITING) {
            List<QueueToken> w = waitingSorted(t.getDepartment().getId());
            ahead = Math.max(0, indexOf(w, t.getId())); position = ahead + 1;
            e = prediction.estimate(t.getService(), ahead);
        } else if (t.getStatus() == TokenStatus.HELD || t.getStatus() == TokenStatus.SKIPPED) {
            e = prediction.estimate(t.getService(), waitingSorted(t.getDepartment().getId()).size());
        }
        String serving = tokens.findByOrganizationIdAndStatusIn(t.getOrganization().getId(), AT_COUNTER).stream()
                .filter(x -> x.getDepartment().getId().equals(t.getDepartment().getId()) && !x.getId().equals(t.getId()))
                .max(Comparator.comparing(QueueToken::getCalledAt)).map(QueueToken::getCode).orElse(null);
        if (t.getStatus() == TokenStatus.CALLED || t.getStatus() == TokenStatus.SERVING) serving = t.getCode();
        return new TokenView(t.getId(), t.getCode(), t.getStatus().name(), t.getType().name(), t.getOrganization().getId(),
                t.getOrganization().getName(), t.getBranch() == null ? null : t.getBranch().getName(), t.getDepartment().getName(), t.getService().getName(), position, ahead,
                e == null ? 0 : e.minutes(), e == null ? null : e.source(), e == null ? prediction.activeCounters(t.getDepartment()) : e.activeCounters(),
                t.getCounter() == null ? null : t.getCounter().getNumber(), serving, t.getCreatedAt(), t.getCalledAt(),
                t.getCompletedAt(), feedback.existsByTokenId(t.getId()));
    }

    public StaffTokenView staffView(QueueToken t) {
        Instant end = t.waitEndedAt() != null && t.getStatus() != TokenStatus.WAITING ? t.waitEndedAt() : Instant.now();
        return new StaffTokenView(t.getId(), t.getCode(), t.getService().getName(),
                t.displayName(), t.getStatus().name(), t.getType().name(),
                t.isPriority(), Math.max(0, Duration.between(t.getCreatedAt(), end).toMinutes()), t.getCreatedAt(),
                t.getCounter() == null ? null : t.getCounter().getNumber(), t.getNote());
    }

    public Map<String, Object> staffState(Long staffId) {
        Counter c = counterOf(staffId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("counter", Map.of("id", c.getId(), "number", c.getNumber(), "name", c.getName() == null ? "" : c.getName(),
                "active", c.isActive(), "department", c.getDepartment() == null ? "All departments" : c.getDepartment().getName()));
        m.put("organization", c.getOrganization().getName());
        m.put("branch", c.getBranch().getName());
        m.put("current", current(c).map(this::staffView).orElse(null));
        List<QueueToken> cand = candidates(c);
        m.put("next", cand.isEmpty() ? null : staffView(cand.get(0)));
        m.put("waitingCount", cand.size());
        m.put("waiting", cand.stream().limit(50).map(this::staffView).toList());
        Instant today = startOfToday();
        List<QueueToken> mine = tokens.findByCounterIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(c.getId(), today);
        m.put("held", tokens.findByBranchIdAndStatusIn(c.getBranch().getId(), List.of(TokenStatus.HELD, TokenStatus.SKIPPED))
                .stream().filter(t -> c.getDepartment() == null || t.getDepartment().getId().equals(c.getDepartment().getId()))
                .sorted(Comparator.comparing(QueueToken::getCreatedAt)).map(this::staffView).toList());
        List<QueueToken> done = mine.stream().filter(t -> t.getStatus() == TokenStatus.COMPLETED).toList();
        double avg = done.stream().filter(t -> t.getStartedAt() != null && t.getCompletedAt() != null)
                .mapToDouble(t -> Duration.between(t.getStartedAt(), t.getCompletedAt()).toSeconds() / 60.0).average().orElse(0);
        m.put("stats", Map.of("servedToday", done.size(), "avgServiceMinutes", Math.round(avg * 10) / 10.0));
        m.put("history", mine.stream().filter(t -> !t.getStatus().isOpen()).limit(30).map(this::staffView).toList());
        m.put("services", services.findByDepartmentOrganizationIdOrderByName(c.getOrganization().getId()).stream()
                .filter(ServiceType::isActive).filter(s -> s.getDepartment().getBranch().getId().equals(c.getBranch().getId())).map(s -> Map.of("id", s.getId(), "name", s.getName(), "department", s.getDepartment().getName())).toList());
        return m;
    }
}

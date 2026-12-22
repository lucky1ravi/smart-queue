package com.smartqueue;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"app.seed-demo=false", "app.ml.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:flowtest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class QueueFlowTest {
    @Autowired AuthService auth; @Autowired QueueService queue; @Autowired PredictionService prediction;
    @Autowired UserRepository users; @Autowired DepartmentRepository depts; @Autowired ServiceTypeRepository services;
    @Autowired CounterRepository counters; @Autowired TokenRepository tokens; @Autowired NotificationRepository notifs;
    @Autowired AnalyticsService analytics; @Autowired FeedbackService feedback;
    @Autowired BranchRepository branches; @Autowired CatalogService catalog;

    static int seq = 0;
    Organization org; Branch branch; Department dept; ServiceType svc; Counter c1, c2; AppUser staff1, staff2;

    @BeforeEach void setUp() {
        int n = ++seq;
        var s = auth.registerOrganization("Test Org " + n, "Bank", "addr", "1", "Admin", "admin" + n + "@t.com", "secret1");
        org = users.findByEmailIgnoreCase("admin" + n + "@t.com").orElseThrow().getOrganization();
        branch = branches.findByOrganizationIdOrderByName(org.getId()).get(0);
        dept = new Department(); dept.setOrganization(org); dept.setBranch(branch); dept.setName("Cash"); dept = depts.save(dept);
        svc = new ServiceType(); svc.setDepartment(dept); svc.setName("Deposit"); svc.setPrefix("D"); svc.setDefaultServiceMinutes(6); svc = services.save(svc);
        staff1 = auth.newUser("S1", "s1-" + n + "@t.com", null, "secret1", Role.STAFF, org);
        staff2 = auth.newUser("S2", "s2-" + n + "@t.com", null, "secret1", Role.STAFF, org);
        c1 = counter(1, staff1); c2 = counter(2, staff2);
    }
    Counter counter(int no, AppUser staff) { return counter(branch, dept, no, staff); }
    Counter counter(Branch br, Department d, int no, AppUser staff) { Counter c = new Counter(); c.setOrganization(org); c.setBranch(br); c.setNumber(no); c.setDepartment(d); c.setStaff(staff); return counters.save(c); }
    AppUser customer(int i) { return auth.newUser("Cust " + i, "c" + i + "-" + seq + "@t.com", null, "secret1", Role.CUSTOMER, null); }
    QueueToken take(AppUser u) { return queue.issueToken(u.getId(), svc.getId(), TokenType.WALK_IN, false, null); }

    @Test void tokensAreNumberedAndServedFifo() {
        QueueToken a = take(customer(1)), b = take(customer(2)), c = take(customer(3));
        assertEquals(List.of("D-1", "D-2", "D-3"), List.of(a.getCode(), b.getCode(), c.getCode()));
        assertEquals(2, queue.view(c).peopleAhead());
        assertEquals(3, queue.view(c).position());
        assertEquals("D-1", queue.callNext(staff1.getId()).getCode());
        assertEquals("D-2", queue.callNext(staff2.getId()).getCode());
        assertEquals(0, queue.view(c).peopleAhead());
    }

    @Test void oneActiveTokenPerCustomer() {
        AppUser u = customer(1); take(u);
        assertEquals(409, assertThrows(ApiException.class, () -> take(u)).status().value());
    }

    @Test void appointmentCheckInsJumpTheWalkInQueue() {
        take(customer(1)); take(customer(2));
        QueueToken vip = queue.issueToken(customer(3).getId(), svc.getId(), TokenType.APPOINTMENT, true, null);
        assertEquals(0, queue.view(vip).peopleAhead());
        assertEquals(vip.getCode(), queue.callNext(staff1.getId()).getCode());
    }

    @Test void staffActionsHoldSkipRecallComplete() {
        QueueToken a = take(customer(1)), b = take(customer(2));
        queue.callNext(staff1.getId());
        assertThrows(ApiException.class, () -> queue.callNext(staff1.getId()), "must finish current token first");
        queue.hold(a.getId(), staff1.getId());
        assertEquals(TokenStatus.HELD, tokens.findById(a.getId()).orElseThrow().getStatus());
        assertEquals(b.getCode(), queue.callNext(staff1.getId()).getCode());
        queue.skip(b.getId(), staff1.getId());
        queue.recall(a.getId(), staff1.getId());                    // held token comes back
        assertEquals(TokenStatus.WAITING, tokens.findById(a.getId()).orElseThrow().getStatus());
        queue.callNext(staff1.getId()); queue.start(a.getId(), staff1.getId()); queue.complete(a.getId(), staff1.getId());
        assertEquals(TokenStatus.COMPLETED, tokens.findById(a.getId()).orElseThrow().getStatus());
        assertThrows(ApiException.class, () -> queue.complete(a.getId(), staff2.getId()), "another counter cannot touch it");
    }

    @Test void cancelByOwnerOnlyAndFreesPlace() {
        AppUser u1 = customer(1), u2 = customer(2); QueueToken a = take(u1), b = take(u2);
        var other = new com.smartqueue.security.AuthUser(u2.getId(), u2.getEmail(), Role.CUSTOMER, null);
        assertThrows(ApiException.class, () -> queue.cancel(a.getId(), other));
        queue.cancel(a.getId(), new com.smartqueue.security.AuthUser(u1.getId(), u1.getEmail(), Role.CUSTOMER, null));
        assertEquals(0, queue.view(b).peopleAhead());
    }

    @Test void formulaFallbackWhenMlIsOff() {
        var e = prediction.estimate(svc, 6);          // 6 ahead * 6 min / 2 counters
        assertEquals("FORMULA", e.source()); assertEquals(18, e.minutes()); assertEquals(2, e.activeCounters());
        assertEquals(0, prediction.estimate(svc, 0).minutes());
        c2.setActive(false); counters.save(c2);
        assertEquals(36, prediction.estimate(svc, 6).minutes());      // one counter left -> twice as slow
    }

    @Test void approachingAndCalledNotificationsAreSent() {
        List<AppUser> cs = IntStream.rangeClosed(1, 6).mapToObj(this::customer).toList();
        List<QueueToken> ts = cs.stream().map(this::take).toList();
        AppUser last = cs.get(5);
        assertTrue(notifs.findTop50ByUserIdOrderByCreatedAtDesc(last.getId()).stream().noneMatch(n -> n.getType().equals("APPROACHING")));
        queue.callNext(staff1.getId()); queue.complete(ts.get(0).getId(), staff1.getId());   // 5 left -> D-6 has 4 ahead
        queue.callNext(staff1.getId()); queue.complete(ts.get(1).getId(), staff1.getId());   // 3 ahead -> within threshold(3)? ahead<3 triggers at 2
        queue.callNext(staff1.getId()); queue.complete(ts.get(2).getId(), staff1.getId());
        assertTrue(notifs.findTop50ByUserIdOrderByCreatedAtDesc(last.getId()).stream().anyMatch(n -> n.getType().equals("APPROACHING")));
        assertTrue(notifs.findTop50ByUserIdOrderByCreatedAtDesc(cs.get(0).getId()).stream().anyMatch(n -> n.getType().equals("COMPLETED")));
    }

    @Test void feedbackOnlyAfterCompletionAndOnlyOnce() {
        AppUser u = customer(1); QueueToken t = take(u);
        assertThrows(ApiException.class, () -> feedback.submit(u.getId(), t.getId(), 5, 5, 5, "x"));
        queue.callNext(staff1.getId()); queue.complete(t.getId(), staff1.getId());
        feedback.submit(u.getId(), t.getId(), 5, 4, 5, "great");
        assertThrows(ApiException.class, () -> feedback.submit(u.getId(), t.getId(), 5, 4, 5, "again"));
        assertEquals(1, analytics.feedbackSummary(org.getId()).get("count"));
    }

    @Test void analyticsAndRecommendationSuggestOpeningACounter() {
        c2.setActive(false); counters.save(c2);
        for (int i = 1; i <= 10; i++) take(customer(i));                 // 10 waiting, 1 open counter -> 10 per counter >= 8
        var reco = analytics.recommendations(org.getId(), null);
        assertEquals(1, reco.size());
        assertTrue(reco.get(0).get("recommendation").toString().contains("Open Counter 2"));
        assertEquals(10, analytics.summary(org.getId(), null).get("currentlyWaiting"));
        assertNotNull(analytics.charts(org.getId(), null, 7));
    }

    @Test void onlyCountersThatCanOpenRightAwayAreOfferedForOpening() {
        c2.setStaff(null); c2 = counters.save(c2);                       // switched on, but nobody works there
        for (int i = 1; i <= 10; i++) take(customer(i));
        var r = analytics.recommendations(org.getId(), null).get(0);
        assertNull(r.get("counterId")); assertEquals("Assign an active staff member to Counter 2.", r.get("recommendation"));

        staff2.setActive(false); users.save(staff2); c2.setStaff(staff2); c2.setActive(false); c2 = counters.save(c2);
        r = analytics.recommendations(org.getId(), null).get(0);
        assertNull(r.get("counterId")); assertEquals("Assign an active staff member to Counter 2 and open it.", r.get("recommendation"));

        Counter c3 = counter(3, auth.newUser("S3", "s3-" + org.getId() + "@t.com", null, "secret1", Role.STAFF, org));
        c3.setActive(false); c3 = counters.save(c3);                     // ready to open: preferred over counter 2
        r = analytics.recommendations(org.getId(), null).get(0);
        assertEquals(c3.getId(), r.get("counterId")); assertEquals("Open Counter 3.", r.get("recommendation"));
    }

    @Test void twoCountersNeverCallTheSameToken() throws Exception {
        for (int i = 1; i <= 30; i++) { AppUser u = customer(i); take(u); }
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<List<String>> job1 = () -> drain(staff1), job2 = () -> drain(staff2);
        List<String> all = new ArrayList<>();
        for (Future<List<String>> f : pool.invokeAll(List.of(job1, job2))) all.addAll(f.get());
        pool.shutdown();
        assertEquals(30, all.size()); assertEquals(30, new HashSet<>(all).size(), "duplicate token was called twice");
    }

    // ------------------------------------------------------------ multi-branch
    Branch otherBranch() {
        Branch b = new Branch(); b.setOrganization(org); b.setName("Second"); b.setLatitude(19.0); b.setLongitude(73.0); return branches.save(b);
    }

    @Test void branchQueuesAreIndependent() {
        Branch b2 = otherBranch();
        Department d2 = new Department(); d2.setOrganization(org); d2.setBranch(b2); d2.setName("Cash"); d2 = depts.save(d2);
        ServiceType s2 = new ServiceType(); s2.setDepartment(d2); s2.setName("Deposit"); s2.setPrefix("D"); s2.setDefaultServiceMinutes(6); s2 = services.save(s2);
        AppUser staffB = auth.newUser("SB", "sb-" + seq + "@t.com", null, "secret1", Role.STAFF, org);
        counter(b2, d2, 1, staffB);                         // same counter number as branch 1's counter: allowed
        QueueToken a1 = take(customer(1));
        ServiceType second = s2;
        QueueToken b1 = queue.issueToken(customer(2).getId(), second.getId(), TokenType.WALK_IN, false, null);
        assertEquals("D-1", a1.getCode()); assertEquals("D-1", b1.getCode(), "numbering is per service, services are per branch");
        assertEquals(0, queue.view(b1).peopleAhead());      // not behind branch 1's customer
        assertEquals(branch.getId(), a1.getBranch().getId()); assertEquals(b2.getId(), b1.getBranch().getId());
        assertEquals(b1.getId(), queue.callNext(staffB.getId()).getId(), "branch-2 counter serves branch-2 tokens only");
        assertEquals(a1.getId(), queue.callNext(staff1.getId()).getId());
        assertEquals(1, ((Number) analytics.summary(org.getId(), b2.getId()).get("customersToday")).intValue());
        assertEquals(2, ((Number) analytics.summary(org.getId(), null).get("customersToday")).intValue());
    }

    @Test void estimateOnlyCountsCountersOfTheSameBranch() {
        Branch b2 = otherBranch();
        Department d2 = new Department(); d2.setOrganization(org); d2.setBranch(b2); d2.setName("Cash"); d2 = depts.save(d2);
        ServiceType s2 = new ServiceType(); s2.setDepartment(d2); s2.setName("Deposit"); s2.setPrefix("D"); s2.setDefaultServiceMinutes(6); s2 = services.save(s2);
        assertEquals(0, prediction.activeCounters(d2));      // the two counters of branch 1 do not help branch 2
        assertEquals(2, prediction.activeCounters(dept));
        assertEquals(36, prediction.estimate(s2, 6).minutes());   // no counter -> treated as 1
    }

    @Test void transferAcrossBranchesIsRefused() {
        Branch b2 = otherBranch();
        Department d2 = new Department(); d2.setOrganization(org); d2.setBranch(b2); d2.setName("X"); d2 = depts.save(d2);
        ServiceType s2 = new ServiceType(); s2.setDepartment(d2); s2.setName("Other"); s2.setPrefix("O"); s2 = services.save(s2);
        QueueToken t = take(customer(1)); queue.callNext(staff1.getId());
        ServiceType target = s2;
        assertEquals(409, assertThrows(ApiException.class, () -> queue.transfer(t.getId(), staff1.getId(), target.getId())).status().value());
    }

    @Test void branchesAreSortedByDistanceWhenLocationIsShared() {
        branch.setLatitude(12.97); branch.setLongitude(77.59); branches.save(branch);     // Bengaluru
        Branch far = otherBranch();                                                          // (19, 73) = Mumbai area
        var res = catalog.branchesOf(org.getId(), 19.07, 72.88);
        @SuppressWarnings("unchecked") var list = (List<java.util.Map<String, Object>>) res.get("branchList");
        assertEquals("Second", list.get(0).get("name"));                 // Mumbai user -> Mumbai branch first
        assertTrue((Double) list.get(0).get("distanceKm") < 20 && (Double) list.get(1).get("distanceKm") > 800);
        assertEquals(far.getId(), ((Number) list.get(0).get("id")).longValue());
        assertEquals(0.0, CatalogService.distanceKm(10, 10, 10, 10), 1e-9);
    }

    // ------------------------------------------------------------ waiting time of the person who is next
    void serving(AppUser staff, QueueToken t, double minutesAgo) {
        queue.start(t.getId(), staff.getId());
        QueueToken x = tokens.findById(t.getId()).orElseThrow();
        x.setStartedAt(java.time.Instant.now().minusSeconds(Math.round(minutesAgo * 60))); tokens.save(x);
    }

    @Test void estimateIncludesCustomersAlreadyBeingServed() {
        assertEquals(0, prediction.estimate(svc, 0).minutes());
        assertNull(prediction.estimate(svc, 0).source(), "a free counter is not a prediction");
        take(customer(1)); serving(staff1, queue.callNext(staff1.getId()), 1);
        assertEquals(0, prediction.estimate(svc, 0).minutes(), "counter 2 is still free");
        take(customer(2)); serving(staff2, queue.callNext(staff2.getId()), 4);
        var next = prediction.estimate(svc, 0);                       // 6 min average: 5 and 2 minutes left
        assertEquals("FORMULA", next.source());
        assertEquals(2, next.minutes(), "the first counter to finish takes the next customer");
        assertEquals(5, prediction.estimate(svc, 1).minutes());
        assertEquals(8, prediction.estimate(svc, 2).minutes(), "counter 2 again: 2 + 6");
    }

    @Test void overrunningServiceNeverMeansZeroWait() {
        c2.setActive(false); counters.save(c2);
        take(customer(1)); serving(staff1, queue.callNext(staff1.getId()), 60);
        assertEquals(2, prediction.estimate(svc, 0).minutes());       // 20% of 6 minutes, rounded up
    }

    // ------------------------------------------------------------ closed / deactivated branches
    @Test void customersCanOnlyJoinDuringOpeningHours() {
        var now = java.time.LocalTime.now(prediction.zone());
        branch.setOpenTime(java.time.LocalTime.MIN); branch.setCloseTime(java.time.LocalTime.of(23, 59)); branches.save(branch);
        assertEquals("D-1", queue.takeToken(customer(1).getId(), svc.getId()).getCode());
        boolean morning = now.getHour() < 12;                          // a window that does not contain "now"
        branch.setOpenTime(java.time.LocalTime.of(morning ? 13 : 1, 0)); branch.setCloseTime(java.time.LocalTime.of(morning ? 14 : 2, 0)); branches.save(branch);
        AppUser late = customer(2);
        var e = assertThrows(ApiException.class, () -> queue.takeToken(late.getId(), svc.getId()));
        assertEquals(409, e.status().value()); assertTrue(e.getMessage().contains("closed"));
        assertEquals("D-2", queue.addWalkIn(staff1.getId(), svc.getId(), null).getCode(), "staff may still let somebody in");
    }

    @Test void deactivatedBranchAcceptsNobody() {
        branch.setActive(false); branches.save(branch);
        AppUser u = customer(1);
        assertThrows(ApiException.class, () -> take(u));
        assertThrows(ApiException.class, () -> queue.takeToken(u.getId(), svc.getId()));
        assertThrows(ApiException.class, () -> queue.addWalkIn(staff1.getId(), svc.getId(), "X"));
    }

    // ------------------------------------------------------------ walk-ins without an account
    @Test void walkInGoesThroughTheWholeFlowWithoutAnAccount() {
        take(customer(1));
        QueueToken w = queue.addWalkIn(staff1.getId(), svc.getId(), "  Mrs. Rao ");
        QueueToken anonymous = queue.addWalkIn(staff1.getId(), svc.getId(), " ");
        assertEquals("D-2", w.getCode()); assertEquals(1, queue.view(w).peopleAhead());
        assertEquals("Mrs. Rao", queue.staffView(w).customerName()); assertEquals("Walk-in", queue.staffView(anonymous).customerName());
        QueueToken first = queue.callNext(staff1.getId()); queue.complete(first.getId(), staff1.getId());
        assertEquals(w.getId(), queue.callNext(staff1.getId()).getId());
        queue.hold(w.getId(), staff1.getId()); queue.recall(w.getId(), staff1.getId());
        queue.callNext(staff1.getId()); queue.skip(w.getId(), staff1.getId()); queue.recall(w.getId(), staff1.getId());
        queue.callNext(staff1.getId()); queue.transfer(anonymous.getId(), staff1.getId(), svc.getId());
        queue.callNext(staff1.getId()); queue.complete(w.getId(), staff1.getId());
        assertEquals(TokenStatus.COMPLETED, tokens.findById(w.getId()).orElseThrow().getStatus());
        assertEquals(3, ((Number) analytics.summary(org.getId(), null).get("customersToday")).intValue());
    }

    @Test void walkInOnlyAtTheStaffMembersOwnBranch() {
        Branch b2 = otherBranch();
        Department d2 = new Department(); d2.setOrganization(org); d2.setBranch(b2); d2.setName("X"); d2 = depts.save(d2);
        ServiceType s2 = new ServiceType(); s2.setDepartment(d2); s2.setName("Other"); s2.setPrefix("O"); s2 = services.save(s2);
        Long target = s2.getId();
        assertEquals(403, assertThrows(ApiException.class, () -> queue.addWalkIn(staff1.getId(), target, null)).status().value());
    }

    // ------------------------------------------------------------ measured wait, lost staff access
    @Test void measuredWaitEndsAtTheFirstCall() {
        QueueToken t = take(customer(1));
        queue.callNext(staff1.getId());
        QueueToken x = tokens.findById(t.getId()).orElseThrow();       // pretend: joined 30 min ago, called 20 min ago
        x.setCreatedAt(java.time.Instant.now().minusSeconds(1800)); x.setFirstCalledAt(java.time.Instant.now().minusSeconds(1200)); tokens.save(x);
        queue.hold(t.getId(), staff1.getId()); queue.recall(t.getId(), staff1.getId()); queue.callNext(staff1.getId());
        queue.transfer(t.getId(), staff1.getId(), svc.getId()); queue.callNext(staff1.getId()); queue.complete(t.getId(), staff1.getId());
        assertEquals(10, tokens.findById(t.getId()).orElseThrow().waitedMinutes(), "hold and transfer must not lengthen the wait");
        assertEquals(10.0, (double) analytics.summary(org.getId(), null).get("avgWaitMinutes"), 0.1);
    }

    @Test void deactivatedStaffCannotServeAndTheirCustomerIsRequeued() {
        QueueToken a = take(customer(1)); take(customer(2));
        queue.callNext(staff1.getId());
        staff1.setActive(false); users.save(staff1); queue.releaseTokensOf(staff1.getId());
        assertThrows(ApiException.class, () -> queue.callNext(staff1.getId()));
        assertEquals(1, prediction.activeCounters(dept), "a counter without an active account is closed");
        assertEquals(a.getId(), queue.callNext(staff2.getId()).getId(), "the customer kept their place");
    }

    List<String> drain(AppUser staff) {
        List<String> got = new ArrayList<>();
        while (true) {
            try { QueueToken t = queue.callNext(staff.getId()); got.add(t.getCode()); queue.complete(t.getId(), staff.getId()); }
            catch (ApiException e) { return got; }
        }
    }
}

package com.smartqueue;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** The time-driven behaviour (reminders, missed appointments, "queue delayed" alerts) that can't be clicked through in a demo. */
@SpringBootTest(properties = {"app.seed-demo=false", "app.ml.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:jobstest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class ScheduledJobsTest {
    @Autowired AuthService auth; @Autowired QueueService queue; @Autowired AppointmentService appointments;
    @Autowired UserRepository users; @Autowired DepartmentRepository depts; @Autowired ServiceTypeRepository services;
    @Autowired CounterRepository counters; @Autowired TokenRepository tokens; @Autowired NotificationRepository notifs;
    @Autowired BranchRepository branches; @Autowired AppointmentRepository appts;

    Organization org; Branch branch; ServiceType svc; AppUser staff, cust;

    @BeforeEach void setUp() {
        String n = String.valueOf(System.nanoTime());
        auth.registerOrganization("Jobs Org " + n, "Bank", "a", "1", "Admin", "a" + n + "@t.com", "secret1");
        org = users.findByEmailIgnoreCase("a" + n + "@t.com").orElseThrow().getOrganization();
        branch = branches.findByOrganizationIdOrderByName(org.getId()).get(0);
        Department d = new Department(); d.setOrganization(org); d.setBranch(branch); d.setName("Cash"); d = depts.save(d);
        svc = new ServiceType(); svc.setDepartment(d); svc.setName("Deposit"); svc.setPrefix("D"); svc.setDefaultServiceMinutes(5); svc = services.save(svc);
        staff = auth.newUser("S", "s" + n + "@t.com", null, "secret1", Role.STAFF, org);
        Counter c = new Counter(); c.setOrganization(org); c.setBranch(branch); c.setNumber(1); c.setDepartment(d); c.setStaff(staff); counters.save(c);
        cust = auth.newUser("Cu", "c" + n + "@t.com", null, "secret1", Role.CUSTOMER, null);
    }
    Appointment appt(LocalDateTime start) {
        Appointment a = new Appointment(); a.setOrganization(org); a.setBranch(branch); a.setService(svc); a.setCustomer(cust);
        a.setSlotStart(start); a.setStatus(AppointmentStatus.BOOKED); return appts.save(a);
    }
    long count(String type) { return notifs.findAll().stream().filter(x -> x.getUser().getId().equals(cust.getId()) && x.getType().equals(type)).count(); }

    @Test void reminderSentOnceForAppointmentsStartingWithin30Minutes() {
        LocalDateTime now = LocalDateTime.now();
        Appointment soon = appt(now.plusMinutes(20)), later = appt(now.plusHours(5));
        appointments.reminders(); appointments.reminders();             // second run must not duplicate
        assertTrue(appts.findById(soon.getId()).orElseThrow().isReminderSent());
        assertFalse(appts.findById(later.getId()).orElseThrow().isReminderSent());
        assertEquals(1, count("APPOINTMENT"), "exactly one reminder");
    }
    @Test void longPastBookedAppointmentsBecomeMissed() {
        Appointment old = appt(LocalDateTime.now().minusHours(3));
        appointments.reminders();
        assertEquals(AppointmentStatus.MISSED, appts.findById(old.getId()).orElseThrow().getStatus());
    }
    @Test void delayedAlertFiresOnceWhenWaitExceedsPromiseBy15Minutes() {
        QueueToken t = queue.issueToken(cust.getId(), svc.getId(), TokenType.WALK_IN, false, null);
        queue.checkDelays();
        assertEquals(0, count("DELAYED"), "not late yet");
        QueueToken x = tokens.findById(t.getId()).orElseThrow();
        x.setCreatedAt(Instant.now().minus(Duration.ofMinutes(x.getEstimatedWaitAtJoin() + 16))); tokens.save(x);
        queue.checkDelays(); queue.checkDelays();
        assertEquals(1, count("DELAYED"), "alerted exactly once");
    }
    @Test void yesterdaysTokensExpireAndNoLongerBlockTheCustomer() {
        QueueToken old = queue.issueToken(cust.getId(), svc.getId(), TokenType.WALK_IN, false, null);
        queue.callNext(staff.getId());                                // left at the counter: must not block it either
        assertEquals(0, queue.expireOldTokens(), "today's tokens stay");
        QueueToken x = tokens.findById(old.getId()).orElseThrow();
        x.setCreatedAt(Instant.now().minus(Duration.ofDays(1))); tokens.save(x);
        assertThrows(ApiException.class, () -> queue.issueToken(cust.getId(), svc.getId(), TokenType.WALK_IN, false, null));
        assertEquals(1, queue.expireOldTokens()); assertEquals(0, queue.expireOldTokens());
        assertEquals(TokenStatus.CANCELLED, tokens.findById(old.getId()).orElseThrow().getStatus());
        QueueToken fresh = queue.issueToken(cust.getId(), svc.getId(), TokenType.WALK_IN, false, null);
        assertEquals(fresh.getId(), queue.callNext(staff.getId()).getId());
    }
    @Test void delayedAlertSkipsTokensAlreadyBeingServed() {
        QueueToken t = queue.issueToken(cust.getId(), svc.getId(), TokenType.WALK_IN, false, null);
        queue.callNext(staff.getId());
        QueueToken x = tokens.findById(t.getId()).orElseThrow();
        x.setCreatedAt(Instant.now().minus(Duration.ofHours(2))); tokens.save(x);
        queue.checkDelays();
        assertEquals(0, count("DELAYED"));
    }
}

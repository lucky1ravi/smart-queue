package com.smartqueue.config;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.service.PredictionService;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;

/**
 * Creates two demo organisations plus 14 days of simulated queue history (so charts, peak hours and the ML model
 * have data from the first start). Runs only on an empty database and when app.seed-demo=true.
 *
 *   ABC Hospital (2 branches)  admin@abc.com / admin123    staff1..staff6@abc.com / staff123
 *   XYZ Bank (2 branches)
 *   XYZ Bank      admin@xyz.com / admin123    teller1@xyz.com / staff123
 *   Customer      demo@demo.com / demo123
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final double[] HOUR_WEIGHT = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0.7, 1.0, 1.35, 1.0, 0.7, 0.4, 0.35, 0.3};  // index = hour

    private final OrganizationRepository orgs; private final BranchRepository branches; private final UserRepository users; private final DepartmentRepository depts;
    private final ServiceTypeRepository services; private final CounterRepository counters; private final TokenRepository tokens;
    private final FeedbackRepository feedback; private final PasswordEncoder encoder; private final PredictionService prediction;
    private final TransactionTemplate tx; private final boolean seed;
    private final Random rnd = new Random(42);

    public DemoDataSeeder(OrganizationRepository orgs, BranchRepository branches, UserRepository users, DepartmentRepository depts, ServiceTypeRepository services,
                          CounterRepository counters, TokenRepository tokens, FeedbackRepository feedback, PasswordEncoder encoder,
                          PredictionService prediction, TransactionTemplate tx, @Value("${app.seed-demo:true}") boolean seed) {
        this.orgs = orgs; this.branches = branches; this.users = users; this.depts = depts; this.services = services; this.counters = counters;
        this.tokens = tokens; this.feedback = feedback; this.encoder = encoder; this.prediction = prediction; this.tx = tx; this.seed = seed;
    }

    @Override public void run(ApplicationArguments args) {
        if (!seed || orgs.count() > 0) return;
        tx.executeWithoutResult(st -> {
            List<AppUser> customers = new ArrayList<>();
            customers.add(user("Demo Customer", "demo@demo.com", "demo123", Role.CUSTOMER, null));
            String[] names = {"Aarav Sharma", "Priya Patel", "Rohan Mehta", "Sneha Iyer", "Karan Singh", "Ananya Rao", "Vikram Nair", "Meera Joshi", "Rahul Verma", "Divya Kapoor", "Arjun Reddy", "Neha Gupta"};
            for (int i = 0; i < names.length; i++) customers.add(user(names[i], "customer" + (i + 1) + "@demo.com", "demo123", Role.CUSTOMER, null));

            // ---------------- ABC Hospital
            Organization abc = org("ABC Hospital", "Hospital", "12 Health Avenue, Bengaluru", "080-5550-1000", "admin@abc.com");
            user("ABC Admin", "admin@abc.com", "admin123", Role.ADMIN, abc);
            AppUser[] s = new AppUser[6];
            for (int i = 1; i <= 5; i++) s[i] = user("Staff " + i + " (ABC)", "staff" + i + "@abc.com", "staff123", Role.STAFF, abc);
            Branch abcMain = branch(abc, "Main Campus", "12 Health Avenue, Bengaluru", 12.9716, 77.5946);
            Branch abcCity = branch(abc, "City Clinic", "45 Lakeview Road, Bengaluru", 12.9352, 77.6245);
            Department gen = dept(abcMain, "General Consultation", "Doctor consultations & follow-ups");
            Department lab = dept(abcMain, "Laboratory", "Blood tests and imaging");
            Department pha = dept(abcMain, "Pharmacy", "Medicine pick-up");
            ServiceType doc = svc(gen, "Doctor Consultation", "A", 8), fol = svc(gen, "Follow-up Visit", "F", 5);
            ServiceType blood = svc(lab, "Blood Test", "B", 4), xray = svc(lab, "X-Ray", "X", 7);
            ServiceType med = svc(pha, "Medicine Pickup", "P", 3);
            Counter c1 = counter(abcMain, 1, gen, s[1], true), c2 = counter(abcMain, 2, gen, s[2], true);
            counter(abcMain, 3, gen, s[3], false);                // spare counter -> used by the recommendation demo
            Counter c4 = counter(abcMain, 4, lab, s[4], true), c5 = counter(abcMain, 5, pha, s[5], true);
            // second branch
            AppUser s6 = user("Staff 6 (ABC City)", "staff6@abc.com", "staff123", Role.STAFF, abc);
            Department cityGen = dept(abcCity, "General Consultation", "Walk-in clinic");
            ServiceType cityDoc = svc(cityGen, "Doctor Consultation", "A", 9), cityFol = svc(cityGen, "Follow-up Visit", "F", 5);
            Counter cc1 = counter(abcCity, 1, cityGen, s6, true);
            counter(abcCity, 2, cityGen, null, false);

            // ---------------- XYZ Bank
            Organization xyz = org("XYZ Bank", "Bank", "88 Market Street, Mumbai", "022-5550-2000", "admin@xyz.com");
            user("XYZ Admin", "admin@xyz.com", "admin123", Role.ADMIN, xyz);
            AppUser t1 = user("Teller 1", "teller1@xyz.com", "staff123", Role.STAFF, xyz), t2 = user("Teller 2", "teller2@xyz.com", "staff123", Role.STAFF, xyz);
            Branch fort = branch(xyz, "Mumbai Fort", "88 Market Street, Mumbai", 18.9322, 72.8347);
            Branch bandra = branch(xyz, "Bandra", "21 Linking Road, Mumbai", 19.0596, 72.8295);
            AppUser t3 = user("Teller 3", "teller3@xyz.com", "staff123", Role.STAFF, xyz);
            Department cash = dept(fort, "Cash Services", "Deposits and withdrawals");
            Department loans = dept(fort, "Loans & Accounts", "Loan enquiries and new accounts");
            svc(cash, "Cash Deposit / Withdrawal", "C", 4); svc(loans, "Loan Enquiry", "L", 12); svc(loans, "Open New Account", "N", 15);
            counter(fort, 1, cash, t1, true); counter(fort, 2, loans, t2, true);
            Department bCash = dept(bandra, "Cash Services", "Deposits and withdrawals");
            svc(bCash, "Cash Deposit / Withdrawal", "C", 4);
            counter(bandra, 1, bCash, t3, true);

            log.info("Seeding simulated queue history (14 days)...");
            for (int back = 14; back >= 0; back--) {
                simulate(gen, List.of(doc, fol), new double[]{0.65, 0.35}, 15, List.of(c1, c2), back, customers);
                simulate(lab, List.of(blood, xray), new double[]{0.7, 0.3}, 8, List.of(c4), back, customers);
                simulate(pha, List.of(med), new double[]{1}, 9, List.of(c5), back, customers);
                simulate(cityGen, List.of(cityDoc, cityFol), new double[]{0.7, 0.3}, 7, List.of(cc1), back, customers);
            }
            log.info("Demo data ready.");
        });
    }

    /**
     * Discrete-event simulation of one department on one day: Poisson arrivals shaped by an hourly weight (busiest
     * at 11 AM), FIFO service on c counters, log-normal service times, ~6% cancellations.
     * For today only arrivals up to "now" exist: finished -> COMPLETED, in progress -> SERVING, rest -> WAITING.
     */
    private void simulate(Department d, List<ServiceType> svcs, double[] mix, double baseRate, List<Counter> cs, int daysBack, List<AppUser> customers) {
        ZoneId z = prediction.zone();
        LocalDate day = LocalDate.now(z).minusDays(daysBack);
        boolean today = daysBack == 0;
        Instant now = Instant.now();
        double dow = day.getDayOfWeek().getValue() >= 6 ? 0.55 : 1.0;
        int c = today ? cs.size() : cs.size() + (rnd.nextInt(4) == 0 ? 1 : 0);

        List<Instant> arrivals = new ArrayList<>();
        for (int h = 9; h <= 16; h++) {
            int n = poisson(baseRate * HOUR_WEIGHT[h] * dow * (0.85 + 0.3 * rnd.nextDouble()));
            for (int k = 0; k < n; k++) arrivals.add(day.atTime(h, 0).atZone(z).plusSeconds(rnd.nextInt(3600)).toInstant());
        }
        Collections.sort(arrivals);

        long[] free = new long[c];
        Arrays.fill(free, day.atTime(9, 0).atZone(z).toEpochSecond());
        List<double[]> jobs = new ArrayList<>();                 // {start, end, avg minutes, counter} of everyone called so far
        Map<Long, Integer> seq = new HashMap<>();
        List<QueueToken> batch = new ArrayList<>();
        List<Feedback> fbs = new ArrayList<>();

        for (Instant a : arrivals) {
            if (today && a.isAfter(now)) break;
            ServiceType sv = svcs.get(pick(mix));
            QueueToken t = new QueueToken();
            t.setOrganization(d.getOrganization()); t.setBranch(d.getBranch()); t.setDepartment(d); t.setService(sv);
            t.setCustomer(customers.get(rnd.nextInt(customers.size())));
            t.setSeq(seq.merge(sv.getId(), 1, Integer::sum)); t.setCode(sv.getPrefix() + "-" + t.getSeq());
            t.setCreatedAt(a); t.setQueuedAt(a); t.setApproachingNotified(true); t.setDelayedNotified(true);
            long aSec = a.getEpochSecond();
            int ahead = (int) jobs.stream().filter(j -> j[0] > aSec).count();
            double avg = sv.getDefaultServiceMinutes();
            t.setAheadAtJoin(ahead); t.setCountersAtJoin(c); t.setAvgServiceAtJoin(avg);
            double[] freeIn = new double[c];
            for (double[] j : jobs) if (j[0] <= aSec && j[1] > aSec) freeIn[(int) j[3]] = PredictionService.remaining(j[2], (aSec - j[0]) / 60.0);
            double base = PredictionService.baseWait(freeIn, ahead, avg);
            t.setEstimatedWaitAtJoin((int) Math.ceil(base)); t.setWorkAheadAtJoin(base * c / avg);

            if (rnd.nextInt(100) < 6) {                       // customer gave up
                t.setStatus(TokenStatus.CANCELLED); t.setCompletedAt(a.plusSeconds(120 + rnd.nextInt(900)));
                if (today && t.getCompletedAt().isAfter(now)) { t.setStatus(TokenStatus.WAITING); t.setCompletedAt(null); }
                batch.add(t); continue;
            }
            int idx = 0; for (int i = 1; i < c; i++) if (free[i] < free[idx]) idx = i;
            long start = Math.max(aSec, free[idx]);
            long svcSec = Math.max(40, Math.round(avg * 60 * Math.exp(rnd.nextGaussian() * 0.35 - 0.06)));
            long end = start + svcSec;
            free[idx] = end; jobs.add(new double[]{start, end, avg, idx});

            Counter counter = cs.get(idx % cs.size());
            if (!today || end <= now.getEpochSecond()) {
                t.setStatus(TokenStatus.COMPLETED); t.setCounter(counter);
                t.setCalledAt(Instant.ofEpochSecond(start)); t.setStartedAt(Instant.ofEpochSecond(start + 20)); t.setCompletedAt(Instant.ofEpochSecond(end));
                if (rnd.nextInt(100) < 35) fbs.add(feedbackFor(t, (start - aSec) / 60.0));
            } else if (start <= now.getEpochSecond()) {
                t.setStatus(TokenStatus.SERVING); t.setCounter(counter);
                t.setCalledAt(Instant.ofEpochSecond(start)); t.setStartedAt(Instant.ofEpochSecond(Math.min(start + 20, now.getEpochSecond())));
            } else t.setStatus(TokenStatus.WAITING);
            batch.add(t);
        }
        tokens.saveAll(batch);
        fbs.forEach(f -> { if (f.getToken().getId() != null) feedback.save(f); });
    }

    private static final String[] GOOD = {"Quick and smooth, thank you!", "Staff were very helpful.", "Loved the digital token - no standing in line.", "Great service."};
    private static final String[] BAD = {"Waited longer than the estimate.", "Counter was slow today.", "Too crowded around noon.", ""};

    private Feedback feedbackFor(QueueToken t, double waitMin) {
        int base = waitMin < 10 ? 5 : waitMin < 25 ? 4 : 3;
        Feedback f = new Feedback();
        f.setOrganization(t.getOrganization()); f.setToken(t); f.setCustomer(t.getCustomer()); f.setCreatedAt(t.getCompletedAt());
        f.setServiceQuality(clamp(base + rnd.nextInt(2) - (rnd.nextInt(5) == 0 ? 1 : 0)));
        f.setWaitingExperience(clamp(base - (waitMin > 20 ? 1 : 0) + rnd.nextInt(2) - 1 + (waitMin < 8 ? 1 : 0)));
        f.setStaffBehaviour(clamp(4 + rnd.nextInt(2)));
        f.setComment(base >= 4 ? GOOD[rnd.nextInt(GOOD.length)] : BAD[rnd.nextInt(BAD.length)]);
        return f;
    }
    private static int clamp(int v) { return Math.max(1, Math.min(5, v)); }
    private int pick(double[] w) { double r = rnd.nextDouble(), acc = 0; for (int i = 0; i < w.length; i++) { acc += w[i]; if (r < acc) return i; } return w.length - 1; }
    private int poisson(double lambda) { double L = Math.exp(-lambda), p = 1; int k = 0; do { k++; p *= rnd.nextDouble(); } while (p > L); return k - 1; }

    // ---------------------------------------------------------------- helpers
    private Organization org(String n, String type, String addr, String phone, String email) {
        Organization o = new Organization(); o.setName(n); o.setType(type); o.setAddress(addr); o.setPhone(phone); o.setContactEmail(email);
        return orgs.save(o);
    }
    private AppUser user(String name, String email, String pw, Role r, Organization o) {
        AppUser u = new AppUser(); u.setName(name); u.setEmail(email); u.setPasswordHash(encoder.encode(pw)); u.setRole(r); u.setOrganization(o);
        return users.save(u);
    }
    private Branch branch(Organization o, String name, String addr, double lat, double lng) {
        Branch b = new Branch(); b.setOrganization(o); b.setName(name); b.setAddress(addr); b.setPhone(o.getPhone()); b.setLatitude(lat); b.setLongitude(lng);
        return branches.save(b);
    }
    private Department dept(Branch br, String n, String desc) { Department d = new Department(); d.setOrganization(br.getOrganization()); d.setBranch(br); d.setName(n); d.setDescription(desc); return depts.save(d); }
    private ServiceType svc(Department d, String n, String prefix, int mins) {
        ServiceType s = new ServiceType(); s.setDepartment(d); s.setName(n); s.setPrefix(prefix); s.setDefaultServiceMinutes(mins);
        s.setSlotMinutes(mins >= 12 ? 30 : 15); s.setSlotCapacity(mins >= 12 ? 1 : 2); return services.save(s);
    }
    private Counter counter(Branch br, int n, Department d, AppUser staff, boolean active) {
        Counter c = new Counter(); c.setOrganization(br.getOrganization()); c.setBranch(br); c.setNumber(n); c.setName("Counter " + n); c.setDepartment(d); c.setStaff(staff); c.setActive(active);
        return counters.save(c);
    }
}

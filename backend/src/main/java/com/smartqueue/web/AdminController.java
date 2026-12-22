package com.smartqueue.web;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.security.AuthUser;
import com.smartqueue.service.*;
import com.smartqueue.web.Requests.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Everything the organization (admin) can manage. Every call is scoped to the admin's own organization. */
@RestController @RequestMapping("/api/admin") @Transactional
public class AdminController {
    private final OrganizationRepository orgs; private final BranchRepository branches; private final DepartmentRepository depts; private final ServiceTypeRepository services;
    private final CounterRepository counters; private final UserRepository users; private final TokenRepository tokens;
    private final AppointmentRepository appts; private final FeedbackRepository feedback;
    private final AuthService auth; private final QueueService queue; private final AppointmentService appointments;
    private final AnalyticsService analytics; private final PredictionService prediction; private final EventPublisher events;

    public AdminController(OrganizationRepository orgs, BranchRepository branches, DepartmentRepository depts, ServiceTypeRepository services,
                           CounterRepository counters, UserRepository users, TokenRepository tokens, AppointmentRepository appts,
                           FeedbackRepository feedback, AuthService auth, QueueService queue, AppointmentService appointments,
                           AnalyticsService analytics, PredictionService prediction, EventPublisher events) {
        this.orgs = orgs; this.branches = branches; this.depts = depts; this.services = services; this.counters = counters; this.users = users;
        this.tokens = tokens; this.appts = appts; this.feedback = feedback; this.auth = auth; this.queue = queue;
        this.appointments = appointments; this.analytics = analytics; this.prediction = prediction; this.events = events;
    }

    private Organization org(AuthUser u) { return orgs.findById(u.orgId()).orElseThrow(() -> ApiException.notFound("Organization")); }
    private Branch branch(AuthUser u, Long id) {
        Branch b = branches.findById(id).orElseThrow(() -> ApiException.notFound("Branch"));
        if (!b.getOrganization().getId().equals(u.orgId())) throw ApiException.forbidden("Not your branch");
        return b;
    }
    /** Branch given explicitly, or the only branch of the organization. */
    private Branch branchOrDefault(AuthUser u, Long id) {
        if (id != null) return branch(u, id);
        List<Branch> all = branches.findByOrganizationIdOrderByName(u.orgId());
        if (all.size() == 1) return all.get(0);
        throw ApiException.bad("Please choose a branch");
    }
    private Department dept(AuthUser u, Long id) {
        Department d = depts.findById(id).orElseThrow(() -> ApiException.notFound("Department"));
        if (!d.getOrganization().getId().equals(u.orgId())) throw ApiException.forbidden("Not your department");
        return d;
    }
    private ServiceType svc(AuthUser u, Long id) {
        ServiceType s = services.findById(id).orElseThrow(() -> ApiException.notFound("Service"));
        if (!s.getDepartment().getOrganization().getId().equals(u.orgId())) throw ApiException.forbidden("Not your service");
        return s;
    }
    private Counter ctr(AuthUser u, Long id) {
        Counter c = counters.findById(id).orElseThrow(() -> ApiException.notFound("Counter"));
        if (!c.getOrganization().getId().equals(u.orgId())) throw ApiException.forbidden("Not your counter");
        return c;
    }
    private AppUser staffMember(AuthUser u, Long id) {
        AppUser s = users.findById(id).orElseThrow(() -> ApiException.notFound("Staff member"));
        if (s.getRole() != Role.STAFF || s.getOrganization() == null || !s.getOrganization().getId().equals(u.orgId())) throw ApiException.forbidden("Not your staff member");
        return s;
    }

    // ------------------------------------------------------------ organization & queue rules
    @GetMapping("/organization") Map<String, Object> getOrg(@AuthenticationPrincipal AuthUser u) { return orgView(org(u)); }

    @PutMapping("/organization") Map<String, Object> updateOrg(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody OrgUpdate r) {
        Organization o = org(u);
        o.setName(r.name().trim()); o.setType(r.type()); o.setAddress(r.address()); o.setPhone(r.phone());
        if (r.openTime() != null && !r.openTime().isBlank()) o.setOpenTime(LocalTime.parse(r.openTime()));
        if (r.closeTime() != null && !r.closeTime().isBlank()) o.setCloseTime(LocalTime.parse(r.closeTime()));
        if (!o.getCloseTime().isAfter(o.getOpenTime())) throw ApiException.bad("Closing time must be after opening time");
        if (r.approachingThreshold() != null) o.setApproachingThreshold(r.approachingThreshold());
        if (r.maxQueueSize() != null) o.setMaxQueueSize(r.maxQueueSize());
        if (r.maxActiveTokensPerCustomer() != null) o.setMaxActiveTokensPerCustomer(r.maxActiveTokensPerCustomer());
        return orgView(orgs.save(o));
    }

    private Map<String, Object> orgView(Organization o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId()); m.put("name", o.getName()); m.put("type", o.getType()); m.put("address", o.getAddress()); m.put("phone", o.getPhone());
        m.put("openTime", o.getOpenTime().toString()); m.put("closeTime", o.getCloseTime().toString());
        m.put("approachingThreshold", o.getApproachingThreshold()); m.put("maxQueueSize", o.getMaxQueueSize());
        m.put("maxActiveTokensPerCustomer", o.getMaxActiveTokensPerCustomer());
        return m;
    }

    // ------------------------------------------------------------ branches
    @GetMapping("/branches") List<Map<String, Object>> listBranches(@AuthenticationPrincipal AuthUser u) {
        return branches.findByOrganizationIdOrderByName(u.orgId()).stream().map(this::branchView).toList();
    }
    private Map<String, Object> branchView(Branch b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", b.getId()); m.put("name", b.getName()); m.put("address", b.getAddress()); m.put("phone", b.getPhone());
        m.put("latitude", b.getLatitude()); m.put("longitude", b.getLongitude());
        m.put("openTime", b.getOpenTime().toString()); m.put("closeTime", b.getCloseTime().toString()); m.put("active", b.isActive());
        m.put("departments", depts.findByBranchIdOrderByName(b.getId()).size()); m.put("counters", counters.findByBranchIdOrderByNumber(b.getId()).size());
        return m;
    }
    private void fill(Branch b, BranchReq r) {
        b.setName(r.name().trim()); b.setAddress(r.address()); b.setPhone(r.phone());
        if (r.latitude() != null && (r.latitude() < -90 || r.latitude() > 90)) throw ApiException.bad("Latitude must be between -90 and 90");
        if (r.longitude() != null && (r.longitude() < -180 || r.longitude() > 180)) throw ApiException.bad("Longitude must be between -180 and 180");
        if ((r.latitude() == null) != (r.longitude() == null)) throw ApiException.bad("Give both latitude and longitude, or neither");
        b.setLatitude(r.latitude()); b.setLongitude(r.longitude());
        if (r.openTime() != null && !r.openTime().isBlank()) b.setOpenTime(LocalTime.parse(r.openTime()));
        if (r.closeTime() != null && !r.closeTime().isBlank()) b.setCloseTime(LocalTime.parse(r.closeTime()));
        if (!b.getCloseTime().isAfter(b.getOpenTime())) throw ApiException.bad("Closing time must be after opening time");
        if (r.active() != null) b.setActive(r.active());
    }
    @PostMapping("/branches") Map<String, Object> addBranch(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody BranchReq r) {
        Branch b = new Branch(); b.setOrganization(org(u)); fill(b, r); return branchView(branches.save(b));
    }
    @PutMapping("/branches/{id}") Map<String, Object> editBranch(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody BranchReq r) {
        Branch b = branch(u, id); fill(b, r);
        if (branches.findByOrganizationIdAndActiveTrueOrderByName(u.orgId()).stream().noneMatch(x -> !x.getId().equals(id)) && !b.isActive())
            throw ApiException.conflict("At least one branch must stay active");
        return branchView(branches.save(b));
    }
    @DeleteMapping("/branches/{id}") Map<String, Object> delBranch(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        Branch b = branch(u, id);
        if (branches.findByOrganizationIdOrderByName(u.orgId()).size() <= 1) throw ApiException.conflict("An organization needs at least one branch");
        if (!depts.findByBranchIdOrderByName(id).isEmpty() || !counters.findByBranchIdOrderByNumber(id).isEmpty())
            throw ApiException.conflict("Remove the branch's departments and counters first (or deactivate the branch instead)");
        branches.delete(b); branches.flush(); return Map.of("deleted", id);
    }

    // ------------------------------------------------------------ departments
    @GetMapping("/departments") List<Map<String, Object>> listDepts(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) {
        List<Department> l = branchId == null ? depts.findByOrganizationIdOrderByName(u.orgId()) : depts.findByBranchIdOrderByName(branch(u, branchId).getId());
        return l.stream().map(d -> Map.<String, Object>of("id", d.getId(), "name", d.getName(), "branchId", d.getBranch().getId(), "branchName", d.getBranch().getName(),
                "description", d.getDescription() == null ? "" : d.getDescription())).toList();
    }
    @PostMapping("/departments") Map<String, Object> addDept(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody DeptReq r) {
        Department d = new Department(); d.setOrganization(org(u)); d.setBranch(branchOrDefault(u, r.branchId())); d.setName(r.name().trim()); d.setDescription(r.description());
        d = depts.save(d); return Map.of("id", d.getId(), "name", d.getName());
    }
    @PutMapping("/departments/{id}") Map<String, Object> editDept(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody DeptReq r) {
        Department d = dept(u, id); d.setName(r.name().trim()); d.setDescription(r.description()); depts.save(d);
        return Map.of("id", d.getId(), "name", d.getName());
    }
    @DeleteMapping("/departments/{id}") Map<String, Object> delDept(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        Department d = dept(u, id);
        if (!services.findByDepartmentId(id).isEmpty()) throw ApiException.conflict("Remove or move the services of this department first");
        counters.findByDepartmentId(id).forEach(c -> { c.setDepartment(null); counters.save(c); });
        depts.delete(d); depts.flush(); return Map.of("deleted", id);
    }

    // ------------------------------------------------------------ services
    @GetMapping("/services") List<Map<String, Object>> listServices(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) {
        if (branchId != null) branch(u, branchId);
        return services.findByDepartmentOrganizationIdOrderByName(u.orgId()).stream()
                .filter(s -> branchId == null || s.getDepartment().getBranch().getId().equals(branchId)).map(this::svcView).toList();
    }
    private Map<String, Object> svcView(ServiceType s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId()); m.put("name", s.getName()); m.put("prefix", s.getPrefix()); m.put("departmentId", s.getDepartment().getId());
        m.put("departmentName", s.getDepartment().getName()); m.put("branchId", s.getDepartment().getBranch().getId()); m.put("branchName", s.getDepartment().getBranch().getName()); m.put("defaultServiceMinutes", s.getDefaultServiceMinutes());
        m.put("slotMinutes", s.getSlotMinutes()); m.put("slotCapacity", s.getSlotCapacity()); m.put("active", s.isActive());
        return m;
    }
    private void fill(ServiceType s, ServiceReq r, Department d) {
        s.setDepartment(d); s.setName(r.name().trim()); s.setPrefix(r.prefix().trim().toUpperCase());
        if (r.defaultServiceMinutes() != null) s.setDefaultServiceMinutes(r.defaultServiceMinutes());
        if (r.slotMinutes() != null) s.setSlotMinutes(r.slotMinutes());
        if (r.slotCapacity() != null) s.setSlotCapacity(r.slotCapacity());
        if (r.active() != null) s.setActive(r.active());
    }
    @PostMapping("/services") Map<String, Object> addService(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody ServiceReq r) {
        ServiceType s = new ServiceType(); fill(s, r, dept(u, r.departmentId())); return svcView(services.save(s));
    }
    @PutMapping("/services/{id}") Map<String, Object> editService(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody ServiceReq r) {
        ServiceType s = svc(u, id); fill(s, r, dept(u, r.departmentId())); return svcView(services.save(s));
    }
    @DeleteMapping("/services/{id}") @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED) Map<String, Object> delService(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        ServiceType s = svc(u, id);
        try { services.delete(s); services.flush(); }
        catch (org.springframework.dao.DataIntegrityViolationException e) {       // has history: keep it, just retire it
            s.setActive(false); services.save(s);
            return Map.of("deleted", false, "message", "Service has queue history, so it was deactivated instead of deleted.");
        }
        return Map.of("deleted", true);
    }

    // ------------------------------------------------------------ counters
    @GetMapping("/counters") List<Map<String, Object>> listCounters(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) {
        if (branchId != null) branch(u, branchId);
        return counters.findByOrganizationIdOrderByNumber(u.orgId()).stream()
                .filter(c -> branchId == null || c.getBranch().getId().equals(branchId)).map(this::ctrView).toList();
    }
    private Map<String, Object> ctrView(Counter c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId()); m.put("number", c.getNumber()); m.put("name", c.getName()); m.put("active", c.isActive());
        m.put("branchId", c.getBranch().getId()); m.put("branchName", c.getBranch().getName());
        m.put("operational", c.isOperational());
        m.put("departmentId", c.getDepartment() == null ? null : c.getDepartment().getId());
        m.put("departmentName", c.getDepartment() == null ? "All departments" : c.getDepartment().getName());
        m.put("staffId", c.getStaff() == null ? null : c.getStaff().getId());
        m.put("staffName", c.getStaff() == null ? null : c.getStaff().getName());
        return m;
    }
    private void fill(Counter c, CounterReq r, AuthUser u) {
        Department dep = r.departmentId() == null ? null : dept(u, r.departmentId());
        Branch br = r.branchId() != null ? branch(u, r.branchId()) : dep != null ? dep.getBranch() : branchOrDefault(u, null);
        if (dep != null && !dep.getBranch().getId().equals(br.getId())) throw ApiException.bad("The department belongs to a different branch than the counter");
        counters.findByBranchIdOrderByNumber(br.getId()).stream()
                .filter(x -> x.getNumber() == r.number() && !x.getId().equals(c.getId())).findAny()
                .ifPresent(x -> { throw ApiException.conflict("Counter " + r.number() + " already exists in " + br.getName()); });
        c.setBranch(br); c.setNumber(r.number()); c.setName(r.name()); c.setDepartment(dep);
        if (r.staffId() == null) c.setStaff(null);
        else {
            AppUser s = staffMember(u, r.staffId());
            counters.findByStaffId(s.getId()).filter(x -> !x.getId().equals(c.getId())).ifPresent(x -> {
                throw ApiException.conflict(s.getName() + " is already assigned to Counter " + x.getNumber()); });
            c.setStaff(s);
        }
        if (r.active() != null) c.setActive(r.active());
    }
    @PostMapping("/counters") Map<String, Object> addCounter(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody CounterReq r) {
        Counter c = new Counter(); c.setOrganization(org(u)); fill(c, r, u); return ctrView(counters.save(c));
    }
    @PutMapping("/counters/{id}") Map<String, Object> editCounter(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody CounterReq r) {
        Counter c = ctr(u, id); fill(c, r, u); Map<String, Object> out = ctrView(counters.save(c));
        events.queueChanged(u.orgId(), null, "COUNTER"); return out;
    }
    /** Switches a counter on or off. With ?active= the wanted state is set, so a repeated or outdated click cannot flip it back. */
    @PostMapping("/counters/{id}/toggle") Map<String, Object> toggle(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @RequestParam(required = false) Boolean active) {
        Counter c = ctr(u, id);
        boolean on = active != null ? active : !c.isActive();
        if (c.isActive() && !on && !tokens.findByCounterIdAndStatusIn(c.getId(), List.of(TokenStatus.CALLED, TokenStatus.SERVING)).isEmpty())
            throw ApiException.conflict("Counter " + c.getNumber() + " is serving a customer right now");
        c.setActive(on); Map<String, Object> out = ctrView(counters.save(c));
        events.queueChanged(u.orgId(), null, "COUNTER"); return out;
    }
    @DeleteMapping("/counters/{id}") @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED) Map<String, Object> delCounter(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        Counter c = ctr(u, id);
        try { counters.delete(c); counters.flush(); }
        catch (org.springframework.dao.DataIntegrityViolationException e) {
            c.setActive(false); c.setStaff(null); counters.save(c);
            return Map.of("deleted", false, "message", "Counter has history, so it was deactivated instead of deleted.");
        }
        return Map.of("deleted", true);
    }

    // ------------------------------------------------------------ staff accounts
    @GetMapping("/staff") List<Map<String, Object>> listStaff(@AuthenticationPrincipal AuthUser u) {
        return users.findByOrganizationIdAndRole(u.orgId(), Role.STAFF).stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>(AuthService.profile(s));
            m.put("active", s.isActive());
            m.put("counter", counters.findByStaffId(s.getId()).map(c -> c.getBranch().getName() + " · Counter " + c.getNumber()).orElse(null));
            return m;
        }).toList();
    }
    @PostMapping("/staff") Map<String, Object> addStaff(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody StaffReq r) {
        if (r.password() == null || r.password().length() < 6) throw ApiException.bad("Password must be at least 6 characters");
        return AuthService.profile(auth.newUser(r.name(), r.email(), r.phone(), r.password(), Role.STAFF, org(u)));
    }
    @PutMapping("/staff/{id}") @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED) Map<String, Object> editStaff(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody StaffReq r) {
        AppUser s = staffMember(u, id);
        users.findByEmailIgnoreCase(r.email()).filter(x -> !x.getId().equals(id)).ifPresent(x -> { throw ApiException.conflict("E-mail already used"); });
        s.setName(r.name().trim()); s.setEmail(r.email().trim().toLowerCase()); s.setPhone(r.phone());
        if (r.active() != null) s.setActive(r.active());
        if (r.password() != null && !r.password().isBlank()) {
            if (r.password().length() < 6) throw ApiException.bad("Password must be at least 6 characters");
            s.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(r.password()));
        }
        AppUser saved = users.save(s);
        if (!saved.isActive()) { queue.releaseTokensOf(id); events.queueChanged(u.orgId(), null, "COUNTER"); }
        return AuthService.profile(saved);
    }
    @DeleteMapping("/staff/{id}") Map<String, Object> delStaff(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        AppUser s = staffMember(u, id);
        counters.findByStaffId(id).ifPresent(c -> { if (!tokens.findByCounterIdAndStatusIn(c.getId(), List.of(TokenStatus.CALLED, TokenStatus.SERVING)).isEmpty())
            throw ApiException.conflict("This staff member is serving a customer right now"); c.setStaff(null); counters.save(c); });
        users.delete(s); users.flush(); return Map.of("deleted", id);
    }

    // ------------------------------------------------------------ live queues & tokens
    @GetMapping("/queues") List<Map<String, Object>> queues(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) {
        List<QueueToken> open = tokens.findByOrganizationIdAndStatusIn(u.orgId(), QueueService.OPEN);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Department d : branchId == null ? depts.findByOrganizationIdOrderByName(u.orgId()) : depts.findByBranchIdOrderByName(branch(u, branchId).getId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("departmentId", d.getId()); m.put("department", d.getName() + " - " + d.getBranch().getName());
            m.put("activeCounters", prediction.activeCounters(d));
            m.put("waiting", queue.waitingSorted(d.getId()).stream().map(queue::staffView).toList());
            m.put("atCounter", open.stream().filter(t -> t.getDepartment().getId().equals(d.getId()) && (t.getStatus() == TokenStatus.CALLED || t.getStatus() == TokenStatus.SERVING)).map(queue::staffView).toList());
            m.put("held", open.stream().filter(t -> t.getDepartment().getId().equals(d.getId()) && t.getStatus() == TokenStatus.HELD).map(queue::staffView).toList());
            out.add(m);
        }
        return out;
    }
    @PostMapping("/tokens/{id}/cancel") Map<String, Object> cancelToken(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        return Map.of("status", queue.cancel(id, u).getStatus().name());
    }

    // ------------------------------------------------------------ appointments
    @GetMapping("/appointments") List<Map<String, Object>> listAppointments(@AuthenticationPrincipal AuthUser u,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<Appointment> list = date == null ? appts.findByOrganizationIdOrderBySlotStartDesc(u.orgId()).stream().limit(200).toList()
                : appts.findByOrganizationIdAndSlotStartBetweenOrderBySlotStart(u.orgId(), date.atStartOfDay(), date.plusDays(1).atStartOfDay());
        return list.stream().map(appointments::view).toList();
    }
    @PostMapping("/appointments/{id}/cancel") Map<String, Object> cancelAppt(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        return appointments.view(appointments.cancel(id, null, u.orgId()));
    }
    @PutMapping("/services/{id}/slots") Map<String, Object> slotConfig(@AuthenticationPrincipal AuthUser u, @PathVariable Long id,
            @RequestParam int slotMinutes, @RequestParam int slotCapacity) {
        if (slotMinutes < 5 || slotCapacity < 1) throw ApiException.bad("Invalid slot configuration");
        ServiceType s = svc(u, id); s.setSlotMinutes(slotMinutes); s.setSlotCapacity(slotCapacity); return svcView(services.save(s));
    }

    // ------------------------------------------------------------ customers & feedback
    @GetMapping("/customers") List<Map<String, Object>> customers(@AuthenticationPrincipal AuthUser u) {
        Instant from = Instant.now().minus(Duration.ofDays(365));
        Map<AppUser, List<QueueToken>> by = tokens.findByOrganizationIdAndCreatedAtBetween(u.orgId(), from, Instant.now().plusSeconds(86400)).stream()
                .filter(t -> t.getCustomer() != null).collect(Collectors.groupingBy(QueueToken::getCustomer));
        return by.entrySet().stream().map(e -> {
            List<QueueToken> ts = e.getValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getKey().getId()); m.put("name", e.getKey().getName()); m.put("email", e.getKey().getEmail()); m.put("phone", e.getKey().getPhone());
            m.put("visits", ts.size()); m.put("completed", ts.stream().filter(t -> t.getStatus() == TokenStatus.COMPLETED).count());
            m.put("cancelled", ts.stream().filter(t -> t.getStatus() == TokenStatus.CANCELLED).count());
            m.put("lastVisit", ts.stream().map(QueueToken::getCreatedAt).max(Comparator.naturalOrder()).orElse(null));
            return m;
        }).sorted((a, b) -> Integer.compare((int) b.get("visits"), (int) a.get("visits"))).limit(200).toList();
    }
    @GetMapping("/feedback") Map<String, Object> feedbackList(@AuthenticationPrincipal AuthUser u) {
        return Map.of("summary", analytics.feedbackSummary(u.orgId()),
                "items", feedback.findByOrganizationIdOrderByCreatedAtDesc(u.orgId()).stream().limit(100).map(FeedbackService::view).toList());
    }

    // ------------------------------------------------------------ analytics & AI
    @GetMapping("/analytics/summary") Map<String, Object> summary(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) { return analytics.summary(u.orgId(), branchId); }
    @GetMapping("/analytics/charts") Map<String, Object> charts(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId, @RequestParam(defaultValue = "14") int days) {
        return analytics.charts(u.orgId(), branchId, Math.max(1, Math.min(days, 90)));
    }
    @GetMapping("/analytics/peak-hours") List<Map<String, Object>> peak(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) { return analytics.peakHours(u.orgId(), branchId); }
    @GetMapping("/analytics/recommendations") List<Map<String, Object>> reco(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) Long branchId) { return analytics.recommendations(u.orgId(), branchId); }
    @GetMapping("/analytics/branches") List<Map<String, Object>> compare(@AuthenticationPrincipal AuthUser u) { return analytics.branchComparison(u.orgId()); }
    /** Demo helper: adds N walk-in customers (guest accounts) across random services so the queue looks busy. */
    @PostMapping("/demo/traffic") @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    Map<String, Object> demoTraffic(@AuthenticationPrincipal AuthUser u, @RequestParam(defaultValue = "10") int count) {
        List<ServiceType> svcs = services.findByDepartmentOrganizationIdOrderByName(u.orgId()).stream().filter(ServiceType::isActive).toList();
        if (svcs.isEmpty()) throw ApiException.bad("Create at least one service first");
        Random r = new Random(); int created = 0, want = Math.max(1, Math.min(count, 60));
        for (int i = 1; i <= 120 && created < want; i++) {
            String email = "guest" + i + ".org" + u.orgId() + "@demo.local";
            final int n = i;
            AppUser g = users.findByEmailIgnoreCase(email).orElseGet(() -> auth.newUser("Guest " + n, email, null, UUID.randomUUID().toString(), Role.CUSTOMER, null));
            try { queue.issueToken(g.getId(), svcs.get(r.nextInt(svcs.size())).getId(), TokenType.WALK_IN, false, null); created++; }
            catch (ApiException busy) { /* guest already queued - try the next one */ }
        }
        return Map.of("created", created);
    }

    @PostMapping("/ml/retrain") Map<String, Object> retrain() { return prediction.retrain(); }
}

package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.service.Views.*;
import org.springframework.stereotype.Service;
import java.util.*;

/** Public (no login) read models: organisations, branches (with distance), services with live queue info, display board. */
@Service
public class CatalogService {
    private final OrganizationRepository orgs;
    private final BranchRepository branches;
    private final DepartmentRepository depts;
    private final ServiceTypeRepository services;
    private final CounterRepository counters;
    private final TokenRepository tokens;
    private final QueueService queue;
    private final PredictionService prediction;

    public CatalogService(OrganizationRepository orgs, BranchRepository branches, DepartmentRepository depts, ServiceTypeRepository services,
                          CounterRepository counters, TokenRepository tokens, QueueService queue, PredictionService prediction) {
        this.orgs = orgs; this.branches = branches; this.depts = depts; this.services = services; this.counters = counters;
        this.tokens = tokens; this.queue = queue; this.prediction = prediction;
    }

    public List<Map<String, Object>> organizations(String q) {
        List<Organization> list = q == null || q.isBlank() ? orgs.findAll() : orgs.findByNameContainingIgnoreCaseOrderByName(q.trim());
        return list.stream().sorted(Comparator.comparing(Organization::getName)).map(this::orgView).toList();
    }

    public Map<String, Object> orgView(Organization o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId()); m.put("name", o.getName()); m.put("type", o.getType()); m.put("address", o.getAddress()); m.put("phone", o.getPhone());
        m.put("branches", branches.findByOrganizationIdAndActiveTrueOrderByName(o.getId()).size());
        m.put("waiting", tokens.findByOrganizationIdAndStatusIn(o.getId(), List.of(TokenStatus.WAITING)).size());
        return m;
    }

    /** Great-circle distance in km (haversine). */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public Map<String, Object> branchView(Branch b, Double lat, Double lng) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", b.getId()); m.put("name", b.getName()); m.put("address", b.getAddress()); m.put("phone", b.getPhone());
        m.put("latitude", b.getLatitude()); m.put("longitude", b.getLongitude());
        m.put("openTime", b.getOpenTime().toString()); m.put("closeTime", b.getCloseTime().toString());
        m.put("active", b.isActive()); m.put("openNow", queue.isOpenNow(b));
        m.put("waiting", tokens.findByBranchIdAndStatusIn(b.getId(), List.of(TokenStatus.WAITING)).size());
        m.put("activeCounters", counters.findByBranchIdOrderByNumber(b.getId()).stream().filter(Counter::isOperational).count());
        Double d = lat != null && lng != null && b.getLatitude() != null && b.getLongitude() != null
                ? Math.round(distanceKm(lat, lng, b.getLatitude(), b.getLongitude()) * 10) / 10.0 : null;
        m.put("distanceKm", d);
        return m;
    }

    /** Branches of an organization; sorted by distance when the caller shares a location, otherwise by name. */
    public Map<String, Object> branchesOf(Long orgId, Double lat, Double lng) {
        Organization o = orgs.findById(orgId).orElseThrow(() -> ApiException.notFound("Organization"));
        List<Map<String, Object>> list = new ArrayList<>(branches.findByOrganizationIdAndActiveTrueOrderByName(orgId).stream().map(b -> branchView(b, lat, lng)).toList());
        if (lat != null && lng != null)
            list.sort(Comparator.comparing((Map<String, Object> m) -> m.get("distanceKm") == null ? Double.MAX_VALUE : (Double) m.get("distanceKm")));
        Map<String, Object> m = new LinkedHashMap<>(orgView(o));
        m.put("branchList", list);
        return m;
    }

    /** Departments, services and live queue figures for one branch. */
    public Map<String, Object> catalog(Long branchId) {
        Branch b = branches.findById(branchId).orElseThrow(() -> ApiException.notFound("Branch"));
        List<DepartmentInfo> out = new ArrayList<>();
        for (Department d : depts.findByBranchIdOrderByName(branchId)) {
            int waiting = queue.waitingSorted(d.getId()).size();
            int active = prediction.activeCounters(d);
            List<ServiceInfo> sv = new ArrayList<>();
            for (ServiceType s : services.findByDepartmentId(d.getId())) {
                if (!s.isActive()) continue;
                var e = prediction.estimate(s, waiting);
                sv.add(new ServiceInfo(s.getId(), s.getName(), s.getPrefix(), waiting, active, e.minutes(), e.source(), e.avgServiceMinutes()));
            }
            out.add(new DepartmentInfo(d.getId(), d.getName(), d.getDescription(), waiting, active, sv));
        }
        Map<String, Object> m = new LinkedHashMap<>(branchView(b, null, null));
        m.put("orgId", b.getOrganization().getId()); m.put("orgName", b.getOrganization().getName());
        m.put("departments", out);
        return m;
    }

    /** Big-screen "now serving" board for one branch's waiting room. */
    public Map<String, Object> board(Long branchId) {
        Branch b = branches.findById(branchId).orElseThrow(() -> ApiException.notFound("Branch"));
        List<QueueToken> at = tokens.findByBranchIdAndStatusIn(branchId, List.of(TokenStatus.CALLED, TokenStatus.SERVING));
        List<Map<String, Object>> cs = new ArrayList<>();
        for (Counter c : counters.findByBranchIdOrderByNumber(branchId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", c.getNumber()); m.put("name", c.getName()); m.put("open", c.isOperational());
            m.put("department", c.getDepartment() == null ? "All" : c.getDepartment().getName());
            var cur = at.stream().filter(t -> t.getCounter() != null && t.getCounter().getId().equals(c.getId())).findFirst();
            m.put("token", cur.map(QueueToken::getCode).orElse(null));
            m.put("status", cur.map(t -> t.getStatus().name()).orElse(null));
            cs.add(m);
        }
        List<Map<String, Object>> ds = new ArrayList<>();
        for (Department d : depts.findByBranchIdOrderByName(branchId))
            ds.add(Map.of("name", d.getName(), "waiting", queue.waitingSorted(d.getId()).size()));
        return Map.of("organization", b.getOrganization().getName() + " - " + b.getName(), "orgId", b.getOrganization().getId(), "counters", cs, "departments", ds);
    }

    public Long firstBranchOfOrg(Long orgId) {
        return branches.findByOrganizationIdAndActiveTrueOrderByName(orgId).stream().findFirst().map(Branch::getId).orElseThrow(() -> ApiException.notFound("Branch"));
    }
}

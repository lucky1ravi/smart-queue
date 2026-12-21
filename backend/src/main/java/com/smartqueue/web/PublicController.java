package com.smartqueue.web;
import com.smartqueue.service.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.*;

@RestController @RequestMapping("/api/public")
public class PublicController {
    private final CatalogService catalog; private final AppointmentService appointments;
    public PublicController(CatalogService catalog, AppointmentService appointments) { this.catalog = catalog; this.appointments = appointments; }

    @GetMapping("/organizations") List<Map<String, Object>> orgs(@RequestParam(required = false) String q) { return catalog.organizations(q); }
    /** Organization + its branches. Pass lat/lng to get distances and nearest-first ordering. */
    @GetMapping("/organizations/{id}") Map<String, Object> org(@PathVariable Long id, @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng) { return catalog.branchesOf(id, lat, lng); }
    /** Departments, services and live queue of one branch. */
    @GetMapping("/branches/{id}") Map<String, Object> branch(@PathVariable Long id) { return catalog.catalog(id); }
    @GetMapping("/branches/{id}/board") Map<String, Object> branchBoard(@PathVariable Long id) { return catalog.board(id); }
    /** Backwards compatible: board of the organization's first branch. */
    @GetMapping("/organizations/{id}/board") Map<String, Object> board(@PathVariable Long id) { return catalog.board(catalog.firstBranchOfOrg(id)); }
    @GetMapping("/services/{id}/slots") List<Map<String, Object>> slots(@PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) { return appointments.slots(id, date); }
}

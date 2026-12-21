package com.smartqueue.web;
import com.smartqueue.repo.NotificationRepository;
import com.smartqueue.security.AuthUser;
import com.smartqueue.service.*;
import com.smartqueue.web.Requests.Transfer;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequestMapping("/api/staff")
public class StaffController {
    private final QueueService queue;
    public StaffController(QueueService queue) { this.queue = queue; }

    @GetMapping("/counter") Map<String, Object> state(@AuthenticationPrincipal AuthUser u) { return queue.staffState(u.id()); }

    @PostMapping("/counter/call-next") Map<String, Object> callNext(@AuthenticationPrincipal AuthUser u) { queue.callNext(u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/start") Map<String, Object> start(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { queue.start(id, u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/complete") Map<String, Object> complete(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { queue.complete(id, u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/skip") Map<String, Object> skip(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { queue.skip(id, u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/hold") Map<String, Object> hold(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { queue.hold(id, u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/recall") Map<String, Object> recall(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { queue.recall(id, u.id()); return queue.staffState(u.id()); }
    @PostMapping("/tokens/{id}/transfer") Map<String, Object> transfer(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody Transfer r) {
        queue.transfer(id, u.id(), r.serviceId()); return queue.staffState(u.id());
    }
}

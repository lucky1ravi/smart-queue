package com.smartqueue.web;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.security.AuthUser;
import com.smartqueue.service.*;
import com.smartqueue.service.Views.TokenView;
import com.smartqueue.web.Requests.*;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;

@RestController @RequestMapping("/api/customer")
public class CustomerController {
    private final QueueService queue; private final AppointmentService appointments; private final FeedbackService feedback;
    private final TokenRepository tokens; private final AppointmentRepository apptRepo; private final NotificationRepository notifs;

    public CustomerController(QueueService queue, AppointmentService appointments, FeedbackService feedback,
                              TokenRepository tokens, AppointmentRepository apptRepo, NotificationRepository notifs) {
        this.queue = queue; this.appointments = appointments; this.feedback = feedback;
        this.tokens = tokens; this.apptRepo = apptRepo; this.notifs = notifs;
    }

    @PostMapping("/tokens") TokenView take(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody TakeToken r) {
        return queue.view(queue.issueToken(u.id(), r.serviceId(), TokenType.WALK_IN, false, null));
    }

    @GetMapping("/tokens/active") List<TokenView> active(@AuthenticationPrincipal AuthUser u) {
        return tokens.findByCustomerIdAndStatusIn(u.id(), QueueService.OPEN).stream()
                .sorted(Comparator.comparing(QueueToken::getCreatedAt).reversed()).map(queue::view).toList();
    }

    @GetMapping("/tokens/history") List<TokenView> history(@AuthenticationPrincipal AuthUser u) {
        return tokens.findByCustomerIdOrderByCreatedAtDesc(u.id()).stream().filter(t -> !t.getStatus().isOpen()).limit(50).map(queue::view).toList();
    }

    @GetMapping("/tokens/{id}") TokenView one(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        QueueToken t = tokens.findById(id).orElseThrow(() -> ApiException.notFound("Token"));
        if (t.getCustomer() == null || !t.getCustomer().getId().equals(u.id())) throw ApiException.forbidden("Not your token");
        return queue.view(t);
    }

    @PostMapping("/tokens/{id}/cancel") TokenView cancel(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) { return queue.view(queue.cancel(id, u)); }

    @PostMapping("/tokens/{id}/feedback") Map<String, Object> rate(@AuthenticationPrincipal AuthUser u, @PathVariable Long id, @Valid @RequestBody FeedbackReq r) {
        return FeedbackService.view(feedback.submit(u.id(), id, r.serviceQuality(), r.waitingExperience(), r.staffBehaviour(), r.comment()));
    }

    // ---- appointments
    @PostMapping("/appointments") Map<String, Object> book(@AuthenticationPrincipal AuthUser u, @Valid @RequestBody Book r) {
        return appointments.view(appointments.book(u.id(), r.serviceId(), LocalDateTime.parse(r.slotStart())));
    }
    @GetMapping("/appointments") List<Map<String, Object>> myAppointments(@AuthenticationPrincipal AuthUser u) {
        return apptRepo.findByCustomerIdOrderBySlotStartDesc(u.id()).stream().limit(50).map(appointments::view).toList();
    }
    @PostMapping("/appointments/{id}/cancel") Map<String, Object> cancelAppt(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        return appointments.view(appointments.cancel(id, u.id(), null));
    }
    @PostMapping("/appointments/{id}/checkin") TokenView checkIn(@AuthenticationPrincipal AuthUser u, @PathVariable Long id) {
        return queue.view(appointments.checkIn(id, u.id()));
    }

    // ---- notifications
    @GetMapping("/notifications") Map<String, Object> notifications(@AuthenticationPrincipal AuthUser u) {
        return Map.of("unread", notifs.countByUserIdAndReadFalse(u.id()),
                "items", notifs.findTop50ByUserIdOrderByCreatedAtDesc(u.id()).stream().map(NotificationService::view).toList());
    }
    @PostMapping("/notifications/read") Map<String, Object> markRead(@AuthenticationPrincipal AuthUser u) {
        var list = notifs.findByUserIdAndReadFalse(u.id()); list.forEach(n -> n.setRead(true)); notifs.saveAll(list);
        return Map.of("marked", list.size());
    }
}

package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class AppointmentService {
    private final AppointmentRepository appts;
    private final ServiceTypeRepository services;
    private final UserRepository users;
    private final QueueService queue;
    private final NotificationService notifications;
    private final PredictionService prediction;
    private final TransactionTemplate tx;
    private final int checkinBefore;
    private final Object bookLock = new Object();

    public AppointmentService(AppointmentRepository appts, ServiceTypeRepository services, UserRepository users,
                              QueueService queue, NotificationService notifications, PredictionService prediction,
                              TransactionTemplate tx, @Value("${app.appointments.checkin-before-minutes:60}") int checkinBefore) {
        this.appts = appts; this.services = services; this.users = users; this.queue = queue;
        this.notifications = notifications; this.prediction = prediction; this.tx = tx; this.checkinBefore = checkinBefore;
    }

    private LocalDateTime now() { return LocalDateTime.now(prediction.zone()); }

    /** Free/used appointment slots for a service on a given day. */
    public List<Map<String, Object>> slots(Long serviceId, LocalDate date) {
        ServiceType s = services.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service"));
        Organization org = s.getDepartment().getOrganization();
        List<Appointment> booked = appts.findByServiceIdAndSlotStartBetweenAndStatusNot(serviceId,
                date.atStartOfDay(), date.plusDays(1).atStartOfDay(), AppointmentStatus.CANCELLED);
        List<Map<String, Object>> out = new ArrayList<>();
        Branch br = s.getDepartment().getBranch();
        LocalDateTime t = date.atTime(br.getOpenTime()), close = date.atTime(br.getCloseTime());
        int step = Math.max(5, s.getSlotMinutes());
        while (!t.plusMinutes(step).isAfter(close)) {
            final LocalDateTime start = t;
            long used = booked.stream().filter(a -> a.getSlotStart().equals(start)).count();
            int remaining = (int) Math.max(0, s.getSlotCapacity() - used);
            boolean past = !start.plusMinutes(step).isAfter(now());
            out.add(Map.of("start", start.toString(), "time", start.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
                    "remaining", remaining, "available", remaining > 0 && !past));
            t = t.plusMinutes(step);
        }
        return out;
    }

    public Appointment book(Long customerId, Long serviceId, LocalDateTime slotStart) {
        synchronized (bookLock) {
            return tx.execute(st -> {
                ServiceType wanted = services.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service"));
                if (!wanted.isActive() || !wanted.getDepartment().getBranch().isActive()) throw ApiException.conflict("This service is not accepting appointments");
                var slot = slots(serviceId, slotStart.toLocalDate()).stream()
                        .filter(m -> m.get("start").equals(slotStart.toString())).findFirst()
                        .orElseThrow(() -> ApiException.bad("That is not a valid slot for this service"));
                if (!(boolean) slot.get("available")) throw ApiException.conflict("That slot is full or already past");
                ServiceType s = services.findById(serviceId).orElseThrow();
                AppUser c = users.findById(customerId).orElseThrow();
                boolean dup = appts.findByCustomerIdOrderBySlotStartDesc(customerId).stream().anyMatch(a ->
                        a.getStatus() == AppointmentStatus.BOOKED && a.getService().getId().equals(serviceId) && a.getSlotStart().equals(slotStart));
                if (dup) throw ApiException.conflict("You already booked this slot");
                Appointment a = new Appointment();
                a.setOrganization(s.getDepartment().getOrganization()); a.setBranch(s.getDepartment().getBranch()); a.setService(s); a.setCustomer(c); a.setSlotStart(slotStart);
                a = appts.save(a);
                notifications.notify(c, "APPOINTMENT", "📅 Appointment booked: " + s.getName() + " at " + a.getOrganization().getName()
                        + " on " + slotStart.toLocalDate() + " " + slotStart.toLocalTime() + ". Check in when you arrive to get a priority token.", null);
                return a;
            });
        }
    }

    public Appointment cancel(Long appointmentId, Long customerId, Long orgIdIfAdmin) {
        return tx.execute(st -> {
            Appointment a = appts.findById(appointmentId).orElseThrow(() -> ApiException.notFound("Appointment"));
            boolean mine = customerId != null && a.getCustomer().getId().equals(customerId);
            boolean org = orgIdIfAdmin != null && a.getOrganization().getId().equals(orgIdIfAdmin);
            if (!mine && !org) throw ApiException.forbidden("Not your appointment");
            if (a.getStatus() != AppointmentStatus.BOOKED) throw ApiException.conflict("Appointment is already " + a.getStatus());
            a.setStatus(AppointmentStatus.CANCELLED);
            if (org) notifications.notify(a.getCustomer(), "APPOINTMENT", "Your appointment on " + a.getSlotStart() + " was cancelled by the organization.", null);
            return appts.save(a);
        });
    }

    /** Arrival check-in: turns the appointment into a priority token. */
    public QueueToken checkIn(Long appointmentId, Long customerId) {
        Appointment a0 = appts.findById(appointmentId).orElseThrow(() -> ApiException.notFound("Appointment"));
        if (!a0.getCustomer().getId().equals(customerId)) throw ApiException.forbidden("Not your appointment");
        if (a0.getStatus() != AppointmentStatus.BOOKED) throw ApiException.conflict("Appointment is already " + a0.getStatus());
        LocalDateTime n = now(), start = a0.getSlotStart();
        if (n.isBefore(start.minusMinutes(checkinBefore)))
            throw ApiException.conflict("Check-in opens " + checkinBefore + " minutes before your slot (" + start.toLocalTime() + ")");
        if (n.isAfter(start.plusMinutes(a0.getService().getSlotMinutes() + 30)))
            throw ApiException.conflict("This appointment time has passed");
        return queue.issueToken(customerId, a0.getService().getId(), TokenType.APPOINTMENT, true, tok -> {
            Appointment a = appts.findById(appointmentId).orElseThrow();
            a.setStatus(AppointmentStatus.CHECKED_IN); a.setToken(tok); appts.save(a);
        });
    }

    public Map<String, Object> view(Appointment a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId()); m.put("orgName", a.getOrganization().getName()); m.put("branchName", a.getBranch() == null ? null : a.getBranch().getName()); m.put("serviceName", a.getService().getName());
        m.put("departmentName", a.getService().getDepartment().getName()); m.put("slotStart", a.getSlotStart().toString());
        m.put("status", a.getStatus().name()); m.put("tokenId", a.getToken() == null ? null : a.getToken().getId());
        m.put("tokenCode", a.getToken() == null ? null : a.getToken().getCode());
        m.put("customerName", a.getCustomer().getName());
        return m;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void reminders() {
        tx.executeWithoutResult(st -> {
            LocalDateTime n = now();
            for (Appointment a : appts.findByStatusAndReminderSentFalseAndSlotStartBetween(AppointmentStatus.BOOKED, n, n.plusMinutes(30))) {
                a.setReminderSent(true); appts.save(a);
                notifications.notify(a.getCustomer(), "APPOINTMENT", "⏰ Your appointment for " + a.getService().getName() + " at "
                        + a.getOrganization().getName() + " starts at " + a.getSlotStart().toLocalTime() + ". Please arrive and check in.", null);
            }
            for (Appointment a : appts.findByStatusAndSlotStartBefore(AppointmentStatus.BOOKED, n.minusMinutes(90))) {
                a.setStatus(AppointmentStatus.MISSED); appts.save(a);
            }
        });
    }
}

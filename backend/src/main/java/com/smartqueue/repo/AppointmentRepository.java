package com.smartqueue.repo;
import com.smartqueue.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.*;
public interface AppointmentRepository extends JpaRepository<Appointment, Long> {
    List<Appointment> findByCustomerIdOrderBySlotStartDesc(Long customerId);
    List<Appointment> findByOrganizationIdAndSlotStartBetweenOrderBySlotStart(Long orgId, LocalDateTime from, LocalDateTime to);
    List<Appointment> findByServiceIdAndSlotStartBetweenAndStatusNot(Long serviceId, LocalDateTime from, LocalDateTime to, AppointmentStatus not);
    List<Appointment> findByStatusAndReminderSentFalseAndSlotStartBetween(AppointmentStatus s, LocalDateTime from, LocalDateTime to);
    List<Appointment> findByStatusAndSlotStartBefore(AppointmentStatus s, LocalDateTime before);
    List<Appointment> findByOrganizationIdOrderBySlotStartDesc(Long orgId);
}

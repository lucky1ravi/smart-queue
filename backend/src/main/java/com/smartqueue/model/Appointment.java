package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity @Getter @Setter @NoArgsConstructor
public class Appointment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @ManyToOne private Branch branch;
    @ManyToOne(optional = false) private ServiceType service;
    @ManyToOne(optional = false) private AppUser customer;
    @Column(nullable = false) private LocalDateTime slotStart;
    @Enumerated(EnumType.STRING) private AppointmentStatus status = AppointmentStatus.BOOKED;
    @ManyToOne private QueueToken token;
    private boolean reminderSent;
    private LocalDateTime createdAt = LocalDateTime.now();
}

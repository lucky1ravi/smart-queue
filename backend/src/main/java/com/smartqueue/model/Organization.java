package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.time.LocalTime;

@Entity @Getter @Setter @NoArgsConstructor
public class Organization {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private String name;
    private String type;          // Hospital, Bank, ...
    private String address;
    private String phone;
    private String contactEmail;
    private LocalTime openTime = LocalTime.of(9, 0);
    private LocalTime closeTime = LocalTime.of(17, 0);
    /** Queue rules */
    private int approachingThreshold = 3;   // notify when this many people are ahead
    private int maxQueueSize = 200;         // 0 = unlimited (per department)
    private int maxActiveTokensPerCustomer = 1;
    private Instant createdAt = Instant.now();
}

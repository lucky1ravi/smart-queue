package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity @Getter @Setter @NoArgsConstructor
public class Feedback {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @OneToOne(optional = false) private QueueToken token;
    @ManyToOne private AppUser customer;
    private int serviceQuality;      // 1..5
    private int waitingExperience;   // 1..5
    private int staffBehaviour;      // 1..5
    @Column(length = 1000) private String comment;
    private Instant createdAt = Instant.now();
}

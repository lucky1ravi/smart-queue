package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity @Table(name = "queue_token", indexes = {
        @Index(columnList = "organization_id,status"), @Index(columnList = "department_id,status"),
        @Index(columnList = "customer_id")})
@Getter @Setter @NoArgsConstructor
public class QueueToken {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @ManyToOne private Branch branch;
    @ManyToOne(optional = false) private Department department;
    @ManyToOne(optional = false) private ServiceType service;
    @ManyToOne private AppUser customer;
    private int seq;
    private String code;                    // e.g. A-57
    @Enumerated(EnumType.STRING) private TokenStatus status = TokenStatus.WAITING;
    @Enumerated(EnumType.STRING) private TokenType type = TokenType.WALK_IN;
    private boolean priority;               // appointment check-ins are served first

    private Instant createdAt = Instant.now();
    /** Ordering key: reset when a skipped/held token is put back. */
    private Instant queuedAt = Instant.now();
    private Instant calledAt;
    private Instant startedAt;
    private Instant completedAt;
    @ManyToOne private Counter counter;

    // snapshot at join time -> training data for the ML model
    private int aheadAtJoin;
    private int countersAtJoin;
    private double avgServiceAtJoin;
    private int estimatedWaitAtJoin;
    private boolean approachingNotified;
    private boolean delayedNotified;
    private String note;

    public long waitedMinutes() {
        if (calledAt == null) return 0;
        return Math.max(0, java.time.Duration.between(createdAt, calledAt).toMinutes());
    }
}

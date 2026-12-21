package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity @Getter @Setter @NoArgsConstructor
public class Notification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private AppUser user;
    private String type;     // TOKEN_CREATED, APPROACHING, CALLED, DELAYED, APPOINTMENT, COMPLETED
    @Column(length = 500) private String message;
    private Long tokenId;
    private boolean read;
    private Instant createdAt = Instant.now();
}

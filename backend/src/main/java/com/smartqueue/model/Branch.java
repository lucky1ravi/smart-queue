package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalTime;

/** A physical location of an organization. Departments, counters, tokens and appointments belong to a branch. */
@Entity @Getter @Setter @NoArgsConstructor
public class Branch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @Column(nullable = false) private String name;
    private String address;
    private String phone;
    private Double latitude;     // optional, used for "nearest branch"
    private Double longitude;
    private LocalTime openTime = LocalTime.of(9, 0);
    private LocalTime closeTime = LocalTime.of(17, 0);
    private boolean active = true;
}

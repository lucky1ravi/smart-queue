package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;

@Entity @Getter @Setter @NoArgsConstructor
public class Counter {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @ManyToOne private Branch branch;
    @Column(nullable = false) private int number;
    private String name;
    /** The department this counter serves; null = serves every department. */
    @ManyToOne private Department department;
    @ManyToOne private AppUser staff;
    private boolean active = true;

    /** A counter is usable only when switched on and staffed by an active account. */
    public boolean isOperational() { return active && staff != null && staff.isActive(); }
}

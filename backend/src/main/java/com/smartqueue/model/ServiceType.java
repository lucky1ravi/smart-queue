package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;

@Entity @Getter @Setter @NoArgsConstructor
public class ServiceType {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Department department;
    @Column(nullable = false) private String name;
    @Column(nullable = false, length = 3) private String prefix = "A";   // token letter(s)
    private int defaultServiceMinutes = 6;     // used until history exists
    private int slotMinutes = 30;              // appointment slot length
    private int slotCapacity = 2;              // appointments per slot
    private boolean active = true;
}

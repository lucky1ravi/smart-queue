package com.smartqueue.model;
import jakarta.persistence.*;
import lombok.*;

@Entity @Getter @Setter @NoArgsConstructor
public class Department {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Organization organization;
    @ManyToOne private Branch branch;
    @Column(nullable = false) private String name;
    private String description;
}

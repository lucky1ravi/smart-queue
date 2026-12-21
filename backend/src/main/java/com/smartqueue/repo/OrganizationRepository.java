package com.smartqueue.repo;
import com.smartqueue.model.Organization;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface OrganizationRepository extends JpaRepository<Organization, Long> {
    List<Organization> findByNameContainingIgnoreCaseOrderByName(String q);
    boolean existsByNameIgnoreCase(String name);
}

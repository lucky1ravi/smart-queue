package com.smartqueue.repo;
import com.smartqueue.model.Branch;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface BranchRepository extends JpaRepository<Branch, Long> {
    List<Branch> findByOrganizationIdOrderByName(Long orgId);
    List<Branch> findByOrganizationIdAndActiveTrueOrderByName(Long orgId);
}

package com.smartqueue.repo;
import com.smartqueue.model.Counter;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface CounterRepository extends JpaRepository<Counter, Long> {
    List<Counter> findByOrganizationIdOrderByNumber(Long orgId);
    Optional<Counter> findByStaffId(Long staffId);
    List<Counter> findByDepartmentId(Long departmentId);
    List<Counter> findByBranchIdOrderByNumber(Long branchId);
}

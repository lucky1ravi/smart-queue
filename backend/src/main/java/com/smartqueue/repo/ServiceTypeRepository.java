package com.smartqueue.repo;
import com.smartqueue.model.ServiceType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ServiceTypeRepository extends JpaRepository<ServiceType, Long> {
    List<ServiceType> findByDepartmentOrganizationIdOrderByName(Long orgId);
    List<ServiceType> findByDepartmentId(Long departmentId);
}

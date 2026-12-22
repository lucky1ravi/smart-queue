package com.smartqueue.repo;
import com.smartqueue.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface UserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByEmailIgnoreCase(String email);
    boolean existsByIdAndActiveTrue(Long id);
    boolean existsByEmailIgnoreCase(String email);
    List<AppUser> findByOrganizationIdAndRole(Long orgId, Role role);
}

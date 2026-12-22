package com.smartqueue.repo;
import com.smartqueue.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.*;
public interface TokenRepository extends JpaRepository<QueueToken, Long> {
    List<QueueToken> findByDepartmentIdAndStatus(Long departmentId, TokenStatus status);
    List<QueueToken> findByOrganizationIdAndStatusIn(Long orgId, Collection<TokenStatus> statuses);
    List<QueueToken> findByOrganizationIdAndCreatedAtBetween(Long orgId, Instant from, Instant to);
    List<QueueToken> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
    List<QueueToken> findByCustomerIdAndStatusIn(Long customerId, Collection<TokenStatus> statuses);
    List<QueueToken> findByCounterIdAndStatusIn(Long counterId, Collection<TokenStatus> statuses);
    List<QueueToken> findByCounterIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(Long counterId, Instant since);
    List<QueueToken> findByBranchIdAndStatusIn(Long branchId, Collection<TokenStatus> statuses);
    List<QueueToken> findByStatusIn(Collection<TokenStatus> statuses);
    List<QueueToken> findByStatusInAndCreatedAtBefore(Collection<TokenStatus> statuses, Instant before);
    long countByServiceIdAndCreatedAtGreaterThanEqual(Long serviceId, Instant since);
    long countByDepartmentIdAndStatus(Long departmentId, TokenStatus status);
    List<QueueToken> findTop200ByServiceIdAndStatusAndCompletedAtAfterOrderByCompletedAtDesc(Long serviceId, TokenStatus s, Instant after);
    List<QueueToken> findTop5000ByStatusAndCompletedAtAfterOrderByCompletedAtDesc(TokenStatus s, Instant after);
    List<QueueToken> findTop5000ByOrganizationIdAndStatusAndCompletedAtAfterOrderByCompletedAtDesc(Long orgId, TokenStatus s, Instant after);
}

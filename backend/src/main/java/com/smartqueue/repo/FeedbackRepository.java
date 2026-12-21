package com.smartqueue.repo;
import com.smartqueue.model.Feedback;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface FeedbackRepository extends JpaRepository<Feedback, Long> {
    List<Feedback> findByOrganizationIdOrderByCreatedAtDesc(Long orgId);
    boolean existsByTokenId(Long tokenId);
    Optional<Feedback> findByTokenId(Long tokenId);
}

package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class FeedbackService {
    private final FeedbackRepository repo;
    private final TokenRepository tokens;
    public FeedbackService(FeedbackRepository repo, TokenRepository tokens) { this.repo = repo; this.tokens = tokens; }

    @Transactional
    public Feedback submit(Long customerId, Long tokenId, int service, int waiting, int staff, String comment) {
        QueueToken t = tokens.findById(tokenId).orElseThrow(() -> ApiException.notFound("Token"));
        if (t.getCustomer() == null || !t.getCustomer().getId().equals(customerId)) throw ApiException.forbidden("Not your token");
        if (t.getStatus() != TokenStatus.COMPLETED) throw ApiException.conflict("You can rate a token after the service is completed");
        if (repo.existsByTokenId(tokenId)) throw ApiException.conflict("Feedback already submitted");
        for (int r : new int[]{service, waiting, staff}) if (r < 1 || r > 5) throw ApiException.bad("Ratings must be between 1 and 5");
        Feedback f = new Feedback();
        f.setOrganization(t.getOrganization()); f.setToken(t); f.setCustomer(t.getCustomer());
        f.setServiceQuality(service); f.setWaitingExperience(waiting); f.setStaffBehaviour(staff);
        f.setComment(comment == null ? null : comment.length() > 1000 ? comment.substring(0, 1000) : comment);
        return repo.save(f);
    }

    public static Map<String, Object> view(Feedback f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.getId()); m.put("tokenCode", f.getToken().getCode()); m.put("service", f.getToken().getService().getName());
        m.put("customer", f.getCustomer() == null ? null : f.getCustomer().getName());
        m.put("serviceQuality", f.getServiceQuality()); m.put("waitingExperience", f.getWaitingExperience());
        m.put("staffBehaviour", f.getStaffBehaviour()); m.put("comment", f.getComment()); m.put("createdAt", f.getCreatedAt());
        return m;
    }
}

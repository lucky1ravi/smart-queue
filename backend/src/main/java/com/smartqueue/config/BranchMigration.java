package com.smartqueue.config;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import jakarta.persistence.EntityManager;
import org.slf4j.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;

/**
 * Upgrades databases created before multi-branch support: every organization that has rows without a branch gets a
 * "Main Branch" and all its departments, counters, tokens and appointments are attached to it. Idempotent.
 */
@Component @Order(0)
public class BranchMigration implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BranchMigration.class);
    private final OrganizationRepository orgs; private final BranchRepository branches; private final EntityManager em; private final TransactionTemplate tx;
    public BranchMigration(OrganizationRepository orgs, BranchRepository branches, EntityManager em, TransactionTemplate tx) {
        this.orgs = orgs; this.branches = branches; this.em = em; this.tx = tx;
    }

    @Override public void run(ApplicationArguments args) {
        tx.executeWithoutResult(st -> {
            for (Organization o : orgs.findAll()) {
                long orphans = (Long) em.createQuery("select count(d) from Department d where d.organization.id = :o and d.branch is null").setParameter("o", o.getId()).getSingleResult()
                        + (Long) em.createQuery("select count(c) from Counter c where c.organization.id = :o and c.branch is null").setParameter("o", o.getId()).getSingleResult();
                if (orphans == 0 && !branches.findByOrganizationIdOrderByName(o.getId()).isEmpty()) continue;
                List<Branch> existing = branches.findByOrganizationIdOrderByName(o.getId());
                Branch b = existing.isEmpty() ? branches.save(defaultBranch(o)) : existing.get(0);
                for (String e : List.of("Department", "Counter", "QueueToken", "Appointment"))
                    em.createQuery("update " + e + " x set x.branch = :b where x.branch is null and x.organization.id = :o").setParameter("b", b).setParameter("o", o.getId()).executeUpdate();
                log.info("Migrated organization '{}' to multi-branch (branch '{}')", o.getName(), b.getName());
            }
        });
    }

    public static Branch defaultBranch(Organization o) {
        Branch b = new Branch(); b.setOrganization(o); b.setName("Main Branch"); b.setAddress(o.getAddress()); b.setPhone(o.getPhone());
        b.setOpenTime(o.getOpenTime()); b.setCloseTime(o.getCloseTime()); return b;
    }
}

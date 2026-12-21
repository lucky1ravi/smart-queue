package com.smartqueue;
import com.smartqueue.config.BranchMigration;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"app.seed-demo=false", "app.ml.enabled=false", "spring.datasource.url=jdbc:h2:mem:migtest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class BranchMigrationTest {
    @Autowired OrganizationRepository orgs; @Autowired BranchRepository branches; @Autowired DepartmentRepository depts;
    @Autowired BranchMigration migration; @Autowired TransactionTemplate tx; @Autowired EntityManager em;

    @Test void legacyDataIsAttachedToAMainBranchAndRerunIsHarmless() {
        Organization o = new Organization(); o.setName("Legacy Org"); o = orgs.save(o);          // pre-branch data: no branch rows
        Department d = new Department(); d.setOrganization(o); d.setName("Old dept"); d = depts.save(d);
        assertNull(depts.findById(d.getId()).orElseThrow().getBranch());
        migration.run(new DefaultApplicationArguments());
        migration.run(new DefaultApplicationArguments());                                         // idempotent
        var bs = branches.findByOrganizationIdOrderByName(o.getId());
        assertEquals(1, bs.size()); assertEquals("Main Branch", bs.get(0).getName());
        assertEquals(bs.get(0).getId(), depts.findById(d.getId()).orElseThrow().getBranch().getId());
    }
}

package com.smartqueue.service;
import com.smartqueue.model.*;
import com.smartqueue.repo.*;
import com.smartqueue.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class AuthService {
    private final UserRepository users;
    private final OrganizationRepository orgs;
    private final BranchRepository branches;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthService(UserRepository users, OrganizationRepository orgs, BranchRepository branches, PasswordEncoder encoder, JwtService jwt) {
        this.users = users; this.orgs = orgs; this.branches = branches; this.encoder = encoder; this.jwt = jwt;
    }

    @Transactional
    public Map<String, Object> registerCustomer(String name, String email, String phone, String password) {
        AppUser u = newUser(name, email, phone, password, Role.CUSTOMER, null);
        return session(u);
    }

    /** Organization self-registration: creates the organization and its first (and owning) admin account. */
    @Transactional
    public Map<String, Object> registerOrganization(String orgName, String type, String address, String phone,
                                                    String adminName, String email, String password) {
        if (orgs.existsByNameIgnoreCase(orgName)) throw ApiException.conflict("An organization with this name already exists");
        Organization o = new Organization();
        o.setName(orgName.trim()); o.setType(type); o.setAddress(address); o.setPhone(phone); o.setContactEmail(email);
        o = orgs.save(o);
        branches.save(com.smartqueue.config.BranchMigration.defaultBranch(o));      // every organization starts with one branch
        AppUser admin = newUser(adminName, email, phone, password, Role.ADMIN, o);
        return session(admin);
    }

    public AppUser newUser(String name, String email, String phone, String password, Role role, Organization org) {
        if (users.existsByEmailIgnoreCase(email)) throw ApiException.conflict("This e-mail is already registered");
        AppUser u = new AppUser();
        u.setName(name.trim()); u.setEmail(email.trim().toLowerCase()); u.setPhone(phone);
        u.setPasswordHash(encoder.encode(password)); u.setRole(role); u.setOrganization(org);
        return users.save(u);
    }

    public Map<String, Object> login(String email, String password) {
        AppUser u = users.findByEmailIgnoreCase(email.trim()).orElse(null);
        if (u == null || !u.isActive() || !encoder.matches(password, u.getPasswordHash()))
            throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED, "Invalid e-mail or password");
        return session(u);
    }

    public Map<String, Object> session(AppUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", jwt.issue(u)); m.put("user", profile(u));
        return m;
    }

    public static Map<String, Object> profile(AppUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId()); m.put("name", u.getName()); m.put("email", u.getEmail()); m.put("phone", u.getPhone());
        m.put("role", u.getRole().name());
        m.put("orgId", u.getOrganization() == null ? null : u.getOrganization().getId());
        m.put("orgName", u.getOrganization() == null ? null : u.getOrganization().getName());
        return m;
    }
}

package com.smartqueue.web;
import com.smartqueue.repo.UserRepository;
import com.smartqueue.security.AuthUser;
import com.smartqueue.service.*;
import com.smartqueue.web.Requests.*;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth; private final UserRepository users;
    public AuthController(AuthService auth, UserRepository users) { this.auth = auth; this.users = users; }

    @PostMapping("/login") Map<String, Object> login(@Valid @RequestBody Login r) { return auth.login(r.email(), r.password()); }

    @PostMapping("/register") Map<String, Object> register(@Valid @RequestBody RegisterCustomer r) {
        return auth.registerCustomer(r.name(), r.email(), r.phone(), r.password());
    }

    @PostMapping("/register-organization") Map<String, Object> registerOrg(@Valid @RequestBody RegisterOrg r) {
        return auth.registerOrganization(r.organizationName(), r.type(), r.address(), r.phone(), r.adminName(), r.email(), r.password());
    }

    @GetMapping("/me") Map<String, Object> me(@AuthenticationPrincipal AuthUser u) {
        return AuthService.profile(users.findById(u.id()).orElseThrow(() -> ApiException.notFound("User")));
    }
}

package com.smartqueue.security;
import com.smartqueue.model.Role;
import java.security.Principal;

/** Authenticated principal carried in the SecurityContext (and the STOMP session). */
public record AuthUser(Long id, String email, Role role, Long orgId) implements Principal {
    @Override public String getName() { return String.valueOf(id); }
}

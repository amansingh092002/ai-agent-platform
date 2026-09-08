package com.aiagent.platform.auth;

import java.util.Collection;
import java.util.Collections;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Spring Security {@link UserDetails} wrapper around {@link User}.
 *
 * <p>{@link #getAuthorities()} is always empty: this system has no platform-level roles or
 * authorities. Every authorization decision is organization-scoped and is made explicitly at
 * the service layer via {@code OrganizationMembershipService.requirePermission}, never by
 * Spring Security's {@code hasRole}/{@code hasAuthority}/{@code @PreAuthorize} machinery. Do
 * not add authorities here as a shortcut for a permission check -- add the check through
 * {@code OrganizationMembershipService} instead, scoped to the relevant organization.
 */
public class AuthenticatedUser implements UserDetails {

    private final User user;

    public AuthenticatedUser(User user) {
        this.user = user;
    }

    public User getUser() {
        return user;
    }

    public UUID getId() {
        return user.getId();
    }

    /** The BIGINT identity used to populate {@code organization_members.user_id} (see {@link User#getNumericId()}). */
    public Long getNumericId() {
        return user.getNumericId();
    }

    /** Phase R1.1: always freshly loaded from the database this request (see {@link
     * CustomUserDetailsService#loadUserById}), never cached in the JWT itself -- promoting or
     * demoting a user takes effect on their very next request, not just their next login. */
    public PlatformRole getPlatformRole() {
        return user.getPlatformRole();
    }

    public boolean isPlatformAdmin() {
        return user.getPlatformRole() == PlatformRole.ADMIN;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return Collections.emptyList();
    }

    @Override
    public String getPassword() {
        return user.getPasswordHash();
    }

    @Override
    public String getUsername() {
        return user.getUsername();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return user.isAccountNonLocked();
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return user.isEnabled();
    }
}

package com.arrowdatatech.adt_production_report.payroll;

import com.arrowdatatech.adt_production_report.role.repository.UserRoleAssignmentRepository;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import java.util.UUID;

/** Payroll is never delegated by permission code; stale role claims are insufficient. */
@Component("payrollAdminAccess")
public class PayrollAdminAccess {
    private final UserRepository users;
    private final UserRoleAssignmentRepository roles;
    public PayrollAdminAccess(UserRepository users, UserRoleAssignmentRepository roles) {
        this.users=users; this.roles=roles;
    }
    public boolean allowed(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() ||
                authentication.getAuthorities().stream().noneMatch(a -> "ROLE_Admin".equals(a.getAuthority()))) return false;
        try { return isActiveAdmin(UUID.fromString(authentication.getName())); }
        catch (IllegalArgumentException ex) { return false; }
    }
    public boolean isActiveAdmin(UUID id) {
        return id != null && users.findById(id).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && u.getDeletedAt()==null).isPresent()
                && roles.findRoleNamesByUserId(id).contains("Admin");
    }
}

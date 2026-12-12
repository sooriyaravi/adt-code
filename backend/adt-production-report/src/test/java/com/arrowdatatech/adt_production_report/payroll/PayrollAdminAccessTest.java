package com.arrowdatatech.adt_production_report.payroll;

import com.arrowdatatech.adt_production_report.role.repository.UserRoleAssignmentRepository;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.attendance.controller.SalaryCreditController;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayrollAdminAccessTest {
    private final UserRepository users=mock(UserRepository.class);
    private final UserRoleAssignmentRepository roles=mock(UserRoleAssignmentRepository.class);
    private final PayrollAdminAccess guard=new PayrollAdminAccess(users,roles);
    private final UUID id=UUID.randomUUID();
    private UsernamePasswordAuthenticationToken token(String... claims) {
        return new UsernamePasswordAuthenticationToken(id.toString(),null,Arrays.stream(claims).map(SimpleGrantedAuthority::new).toList());
    }
    private void active(String... currentRoles) {
        when(users.findById(id)).thenReturn(Optional.of(User.builder().id(id).isActive(true).build()));
        when(roles.findRoleNamesByUserId(id)).thenReturn(List.of(currentRoles));
    }
    @Test void anonymousDenied(){assertFalse(guard.allowed(null));}
    @Test void managerWithEveryPayrollPermissionDenied(){
        active("Manager");
        assertFalse(guard.allowed(token("ROLE_Manager","salary_credit.view","salary_credit.update","payroll_bank.update","payroll_test.create","payroll_test.update")));
        verifyNoInteractions(users,roles);
    }
    @Test void staleAdminTokenDenied(){active("Manager");assertFalse(guard.allowed(token("ROLE_Admin")));}
    @Test void inactiveAdminDenied(){when(users.findById(id)).thenReturn(Optional.of(User.builder().id(id).isActive(false).build()));assertFalse(guard.allowed(token("ROLE_Admin")));}
    @Test void activeAdminAllowed(){active("Admin");assertTrue(guard.allowed(token("ROLE_Admin")));}
    @Test void allControllersRequireCurrentAdmin(){
        for (Class<?> c:List.of(SalaryCreditController.class,PayrollBankController.class,PayrollTestController.class)) {
            assertEquals("hasRole('Admin') and @payrollAdminAccess.allowed(authentication)",c.getAnnotation(PreAuthorize.class).value());
        }
    }
}

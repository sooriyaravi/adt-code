package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.role.repository.PermissionRepository;
import org.springframework.stereotype.Component;
import java.util.Set;

@Component
public class TimeLogCorrectionAccess {
    private final PermissionRepository permissions;
    public TimeLogCorrectionAccess(PermissionRepository permissions) { this.permissions = permissions; }
    public boolean canEdit() {
        boolean admin = SecurityUtils.isAdmin();
        boolean existingViewRole = admin || SecurityUtils.hasRole("Manager") || SecurityUtils.hasRole("Team Leader");
        return allows(admin, existingViewRole, permissions.findPermissionCodesByUserId(SecurityUtils.getCurrentUserId()));
    }
    static boolean allows(boolean admin, boolean existingViewRole, Set<String> codes) {
        return existingViewRole && (admin || codes.contains("timelogs.view_all")) && codes.contains("timelogs.update");
    }
}

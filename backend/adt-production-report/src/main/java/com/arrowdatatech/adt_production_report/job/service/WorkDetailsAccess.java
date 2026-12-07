package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.role.repository.PermissionRepository;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Work Details access is separate from the Production page and its other actions. */
@Component("workDetailsAccess")
public class WorkDetailsAccess {
    public static final String VIEW = "production.view";
    public static final String MANAGE = "production_work_details.manage";
    private final PermissionRepository permissions;

    public WorkDetailsAccess(PermissionRepository permissions) {
        this.permissions = permissions;
    }

    public boolean canView() {
        return allowsView(SecurityUtils.isAdmin(), currentPermissions());
    }

    public boolean canManage() {
        return allowsManage(SecurityUtils.isAdmin(), currentPermissions());
    }

    // Read current effective grants, including direct denials, instead of relying on stale JWT permission claims.
    private Set<String> currentPermissions() {
        return permissions.findPermissionCodesByUserId(SecurityUtils.getCurrentUserId());
    }

    static boolean allowsView(boolean admin, Set<String> codes) {
        return admin || codes.contains(VIEW);
    }

    static boolean allowsManage(boolean admin, Set<String> codes) {
        return allowsView(admin, codes) && codes.contains(MANAGE);
    }
}

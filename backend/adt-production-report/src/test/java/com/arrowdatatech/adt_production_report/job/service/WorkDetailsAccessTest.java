package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.controller.JobController;
import com.arrowdatatech.adt_production_report.job.controller.ProductionPrefixController;
import com.arrowdatatech.adt_production_report.job.controller.ProductionSuffixController;
import com.arrowdatatech.adt_production_report.job.controller.ProductionReportController;
import com.arrowdatatech.adt_production_report.role.repository.PermissionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkDetailsAccessTest {
    private static final String VIEW=WorkDetailsAccess.VIEW, MANAGE=WorkDetailsAccess.MANAGE;

    @Test void actionAccessRequiresBothGrantsExceptExistingAdminProductionVisibility() {
        assertFalse(WorkDetailsAccess.allowsView(false,Set.of()));
        assertFalse(WorkDetailsAccess.allowsManage(false,Set.of()));
        assertTrue(WorkDetailsAccess.allowsView(false,Set.of(VIEW)));
        assertFalse(WorkDetailsAccess.allowsManage(false,Set.of(VIEW)));
        assertFalse(WorkDetailsAccess.allowsView(false,Set.of(MANAGE)));
        assertFalse(WorkDetailsAccess.allowsManage(false,Set.of(MANAGE)));
        assertTrue(WorkDetailsAccess.allowsManage(false,Set.of(VIEW,MANAGE)));
        assertTrue(WorkDetailsAccess.allowsView(true,Set.of()));
        assertFalse(WorkDetailsAccess.allowsManage(true,Set.of()));
        assertTrue(WorkDetailsAccess.allowsManage(true,Set.of(MANAGE)));
    }

    @Test void revocationIsCheckedOnNextRequestWithoutTrustingStalePermissionClaims() {
        var repo=mock(PermissionRepository.class);
        var access=new WorkDetailsAccess(repo);
        UUID user=UUID.randomUUID();
        when(repo.findPermissionCodesByUserId(user)).thenReturn(Set.of(VIEW,MANAGE),Set.of(VIEW),Set.of());
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(user);
            security.when(SecurityUtils::isAdmin).thenReturn(false);
            assertTrue(access.canManage());
            assertFalse(access.canManage());
            assertFalse(access.canView());
        }
        verify(repo,times(3)).findPermissionCodesByUserId(user);
    }

    private static void guard(Class<?> controller,String method,String expression) {
        var m=Arrays.stream(controller.getDeclaredMethods()).filter(x->x.getName().equals(method)).findFirst().orElseThrow();
        assertNotNull(m.getAnnotation(PreAuthorize.class),controller.getSimpleName()+"."+method);
        assertEquals(expression,m.getAnnotation(PreAuthorize.class).value(),method);
    }

    @Test void allWorkDetailsReadsAndActionsHaveTheirOwnMethodSecurity() {
        String read="@workDetailsAccess.canView()", write="@workDetailsAccess.canManage()";
        for(String name:ListHolder.READ) guard(JobController.class,name,read);
        for(String name:ListHolder.WRITE) guard(JobController.class,name,write);
        for(Class<?> c:new Class<?>[]{ProductionPrefixController.class,ProductionSuffixController.class}) {
            guard(c,"list",read);
            for(String name:new String[]{"add","update","delete"}) guard(c,name,write);
        }
        guard(ProductionReportController.class,"download",write);
        // The pre-existing ordinary Production action is not governed by the new grant.
        guard(JobController.class,"updateProductionStatus","hasAnyRole('Admin','Manager','Team Leader')");
    }

    private static class ListHolder {
        static final String[] READ={"getProductionSourceFiles","getProductionPdfDefault","getProductionWorkDetails","getWorkDetailsAccess"};
        static final String[] WRITE={"registerProductionSourceFiles","deleteProductionSourceFiles","saveProductionWorkDetails","createProductionTasks","discardPendingProductionTasks","updateWorkDetailsFileStatus"};
    }
}

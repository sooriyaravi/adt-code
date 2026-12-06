package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitSuffix;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.ArgumentCaptor;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionSuffixServiceTest {
    private ProductionSplitSuffix suffix(String category,String name,String numbering) {
        return new ProductionSplitSuffix(null,category,null,name,numbering,true);
    }
    @Test void normalizesCodeAndUppercasesDisplayName() {
        var value=ProductionSuffixService.validated(suffix("FM"," Pref ","always"));
        assertEquals("pref",value.code());
        assertEquals("PREF",value.name());
        assertEquals("always",value.numbering());
    }
    @Test void invalidCategoriesAndAmbiguousNamesAreRejected() {
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("BODY","Chap","always")));
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("BDM","Chap2","always")));
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("BDM","Chap ter","always")));
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("BDM","Chap","invalid")));
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("FM","FM","always")));
        assertThrows(BadRequestException.class,()->ProductionSuffixService.validated(suffix("FM","FM","repeat")));
    }

    @Test void customPrefixValidationAcceptsCatalogCategory() {
        assertEquals("APP",ProductionSuffixService.validated(suffix("APP","Note","repeat"),true).category());
    }
    @Test void deleteMarksSuffixDeletedEvenWhenAlreadyInactive() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        UUID id=UUID.randomUUID();
        when(jdbc.update(anyString(),eq(id))).thenReturn(1);
        new ProductionSuffixService(jdbc).delete(id);
        ArgumentCaptor<String> sql=ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(),eq(id));
        assertTrue(sql.getValue().contains("active=false, deleted=true"));
        assertTrue(sql.getValue().contains("NOT deleted"));
        assertFalse(sql.getValue().contains("AND active"));
        assertTrue(sql.getValue().contains("NOT (category='FM' AND code='fm')"));
    }
    @Test void missingOrProtectedSuffixCannotBeDeleted() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        assertThrows(BadRequestException.class,()->new ProductionSuffixService(jdbc).delete(UUID.randomUUID()));
    }
    @Test void addCanRestoreDeletedCodeButNotOverwriteInactiveOrActiveCode() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        var service=new ProductionSuffixService(jdbc);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<String>>any(),eq("FM"))).thenReturn(java.util.List.of("FM"));
        when(jdbc.update(anyString(),any(UUID.class),eq("FM"),eq("pref"),eq("PREF"),eq("always"),eq(true))).thenReturn(1,0);
        service.save(null,suffix("FM","Pref","always"));
        assertThrows(BadRequestException.class,()->service.save(null,suffix("FM","Pref","always")));
        ArgumentCaptor<String> sql=ArgumentCaptor.forClass(String.class);
        verify(jdbc,times(2)).update(sql.capture(),any(UUID.class),eq("FM"),eq("pref"),eq("PREF"),eq("always"),eq(true));
        assertTrue(sql.getValue().contains("deleted=false"));
        assertTrue(sql.getValue().endsWith("WHERE production_split_suffixes.deleted"));
    }
}

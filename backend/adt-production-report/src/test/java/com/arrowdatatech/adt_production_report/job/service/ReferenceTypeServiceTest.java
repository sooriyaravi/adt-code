package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReferenceTypeServiceTest {
    @Test void normalizationAndValidation() {
        assertEquals("BK/CH-REF", ReferenceTypeService.normalize("  bk/ch-ref  "));
        for (String invalid : new String[]{null, "", "  ", "-", "X".repeat(51), "A\tB"}) {
            assertThrows(BadRequestException.class, () -> ReferenceTypeService.normalize(invalid));
        }
    }
    @Test void duplicateActiveTypeRejected() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), eq("CUSTOM"))).thenReturn(0);
        assertThrows(BadRequestException.class, () -> new ReferenceTypeService(jdbc).add("custom"));
        verify(jdbc).update(contains("ON CONFLICT (code)"), eq("CUSTOM"));
    }
    @Test void removingTypeOnlyDeactivatesMasterRecord() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), eq("BK/CH-REF"))).thenReturn(1);
        new ReferenceTypeService(jdbc).remove("BK/CH-REF");
        verify(jdbc).update(eq("UPDATE job_reference_types SET active = false WHERE code = ? AND active"), eq("BK/CH-REF"));
    }
}

package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionSourceFileTest {
    @Test void sourceClassificationAcceptsManagedOptionalSuffixes() {
        assertTrue(ProductionAllocationService.validSourceSplit("FM"));
        assertTrue(ProductionAllocationService.validSourceSplit("FM-2"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM-ch12"));
        assertTrue(ProductionAllocationService.validSourceSplit("BKM-ref2"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM-2"));
        assertTrue(ProductionAllocationService.validSourceSplit("APP"));
        assertTrue(ProductionAllocationService.validSourceSplit("FM-copy"));
        assertTrue(ProductionAllocationService.validSourceSplit("FM-pref12"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM-chap1"));
        assertTrue(ProductionAllocationService.validSourceSplit("BKM-app2"));
        assertFalse(ProductionAllocationService.validSourceSplit("FM-copy0"));
        assertFalse(ProductionAllocationService.validSourceSplit("BKM-test name"));
        assertFalse(ProductionAllocationService.validSourceSplit(null));
    }
    @Test void taskDescriptionUsesOriginalImportedOrGeneratedFilenameDirectly() {
        assertEquals("Prelims",ProductionAllocationService.taskDescription("Prelims.pdf","FM",true));
        assertEquals("Chapter01",ProductionAllocationService.taskDescription("Chapter01","BDM-ch1",true));
        assertEquals("BDM_Book-ch1",ProductionAllocationService.taskDescription("BDM_Book-ch1","BDM-ch1",true));
        assertEquals("Legacy_Chapter 1",ProductionAllocationService.taskDescription("Legacy","Chapter 1",false));
    }
    @Test void duplicateNamesAreCheckedForImportedFilesWithoutGeneratedPrefixes() {
        UUID id=UUID.randomUUID();
        Map<UUID,String> names=Map.of(id,"Chapter01");
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateSourceName("chapter01",UUID.randomUUID(),names));
        assertDoesNotThrow(()->ProductionAllocationService.validateSourceName("Chapter01",id,names));
    }
    @Test void sourceMetadataDoesNotChangeExistingPendingTaskConflictSnapshots() {
        var store=new ProductionDraftStore(mock(org.springframework.jdbc.core.JdbcTemplate.class),
            new com.fasterxml.jackson.databind.ObjectMapper(),
            mock(com.arrowdatatech.adt_production_report.user.repository.UserRepository.class));
        var row=ProductionWorkDetailResponse.builder().assignmentId(UUID.randomUUID()).draft(true).build();
        var before=store.snapshot(row);
        row.setSourceFileId(UUID.randomUUID());row.setSourceFileName("Book");row.setSourcePageCount(600);row.setImportedFile(true);
        assertEquals(before,store.snapshot(row));
    }
    @Test void bareBodyMatterCanBePreparedAndPublished() {
        assertTrue(ProductionAllocationService.validPreparationSplit("BDM"));
        assertTrue(ProductionAllocationService.validPreparationSplit("FM"));
        assertFalse(ProductionAllocationService.validPreparationSplit("Unknown"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM-2"));
        assertTrue(ProductionAllocationService.validSourceSplit("APP"));
        assertTrue(ProductionAllocationService.validSourceSplit("BDM-chap1"));
    }
}

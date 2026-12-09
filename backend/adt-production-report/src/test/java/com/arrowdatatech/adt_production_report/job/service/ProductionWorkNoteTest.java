package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ProductionWorkNoteTest {
    @Test void validatesRevisionAndPreservesMultilineOrEmptyContent() {
        assertDoesNotThrow(()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("one\ntwo",0L),0));
        assertDoesNotThrow(()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("",2L),2));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("stale",1L),2));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("x".repeat(10001),0L),0));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("a\0b",0L),0));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change(null,0L),0));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateNote(new ProductionWorkNote.Change("text",null),0));
    }
    @Test void distinguishesRecordsAndKeepsLegacyIdentityAcrossAssignmentIdReplacement() {
        var record=ProductionWorkDetailResponse.builder().draft(true).assignmentId(UUID.randomUUID()).build();
        var second=record.toBuilder().assignmentId(UUID.randomUUID()).build();
        assertNotEquals(ProductionDraftStore.noteKey(record),ProductionDraftStore.noteKey(second));
        assertEquals(ProductionDraftStore.noteKey(record),ProductionDraftStore.noteKey(record.toBuilder().taskCreated(true).grouped(true).build()));
        var legacy=ProductionWorkDetailResponse.builder().assignmentId(UUID.randomUUID()).taskId(UUID.randomUUID()).employeeId(UUID.randomUUID()).build();
        assertEquals(ProductionDraftStore.noteKey(legacy),ProductionDraftStore.noteKey(legacy.toBuilder().assignmentId(UUID.randomUUID()).build()));
        assertNotEquals(ProductionDraftStore.noteKey(legacy),ProductionDraftStore.noteKey(legacy.toBuilder().employeeId(UUID.randomUUID()).build()));
    }
}

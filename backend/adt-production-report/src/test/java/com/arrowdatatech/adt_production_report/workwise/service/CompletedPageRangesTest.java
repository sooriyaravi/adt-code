package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CompletedPageRangesTest {
    private final int[] bounds = {1,100};
    @Test void parsesKnownAllocation() {
        assertArrayEquals(bounds, CompletedPageRanges.bounds("1 - 100", 200));
        assertArrayEquals(new int[]{1,200}, CompletedPageRanges.bounds("All Pages", 200));
        assertNull(CompletedPageRanges.bounds("unknown", 200));
    }
    @Test void storesExactNonContiguousRanges() {
        assertEquals("1-20, 25-30", CompletedPageRanges.append(null, "1-20, 25-30", 26, bounds));
        assertEquals("1-20, 21-24, 25-30", CompletedPageRanges.append("1-20, 25-30", "21-24", 4, bounds));
        assertEquals("1", CompletedPageRanges.append(null, "1", 1, bounds));
    }
    @Test void leavesLegacyUnknownPagesUnknown() {
        assertEquals("1-20", CompletedPageRanges.append("1-20", null, 5, bounds));
    }
    @Test void rejectsInvalidRanges() {
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append("1-20", "15-25", 11, bounds));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append(null, "99-101", 3, bounds));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append(null, "1-20", 19, bounds));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append(null, "20-1", 20, bounds));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append(null, "1-5, 4-8", 10, bounds));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.append(null, "1", 1, null));
    }
    @Test void fillsEntireKnownAllocationAtFinish() {
        assertEquals("21-24", CompletedPageRanges.completeAllocation(null, 4, 4, new int[]{21,24}, true));
        assertEquals("21-24", CompletedPageRanges.completeAllocation("21-22", 4, 4, new int[]{21,24}, true));
        assertEquals("1-100", CompletedPageRanges.completeAllocation(null, 100, 100, bounds, true));
        assertEquals("5", CompletedPageRanges.completeAllocation(null, 1, 1, new int[]{5,5}, true));
        assertEquals("1-20, 21-100", CompletedPageRanges.completeAllocation("1-20, 21-100", 100, 100, bounds, true));
    }
    @Test void preservesPartialAndUnknownRanges() {
        assertNull(CompletedPageRanges.completeAllocation(null, 100, 20, bounds, false));
        assertEquals("1-20", CompletedPageRanges.completeAllocation("1-20", 100, 30, bounds, false));
        assertNull(CompletedPageRanges.completeAllocation(null, 100, 100, bounds, false));
        assertNull(CompletedPageRanges.completeAllocation(null, 50, 50, bounds, true));
        assertNull(CompletedPageRanges.completeAllocation(null, 100, 100, null, true));
        assertNull(CompletedPageRanges.completeAllocation(null, null, 100, bounds, true));
        assertEquals("101-102", CompletedPageRanges.completeAllocation("101-102", 100, 100, bounds, true));
        assertNull(CompletedPageRanges.completeAllocation(null, 100, 101, bounds, true));
    }
    @Test void validatesSessionPageCounts() {
        assertEquals(4, CompletedPageRanges.totalAfterSession(4, 0, 4));
        assertEquals(4, CompletedPageRanges.totalAfterSession(4, 2, 2));
        assertEquals(2, CompletedPageRanges.totalAfterSession(4, 2, 0));
        assertEquals(5, CompletedPageRanges.totalAfterSession(4, 5, 0));
        assertEquals(5, CompletedPageRanges.totalAfterSession(null, 2, 3));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.totalAfterSession(4, 2, 3));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.totalAfterSession(4, 2, -1));
        assertThrows(BadRequestException.class, () -> CompletedPageRanges.totalAfterSession(null, Integer.MAX_VALUE, 1));
    }
}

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
}

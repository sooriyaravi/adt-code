package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionDisplayOrderTest {
    @Test void exactJobRecordPermutationRequired() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),other=UUID.randomUUID();
        var actual=List.of(a,b);
        assertDoesNotThrow(()->ProductionAllocationService.validateDisplayOrder(List.of(b,a),actual));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateDisplayOrder(List.of(a,a),actual));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateDisplayOrder(List.of(a,other),actual));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateDisplayOrder(List.of(a),actual));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateDisplayOrder(Arrays.asList(a,null),actual));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateDisplayOrder(null,actual));
        assertDoesNotThrow(()->ProductionAllocationService.validateDisplayOrder(List.of(),List.of()));
    }
}

package com.arrowdatatech.adt_production_report.job.service;
import org.junit.jupiter.api.Test;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import static org.junit.jupiter.api.Assertions.*;
class ProductionHandoverPagesTest {
    @Test void transfersOnlyTheConfirmedTail() {
        var p=ProductionHandoverPages.validate("1-100",100,100,40,"1-20",41,100);
        assertEquals(100,p.original());assertEquals(40,p.completed());assertEquals(60,p.remaining());assertEquals("41-100",p.remainingRange());
    }
    @Test void supportsZeroProgressAndRepeatedHandover() {
        assertEquals(100,ProductionHandoverPages.validate("1-100",100,100,0,null,1,100).remaining());
        assertEquals(20,ProductionHandoverPages.validate("41-100",100,60,40,"41-80",81,100).remaining());
    }
    @Test void rejectsAmbiguousOrOverlappingTransfer() {
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.validate("1-100",100,100,40,null,40,100));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.validate("1-100",100,100,40,"60-70",41,100));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.validate("1-100",100,100,40,"1-20,10-30",41,100));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.validate("1-100",100,90,40,null,41,100));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.validate("1-100",100,100,100,null,101,100));
    }
}

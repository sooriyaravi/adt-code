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
    @Test void splitsRemainderWithoutGapsOrOverlap() {
        var p=ProductionHandoverPages.validate("1-101",101,101,40,"1-40",41,101);
        var split=ProductionHandoverPages.split(p,2,41);
        assertEquals(31,split.get(0).remaining());assertEquals("41-71",split.get(0).remainingRange());
        assertEquals(30,split.get(1).remaining());assertEquals("72-101",split.get(1).remainingRange());
        assertEquals(61,split.stream().mapToInt(ProductionHandoverPages.Partition::remaining).sum());
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.split(p,62,41));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.split(p,0,41));
    }
    @Test void shareKeepsOriginalWorkerAndOnlyAllocatesTail() {
        var p=ProductionHandoverPages.validate("1-100",100,100,40,"1-40",41,100);
        var share=ProductionHandoverPages.share(p,30,41,100);
        assertEquals(70,share.retained());assertEquals("1-70",share.retainedRange());
        assertEquals(71,share.transferStart());assertEquals("71-100",share.transferred().remainingRange());
        var split=ProductionHandoverPages.split(share.transferred(),2,share.transferStart());
        assertEquals("71-85",split.get(0).remainingRange());assertEquals("86-100",split.get(1).remainingRange());
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.share(p,60,41,100));
        assertThrows(BadRequestException.class,()->ProductionHandoverPages.share(p,0,41,100));
    }
}

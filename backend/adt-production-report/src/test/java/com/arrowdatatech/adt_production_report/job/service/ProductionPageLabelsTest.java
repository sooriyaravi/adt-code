package com.arrowdatatech.adt_production_report.job.service;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ProductionPageLabelsTest {
    @Test void knownSequencesAndCounts() {
        String[][] pairs={{"i","x"},{"A-1","A-10"},{"001","010"},{"2.1","2.10"},{"1a","1j"},{"S101","S110"}};
        for(var p:pairs){var n=ProductionPageLabels.ordinals(p[0],p[1]);assertNotNull(n);assertEquals(10,n[1]-n[0]+1);assertTrue(ProductionPageLabels.valid(p[0],p[1],n[0],n[1],200));}
        assertArrayEquals(new Integer[]{1,5},ProductionPageLabels.ordinals("A","E"));
    }
    @Test void rejectsMixedSequencesAndIncorrectOrdinals() {
        assertNull(ProductionPageLabels.ordinals("i","20"));assertNull(ProductionPageLabels.ordinals("A-1","B-10"));
        assertFalse(ProductionPageLabels.valid("i","x",1,11,200));assertFalse(ProductionPageLabels.valid("1","201",1,201,200));
        assertArrayEquals(new String[]{"A-1","A-10"},ProductionPageLabels.splitRange("A-1 - A-10"));
    }
    @Test void printedNumericOffsetsAreAllowedForRegisteredSourcesOnly() {
        assertTrue(ProductionPageLabels.valid("101","150",101,150,50,true));
        assertFalse(ProductionPageLabels.valid("101","151",101,151,50,true));
        assertFalse(ProductionPageLabels.valid("101","150",101,150,50));
    }
}

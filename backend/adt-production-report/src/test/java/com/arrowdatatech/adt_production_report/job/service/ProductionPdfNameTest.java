package com.arrowdatatech.adt_production_report.job.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;

class ProductionPdfNameTest {
    @Test void taskScopeUsesEntireSavedFileArticleWithoutAppendingSplit() {
        assertEquals("BDM_mdr_992055",ProductionAllocationService.taskScope("BDM_mdr_992055","BDM"));
        assertEquals("BDM_mdr_992056-ch1",ProductionAllocationService.taskScope("BDM_mdr_992056-ch1","BDM-ch1"));
        assertEquals("custom - file - name",ProductionAllocationService.taskScope("custom - file - name","FM"));
        assertEquals("x".repeat(200),ProductionAllocationService.taskScope("x".repeat(200),"FM"));
        assertThrows(com.arrowdatatech.adt_production_report.common.exception.BadRequestException.class,()->ProductionAllocationService.taskScope("x".repeat(201),"FM"));
        assertEquals("FM",ProductionAllocationService.taskScope(null,"FM"));
    }
    @Test void stripsOnlyTrailingPdfExtensions() {
        assertEquals("Book.v2",ProductionAllocationService.normalizePdfName("  Book.v2.PDF  "));
        assertEquals("Book",ProductionAllocationService.normalizePdfName("Book.pdf.pdf"));
        assertEquals("Book.pdf.notes",ProductionAllocationService.normalizePdfName("Book.pdf.notes"));
    }
    @Test void buildsTaskDescriptionWithSavedPdfNameAndSplit() {
        assertEquals("BM0752_Chapter 1",ProductionAllocationService.taskDescription(" BM0752.PDF ","Chapter 1"));
        assertEquals("BM0752_F/M",ProductionAllocationService.taskDescription("BM0752","F/M"));
        assertEquals("Chapter 1",ProductionAllocationService.taskDescription(null,"Chapter 1"));
    }
    @Test void generatedFileArticleDescriptionIsNotAppendedTwice() {
        assertEquals("FM_BM0752",ProductionAllocationService.taskDescription("FM_BM0752","FM"));
        assertEquals("BDM_BM0752-ch2",ProductionAllocationService.taskDescription("BDM_BM0752-ch2","BDM-ch2"));
        assertEquals("BKM_BM0752-ref2",ProductionAllocationService.taskDescription("BKM_BM0752-ref2","BKM-ref2"));
        assertEquals("BKM_BM0752-index",ProductionAllocationService.taskDescription("BKM_BM0752-index","BKM-index"));
    }
    @Test void savedDefaultUsesBaseWithoutPrefixAndSuffix() {
        assertEquals("Book-ch1",ProductionAllocationService.articleBase("BDM_Book-ch1-ch2","BDM-ch2"));
        assertEquals("Book",ProductionAllocationService.articleBase("FM_Book","FM"));
        assertEquals("Book",ProductionAllocationService.articleBase("BKM_Book-index10","BKM-index10"));
        assertEquals("Legacy",ProductionAllocationService.articleBase("Legacy","Chapter 1"));
        assertNull(ProductionAllocationService.articleBase(null,"FM"));
    }
    @Test void duplicateGeneratedNamesAreRejectedButTheSameRecordCanBeSaved() {
        var id=java.util.UUID.randomUUID();
        var names=java.util.Map.of(id,"BDM_Book-ch1");
        assertDoesNotThrow(()->ProductionAllocationService.validateArticleName("BDM-ch1","BDM_Book-ch1",id,names));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateArticleName("BDM-ch1","BDM_book-ch1",null,names));
        assertDoesNotThrow(()->ProductionAllocationService.validateArticleName("BDM-ch2","BDM_Book-ch2",null,names));
    }
    @Test void uppercaseSuffixPreservesBaseAndOldCustomSuffixes() {
        assertEquals("MyBook-ref",ProductionAllocationService.articleBase("WD_MyBook-ref-NOTE2","WD-note2"));
        assertEquals("WD_MyBook-ref-NOTE-2",ProductionAllocationService.canonicalArticleName("WD_MyBook-ref-note2","WD-note2"));
        assertEquals("BDM_MyBook-CH-1",ProductionAllocationService.canonicalArticleName("MyBook","BDM-ch1"));
        assertEquals("WD_MyBook-ref-NOTE2",ProductionAllocationService.taskScope("WD_MyBook-ref-NOTE2","WD-note2"));
    }
    @Test void hyphenatedSuffixRoundTripsWithoutDuplicatingFileName() {
        assertEquals("Book",ProductionAllocationService.articleBase("BDM_Book-CH-1","BDM-ch1"));
        assertEquals("Book",ProductionAllocationService.articleBase("BDM_Book-CH1","BDM-ch1"));
        assertEquals("Book",ProductionAllocationService.cleanArticleDefault("BDM_Book-CH-1"));
        assertEquals("Book-CH-1",ProductionAllocationService.cleanArticleDefault("Book-CH-1"));
        assertEquals("BDM_Book-CH",ProductionAllocationService.canonicalArticleName("Book","BDM-ch"));
        assertEquals("BDM_Book-CH-1",ProductionAllocationService.canonicalArticleName("BDM_Book-CH-1","BDM-ch1"));
        assertEquals("BDM_Book-CH-1",ProductionAllocationService.taskDescription("BDM_Book-CH-1","BDM-ch1"));
        assertEquals("WD_Book-NOTE-12",ProductionAllocationService.canonicalArticleName("WD_Book-NOTE12","WD-note12"));
    }
    @Test void supportsEmptyAndRejectsOversize() {
        assertNull(ProductionAllocationService.normalizePdfName(""));
        assertNull(ProductionAllocationService.normalizePdfName(null));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.normalizePdfName("a".repeat(256)));
    }
    @Test void numberedPlainSplitsKeepBaseAndExactTaskDescription() {
        for (String prefix : java.util.List.of("FM","BDM","BKM")) {
            for (String suffix : java.util.List.of("2","9","10")) {
                String split=prefix+"-"+suffix, name=prefix+"_Book-"+suffix;
                assertEquals("Book",ProductionAllocationService.articleBase(name,split));
                assertEquals(name,ProductionAllocationService.taskDescription(name,split));
                assertThrows(BadRequestException.class,()->ProductionAllocationService.validateArticleName(split,name,null,java.util.Map.of(java.util.UUID.randomUUID(),name)));
            }
        }
        assertEquals("Book",ProductionAllocationService.articleBase("FM_Book-copy1","FM-copy1"));
        assertEquals("Book",ProductionAllocationService.articleBase("BKM_Book-gloss12","BKM-gloss12"));
        assertEquals("FM_Book-copy2",ProductionAllocationService.taskDescription("FM_Book-copy2","FM-copy2"));
        assertEquals("BKM_Book-GLOSS-12",ProductionAllocationService.canonicalArticleName("Book","BKM-gloss12"));
        assertEquals("Book-7",ProductionAllocationService.articleBase("FM_Book-7-2","FM-2"));
    }
    @Test void recoversOldDefaultsWithoutInheritingPreviousPrefixOrSuffix() {
        for(String name:java.util.List.of("57676","BDM_57676-ch2","BKM_BDM_57676-ch2-ref","FM_BKM_BDM_57676-ch2-ref","bkm_BDM_57676-ch2-INDEX2.PDF"))
            assertEquals("57676",ProductionAllocationService.cleanArticleDefault(name));
        for(String base:java.util.List.of("Book-7","Book-ch1","Book-index","Book.pdf.notes"))
            assertEquals(base,ProductionAllocationService.cleanArticleDefault(base));
        assertNull(ProductionAllocationService.cleanArticleDefault("FM_"));
    }
    @Test void canonicalizesNewAndEditedFileArticlesForTheirOwnSplit() {
        assertEquals("BKM_57676-REF",ProductionAllocationService.canonicalArticleName("BKM_BDM_57676-ch2-ref","BKM-ref"));
        assertEquals("BKM_57676-REF",ProductionAllocationService.canonicalArticleName("BDM_57676-ch2","BKM-ref"));
        assertEquals("BDM_57676-CH-3",ProductionAllocationService.canonicalArticleName("BDM_57676-ref2","BDM-ch3"));
        assertEquals("FM_57676",ProductionAllocationService.canonicalArticleName("BKM_57676-ref2","FM"));
        assertEquals("FM_Book-7-2",ProductionAllocationService.canonicalArticleName("FM_Book-7-2","FM-2"));
        assertEquals("Legacy",ProductionAllocationService.canonicalArticleName("Legacy","Chapter 1"));
        assertNull(ProductionAllocationService.canonicalArticleName("FM_","FM"));
        assertEquals("57676",ProductionAllocationService.articleBase("BKM_BDM_57676-ch2-ref","BKM-ref"));
        assertEquals("57676",ProductionAllocationService.articleBase("BDM_57676-ref2","BDM-ch3"));
        assertEquals("BKM_57676-REF",ProductionAllocationService.taskDescription(ProductionAllocationService.canonicalArticleName("BDM_57676-ch2","BKM-ref"),"BKM-ref"));
    }
}

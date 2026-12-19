package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.JobResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionReportServiceTest {
    private static final UUID JOB=UUID.randomUUID(),SOURCE_A=UUID.randomUUID(),SOURCE_B=UUID.randomUUID(),EMP_A=UUID.randomUUID(),EMP_B=UUID.randomUUID(),PROCESS=UUID.randomUUID();
    private static final LocalDate DATE=LocalDate.of(2026,12,4);
    private static JobResponse book() {
        return JobResponse.builder().id(JOB).jobIdCode("BM0752").clientName("Client A").projectName("Project A")
            .workflowName("EPUB").receiveDate(DATE).xmlIsbn("0012345678901").titleName("Sample Book").pageCount(600).pdfInputType("Native").complexity("Simple").build();
    }
    private static ProductionWorkDetailResponse row(UUID source,String label,String name,Integer start,Integer end) {
        return ProductionWorkDetailResponse.builder().draft(true).assignmentId(UUID.randomUUID()).sourceFileId(source)
            .chapterArticleBatch(label).pdfName(name).isbn("0012345678901").draftStartPage(start).draftEndPage(end)
            .employeeIds(List.of(EMP_A,EMP_B)).employeeNames(Map.of(EMP_A,"Employee A"))
            .processId(PROCESS).taskCreatorId(EMP_A).assignedDate(DATE).status("Pending").build();
    }
    private static ProductionReportService.ReportData sample() {
        return ProductionReportService.reportData(book(),List.of(row(SOURCE_B,"BKM-ref","References",1,10),row(SOURCE_A,"BDM-chap1","BDM_Book-chap1",21,null),row(SOURCE_A,"FM","FM_Book",1,20)),
            List.of(new ProductionSourceFile(SOURCE_A,"Book",600),new ProductionSourceFile(SOURCE_B,"References",10)),Map.of(EMP_B,"Employee B",EMP_A,"Employee A"),Map.of(PROCESS,"Tagging"),"Report User",ZonedDateTime.parse("2026-12-04T14:30:00+05:30[Asia/Kolkata]"));
    }
    @Test void parentCountIsIndependentOfIncompleteRanges() {
        var data=sample();assertEquals(3,data.rows().size());assertEquals(600L,data.pages());
        assertEquals("FM",data.rows().get(0)[1]);assertEquals("BDM",data.rows().get(1)[1]);assertEquals("BKM",data.rows().get(2)[1]);
        assertNull(data.rows().get(1)[5]);assertNull(data.rows().get(1)[6]);
        assertEquals("Employee A | Employee B",data.rows().get(0)[7]);assertEquals("Tagging",data.rows().get(0)[8]);assertEquals("",data.rows().get(0)[9]);
        assertEquals("Employee A",data.rows().get(0)[10]);assertEquals("",data.rows().get(0)[13]);assertEquals("",data.rows().get(0)[14]);assertEquals("PENDING",data.rows().get(0)[15]);assertEquals("Not Created",data.rows().get(0)[16]);
        assertEquals("0012345678901",data.summary()[5]);
    }
    @Test void customDisplayOrderOverridesSourceAndPageSorting() {
        var first=row(SOURCE_A,"FM","FM_Book",1,20).toBuilder().displayOrder(1).build();
        var second=row(SOURCE_B,"BKM-ref","References",1,10).toBuilder().displayOrder(0).build();
        var newRow=row(SOURCE_A,"BDM-chap1","Chapter",21,30);
        var data=ProductionReportService.reportData(book(),List.of(first,newRow,second),
            List.of(new ProductionSourceFile(SOURCE_A,"Book",600),new ProductionSourceFile(SOURCE_B,"References",10)),Map.of(),Map.of());
        assertEquals("References",data.rows().get(0)[3]);
        assertEquals("FM_Book",data.rows().get(1)[3]);
        assertEquals("Chapter",data.rows().get(2)[3]);
    }
    @Test void workDetailsIsbnAlwaysUsesParentProductionRecord() {
        var legacy=row(SOURCE_A,"FM","FM_Book",1,20).toBuilder().isbn("OLD-ROW-ISBN").build();
        var missing=legacy.toBuilder().isbn(null).build();
        var data=ProductionReportService.reportData(book(),List.of(legacy,missing),List.of(),Map.of(),Map.of());
        assertEquals("0012345678901",data.rows().get(0)[2]);
        assertEquals("0012345678901",data.rows().get(1)[2]);
        var noIsbn=JobResponse.builder().id(JOB).jobIdCode("BM0752").pageCount(600).build();
        assertNull(ProductionReportService.reportData(noIsbn,List.of(legacy),List.of(),Map.of(),Map.of()).rows().get(0)[2]);
        assertEquals("OLD-ROW-ISBN",legacy.getIsbn());
    }
    @Test void timestampsAreIncludedInBothReportsWithoutInventingHistoricalTimes() throws Exception {
        var r=row(SOURCE_A,"FM","FM_Book",1,20).toBuilder().status("Completed")
            .assignedAt(java.time.OffsetDateTime.parse("2026-12-04T05:01:24Z"))
            .workwiseStartedAt(java.time.OffsetDateTime.parse("2026-12-03T03:45:20Z"))
            .workwiseEndedAt(java.time.OffsetDateTime.parse("2026-12-04T06:12:35Z")).build();
        var data=ProductionReportService.reportData(book(),List.of(r),List.of(),Map.of(),Map.of());
        assertEquals(DATE,data.rows().get(0)[11]);
        assertEquals("03-Dec-2026 09:15:20",data.rows().get(0)[13]);
        assertEquals("04-Dec-2026 11:42:35",data.rows().get(0)[14]);
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var sheet=wb.getSheetAt(0);
            assertEquals("Assigned Date",sheet.getRow(11).getCell(11).getStringCellValue());
            assertEquals("Complete Time",sheet.getRow(10).getCell(13).getStringCellValue());
            assertEquals("Start Time",sheet.getRow(11).getCell(13).getStringCellValue());
            assertEquals("End Time",sheet.getRow(11).getCell(14).getStringCellValue());
            assertTrue(DateUtil.isCellDateFormatted(sheet.getRow(12).getCell(11)));
            assertEquals(DATE.atStartOfDay(),sheet.getRow(12).getCell(11).getLocalDateTimeCellValue());
            assertEquals("03-Dec-2026 09:15:20",sheet.getRow(12).getCell(13).getStringCellValue());
            assertEquals("04-Dec-2026 11:42:35",sheet.getRow(12).getCell(14).getStringCellValue());
        }
        PdfReader reader=new PdfReader(ProductionReportService.pdf(data));
        try {
            String text=PdfTextExtractor.getTextFromPage(reader,1);
            assertFalse(text.contains("10:31:24"));assertTrue(text.contains("09:15:20"));assertTrue(text.contains("11:42:35"));
        } finally {reader.close();}
        var historical=r.toBuilder().assignedAt(null).workwiseStartedAt(null).workwiseEndedAt(null).build();
        assertEquals(DATE,ProductionReportService.reportData(book(),List.of(historical),List.of(),Map.of(),Map.of()).rows().get(0)[11]);
        assertEquals("",ProductionReportService.workwiseTime(historical,historical.getWorkwiseEndedAt()));
    }
    @Test void runningRecordExportsRealStartAndNoCompletion() {
        var r=row(SOURCE_A,"FM","FM_Book",1,20).toBuilder().status("In Progress")
            .workwiseStartedAt(java.time.OffsetDateTime.parse("2026-12-03T03:45:20Z")).build();
        var data=ProductionReportService.reportData(book(),List.of(r),List.of(),Map.of(),Map.of());
        assertEquals("03-Dec-2026 09:15:20",data.rows().get(0)[13]);
        assertEquals("",data.rows().get(0)[14]);
    }
    @Test void noteIsExportedAsPlainMultilineText() throws Exception {
        String content="Page 15: figure missing.\nPage 18: verify equation.";
        var r=row(SOURCE_A,"FM","FM_Book",1,20).toBuilder()
            .note(new com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote(content,1,"Editor",java.time.OffsetDateTime.now())).build();
        var data=ProductionReportService.reportData(book(),List.of(r),List.of(),Map.of(),Map.of());
        assertEquals(content,data.rows().get(0)[17]);
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var sheet=wb.getSheetAt(0);assertEquals("Note",sheet.getRow(11).getCell(17).getStringCellValue());
            assertEquals(content,sheet.getRow(12).getCell(17).getStringCellValue());
        }
        var pdf=new PdfReader(ProductionReportService.pdf(data));
        try {String text=PdfTextExtractor.getTextFromPage(pdf,1);assertTrue(text.contains("Note"));assertTrue(text.contains("figure"));assertTrue(text.contains("missing."));assertTrue(text.contains("verify"));assertTrue(text.contains("equation."));}finally{pdf.close();}
    }
    @Test void legacyWholeBookAndMultiBookRemainAccurate() {
        var whole=ProductionWorkDetailResponse.builder().assignedPagesStr("All Pages").taskCreated(true).status("Completed").build();
        assertNull(ProductionReportService.total(whole,600));
        assertNull(ProductionReportService.total(whole.toBuilder().multiJob(true).build(),600));
        var pending=whole.toBuilder().pendingTaskChanges(true).draftStartPage(11).draftEndPage(20).build();
        assertEquals(10,ProductionReportService.total(pending,600));assertEquals("FINISH",ProductionReportService.status(whole.getStatus()));
    }
    @Test void xlsxContainsRealNumbersDatesAndTextIsbn() throws Exception {
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(sample())))) {
            var s=wb.getSheet("Work Details");assertNotNull(s);
            assertEquals("ARROW DATA TECH",s.getRow(0).getCell(3).getStringCellValue());
            assertEquals("Book Production & Allocation Report",s.getRow(1).getCell(3).getStringCellValue());
            assertEquals("Job ID: BM0752",s.getRow(2).getCell(3).getStringCellValue());
            assertEquals("Generated on: 04-Dec-2026 14:30 IST",s.getRow(2).getCell(9).getStringCellValue());
            assertEquals("Generated by: Report User",s.getRow(3).getCell(0).getStringCellValue());
            assertEquals("QC / VALID Employee",s.getRow(11).getCell(9).getStringCellValue());
            assertEquals(1,wb.getAllPictures().size());
            assertEquals("0012345678901",s.getRow(12).getCell(2).getStringCellValue());
            assertEquals(CellType.NUMERIC,s.getRow(12).getCell(4).getCellType());assertEquals(20d,s.getRow(12).getCell(6).getNumericCellValue());
            assertTrue(DateUtil.isCellDateFormatted(s.getRow(12).getCell(11)));assertEquals(DATE,s.getRow(12).getCell(11).getLocalDateTimeCellValue().toLocalDate());
            assertEquals("Employee A | Employee B",s.getRow(12).getCell(7).getStringCellValue());
            assertEquals(CellType.NUMERIC,s.getRow(15).getCell(6).getCellType());assertEquals(600d,s.getRow(15).getCell(6).getNumericCellValue());assertNotNull(s.getPaneInformation());assertTrue(s.getPaneInformation().isFreezePane());
        }
    }
    @Test void pdfRepeatsColumnHeadersAndContainsEveryRecord() throws Exception {
        List<ProductionWorkDetailResponse> many=new ArrayList<>();
        for(int i=1;i<=120;i++)many.add(row(SOURCE_A,"BDM-chap"+i,"FILE-"+i+"-END",i,i));
        var data=ProductionReportService.reportData(book(),many,List.of(new ProductionSourceFile(SOURCE_A,"Book",600)),Map.of(),Map.of());
        PdfReader reader=new PdfReader(ProductionReportService.pdf(data));
        try {
            assertTrue(reader.getNumberOfPages()>1);StringBuilder text=new StringBuilder();
            for(int i=1;i<=reader.getNumberOfPages();i++){String page=PdfTextExtractor.getTextFromPage(reader,i);text.append(page).append('\n');assertTrue(page.contains("File/Article"));assertTrue(page.contains("Complete Time"));assertTrue(page.contains("Start Time"));assertTrue(page.contains("End Time"));assertTrue(page.contains("Page "+i+" of "+reader.getNumberOfPages()));}
            assertTrue(text.toString().contains("FILE-1-END"));assertTrue(text.toString().contains("FILE-120-END"));assertTrue(text.toString().contains("Total Page Count"));assertEquals(600L,data.pages());
        } finally {reader.close();}
    }
    @Test void exportReadsExistingRecordsOnlyAndReturnsDownloadableFile() {
        var jobs=mock(JobService.class);var allocations=mock(ProductionAllocationService.class);var groups=mock(ProductionGroupStore.class);
        when(jobs.getJobById(JOB)).thenReturn(book());when(allocations.getWorkDetails(JOB)).thenReturn(List.of());when(allocations.getSourceFiles(JOB)).thenReturn(List.of());
        when(groups.employeeNames(anyList())).thenReturn(Map.of(EMP_A,"Report User"));when(groups.processNames(anyList())).thenReturn(Map.of());
        var service=new ProductionReportService(jobs,allocations,groups);
        assertThrows(BadRequestException.class,()->service.export(JOB,"csv",EMP_A));
        var pdf=service.export(JOB,"pdf",EMP_A);assertEquals("BM0752_0012345678901_Book_Production_Report.pdf",pdf.filename());assertEquals("application/pdf",pdf.contentType());
        assertTrue(new String(Base64.getDecoder().decode(pdf.base64()),0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF"));
        verify(groups).employeeNames(List.of(EMP_A));verify(jobs).getJobById(JOB);verify(allocations).getWorkDetails(JOB);verify(allocations).getSourceFiles(JOB);verifyNoMoreInteractions(jobs,allocations);
    }
    @Test void qcNamesFollowProductionProcessRuleAndCurrentSelections() {
        var r=row(SOURCE_A,"BDM-chap1","Book-chap1",1,20);
        var employees=Map.of(EMP_A,"Employee A",EMP_B,"Employee B");
        assertEquals("Employee A | Employee B",ProductionReportService.qcNames(r,employees,Map.of(PROCESS,"OCR - Process")));
        assertEquals("Employee A | Employee B",ProductionReportService.qcNames(r,employees,Map.of(PROCESS,"VALID")));
        assertEquals("Employee A | Employee B",ProductionReportService.qcNames(r,employees,Map.of(PROCESS,"QC")));
        assertEquals("",ProductionReportService.qcNames(r,employees,Map.of(PROCESS,"Tagging")));
        assertEquals("",ProductionReportService.qcNames(r,employees,Map.of(PROCESS,"Preprocessing")));
        assertEquals("",ProductionReportService.qcNames(r.toBuilder().processIds(List.of()).build(),employees,Map.of(PROCESS,"QC")));
        assertEquals("Employee A",ProductionReportService.qcNames(r,Map.of(EMP_B,"EMPLOYEE A"),Map.of(PROCESS,"QC")));
    }
    @Test void pdfBrandingAndQcColumnAreExported() throws Exception {
        var data=ProductionReportService.reportData(book(),List.of(row(SOURCE_A,"FM","FM_Book",1,20)),List.of(new ProductionSourceFile(SOURCE_A,"Book",600)),Map.of(EMP_B,"Employee B"),Map.of(PROCESS,"QC"),"Report User",ZonedDateTime.parse("2026-12-04T14:30:00+05:30[Asia/Kolkata]"));
        assertEquals("Employee A | Employee B",data.rows().get(0)[9]);
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            assertEquals("Employee A | Employee B",wb.getSheetAt(0).getRow(12).getCell(9).getStringCellValue());
        }
        PdfReader reader=new PdfReader(ProductionReportService.pdf(data));
        try {
            String text=PdfTextExtractor.getTextFromPage(reader,1);
            assertTrue(text.contains("ARROW DATA TECH"));assertTrue(text.contains("Book Production & Allocation Report"));
            assertTrue(text.contains("Job ID: BM0752"));assertTrue(text.contains("04-Dec-2026 14:30 IST"));
            assertTrue(text.contains("Generated by: Report User"));assertTrue(text.contains("Internal Production Report"));
            assertTrue(text.contains("QC / VALID"));assertTrue(text.contains("Page 1 of 1"));
        } finally {reader.close();}
    }
    @Test void reportNamesCannotContainPathSeparators() {
        assertEquals("A_B_Book_Production_Report.xlsx",ProductionReportService.filename("A/B",null,null,"xlsx"));
        assertEquals("Book_Book_Production_Report.pdf",ProductionReportService.filename("..",null,null,"pdf"));
    }
    @Test void reportNamesPreferIsbnThenTitleAndKeepTheExistingSuffix() {
        assertEquals("BG001_0012345678901_Book_Production_Report.xlsx",ProductionReportService.filename("BG001","0012345678901","Sample Book","xlsx"));
        assertEquals("BG001_Sample_Book_Book_Production_Report.pdf",ProductionReportService.filename("BG001","  ","Sample Book","pdf"));
        assertEquals("BG001_A_B__C_Book_Production_Report.xlsx",ProductionReportService.filename("BG001",null,"A/B: C","xlsx"));
        assertEquals("BG001_Book_Production_Report.pdf",ProductionReportService.filename("BG001",null,"  ","pdf"));
        assertTrue(ProductionReportService.filename("BG001",null,"書".repeat(300),"pdf").getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=255);
    }
    @Test void printedPageLabelsRemainTextButTotalIsNumeric() throws Exception {
        var r=row(SOURCE_A,"FM","FM_Book",1,10).toBuilder().draftStartPageLabel("001").draftEndPageLabel("010").build();
        var data=ProductionReportService.reportData(book(),List.of(r),List.of(new ProductionSourceFile(SOURCE_A,"Book",null)),Map.of(),Map.of());
        assertEquals("001",data.rows().get(0)[4]);assertEquals("010",data.rows().get(0)[5]);assertEquals(10,data.rows().get(0)[6]);
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var record=wb.getSheetAt(0).getRow(12);assertEquals("001",record.getCell(4).getStringCellValue());assertEquals(10d,record.getCell(6).getNumericCellValue());
        }
        var published=ProductionWorkDetailResponse.builder().assignedPagesStr("A-1 - A-10").taskCreated(true).build();
        assertEquals(10,ProductionReportService.total(published,600));
    }
    @Test void importedCountWithoutBoundariesIsBlankAndFooterUsesParent() throws Exception {
        var imported=row(SOURCE_A,"BDM","Imported",null,null).toBuilder().importedFile(true).sourcePageCount(25).build();
        var other=row(SOURCE_B,"BKM","Other",null,null).toBuilder().importedFile(true).sourcePageCount(40).build();
        var sources=List.of(new ProductionSourceFile(SOURCE_A,"Imported",25),new ProductionSourceFile(SOURCE_B,"Other",40));
        var data=ProductionReportService.reportData(book(),List.of(imported,other),sources,Map.of(),Map.of());
        assertEquals(600L,data.pages());assertNull(data.rows().get(0)[4]);assertNull(data.rows().get(0)[5]);assertNull(data.rows().get(0)[6]);
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var sheet=wb.getSheetAt(0);assertEquals("",sheet.getRow(12).getCell(6).getStringCellValue());assertEquals(600d,sheet.getRow(14).getCell(6).getNumericCellValue());
        }
        var split=row(SOURCE_A,"BDM-chap1","Split",1,10);
        var subdivided=ProductionReportService.reportData(book(),List.of(imported,split,other),sources,Map.of(),Map.of());
        assertEquals(600L,subdivided.pages());
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(subdivided)))) {
            assertEquals(600d,wb.getSheetAt(0).getRow(15).getCell(6).getNumericCellValue());
        }
        assertNull(ProductionReportService.total(imported.toBuilder().draftStartPage(1).build(),600));
        assertEquals(10,ProductionReportService.total(imported.toBuilder().draftStartPage(1).draftEndPage(10).build(),600));
    }
    @Test void singleSourceCountDoesNotPopulateMissingPageBoundaries() {
        var single=row(SOURCE_A,"BDM","Single",null,null).toBuilder().importedFile(false).sourcePageCount(35).build();
        assertNull(ProductionReportService.total(single,600));
        assertNull(ProductionReportService.total(single,600,35,2));
        assertNull(ProductionReportService.total(single.toBuilder().draftStartPage(1).build(),600));
    }
    @Test void reportFooterUsesParentInsteadOfEditedRanges() throws Exception {
        var a=row(SOURCE_A,"BDM","A",1,30).toBuilder().sourcePageCount(50).build();
        var b=row(SOURCE_B,"BKM","B",1,60).toBuilder().sourcePageCount(80).build();
        var sources=List.of(new ProductionSourceFile(SOURCE_A,"A",50),new ProductionSourceFile(SOURCE_B,"B",80));
        var data=ProductionReportService.reportData(book(),List.of(a,b),sources,Map.of(),Map.of());
        assertEquals(30,data.rows().get(0)[6]);assertEquals(60,data.rows().get(1)[6]);assertEquals(600L,data.pages());
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var cell=wb.getSheetAt(0).getRow(14).getCell(6);assertEquals(CellType.NUMERIC,cell.getCellType());assertEquals(600d,cell.getNumericCellValue());
        }
        assertEquals(600L,ProductionReportService.reportData(book(),List.of(b),sources,Map.of(),Map.of()).pages());
    }
    @Test void footerUsesParentEvenWithoutRegisteredSources() {
        var sources=List.of(new ProductionSourceFile(SOURCE_A,"A",50),new ProductionSourceFile(SOURCE_B,"B",80),new ProductionSourceFile(UUID.randomUUID(),"Legacy",100));
        var data=ProductionReportService.reportData(book(),List.of(row(SOURCE_A,"BDM","A",101,150)),sources,Map.of(),Map.of());
        assertEquals(600L,data.pages());assertEquals(50,data.rows().get(0)[6]);
        assertEquals(600L,ProductionReportService.reportData(book(),List.of(row(SOURCE_A,"BDM","A",1,50)),List.of(),Map.of(),Map.of()).pages());
    }
    @Test void remainingPagesUsesSavedFinishRowsAndExportsNumericValues() throws Exception {
        var a=row(SOURCE_A,"FM","A",1,100).toBuilder().status("Completed").build();
        var b=row(SOURCE_A,"BDM","B",101,250).toBuilder().status("FINISH").build();
        var c=row(SOURCE_B,"BDM","C",1,200).toBuilder().status("Mixed").build();
        var data=ProductionReportService.reportData(book(),List.of(a,b,c),List.of(),Map.of(),Map.of());
        assertEquals(600L,data.pages());assertEquals(250L,data.finishedPages());assertEquals(350L,data.remainingPages());assertEquals(0L,data.excessPages());
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(data)))) {
            var footer=wb.getSheetAt(0).getRow(15);
            assertEquals(600d,footer.getCell(6).getNumericCellValue());
            assertEquals("Remaining Pages",footer.getCell(7).getStringCellValue());
            assertEquals(350d,footer.getCell(9).getNumericCellValue());
        }
        var pdf=new PdfReader(ProductionReportService.pdf(data));
        try {String text=PdfTextExtractor.getTextFromPage(pdf,1);assertTrue(text.contains("Remaining Pages"));assertTrue(text.contains("350"));}finally{pdf.close();}
        var reopened=ProductionReportService.reportData(book(),List.of(a.toBuilder().status("Pending").build(),b,c),List.of(),Map.of(),Map.of());
        assertEquals(450L,reopened.remainingPages());
        var shortBook=JobResponse.builder().id(JOB).pageCount(200).build();
        var mismatch=ProductionReportService.reportData(shortBook,List.of(a,b,c),List.of(),Map.of(),Map.of());
        assertEquals(0L,mismatch.remainingPages());assertEquals(50L,mismatch.excessPages());assertTrue(mismatch.totalsRemark().contains("exceed total by 50"));
        var unknownBook=JobResponse.builder().id(JOB).build();
        var unknown=ProductionReportService.reportData(unknownBook,List.of(a),List.of(new ProductionSourceFile(SOURCE_A,"Book",600)),Map.of(),Map.of());
        assertNull(unknown.pages());assertNull(unknown.remainingPages());
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(ProductionReportService.excel(unknown)))) {
            var footer=wb.getSheetAt(0).getRow(13);
            assertEquals("—",footer.getCell(6).getStringCellValue());assertEquals("—",footer.getCell(9).getStringCellValue());
        }
    }
    @Test void pdfColumnWidthsFitStatusesTimestampsAndHeaderWords() throws Exception {
        var bf=com.itextpdf.text.pdf.BaseFont.createFont(com.itextpdf.text.pdf.BaseFont.HELVETICA,com.itextpdf.text.pdf.BaseFont.WINANSI,false);
        var base=sample();
        Object[] row=base.rows().get(0).clone();
        row[13]="08-Dec-2026 15:39:07";row[14]="08-Dec-2026 15:39:37";row[15]="PENDING";row[16]="Task Created";
        var data=new ProductionReportService.ReportData(base.summary(),Collections.singletonList(row),base.pages(),base.generatedBy(),base.generatedAt());
        float available=com.itextpdf.text.PageSize.A3.rotate().getWidth()-48;
        float[] widths=ProductionReportService.pdfColumnWidths(data,bf,available);
        assertEquals(18,widths.length);
        float total=0;for(float w:widths){assertTrue(w>0);total+=w;}
        assertEquals(available,total,.01f);
        assertTrue(widths[0]>=bf.getWidthPoint("S.No.",9)+6);
        assertTrue(widths[6]>=bf.getWidthPoint("Pages",9)+6);
        assertTrue(widths[2]>=bf.getWidthPoint("0012345678901",9)+6);
        assertTrue(widths[13]>=bf.getWidthPoint(row[13].toString(),9)+6);
        assertTrue(widths[14]>=bf.getWidthPoint(row[14].toString(),9)+6);
        assertTrue(widths[15]>=bf.getWidthPoint("PENDING",9)+6);
        assertTrue(widths[16]>=bf.getWidthPoint("Task Created",9)+6);
        Object[] longRow=row.clone();longRow[3]="VeryLongFileName_".repeat(20);longRow[7]="Employee A | Employee B | Employee C | Employee D";
        var longData=new ProductionReportService.ReportData(base.summary(),Collections.singletonList(longRow),base.pages(),base.generatedBy(),base.generatedAt());
        float[] longWidths=ProductionReportService.pdfColumnWidths(longData,bf,available);
        assertTrue(longWidths[3]>widths[3]);
        assertTrue(longWidths[15]>=bf.getWidthPoint("PENDING",9)+6);
        assertTrue(longWidths[13]>=bf.getWidthPoint(row[13].toString(),9)+6);
        float longTotal=0;for(float w:longWidths)longTotal+=w;
        assertEquals(available,longTotal,.01f);
    }
    @Test void pdfKeepsPendingAndTimestampsIntactWithLongDescriptiveFields() throws Exception {
        var base=sample();Object[] row=base.rows().get(0).clone();
        row[3]="FilenameStart_"+"LongFileSegment_".repeat(12)+"_FilenameEnd";
        row[7]="Employee A | Employee B | Employee C | Employee D";
        row[8]="FIG - Croping | INDEX - Process | MATH - Keying";
        row[13]="08-Dec-2026 15:39:07";row[14]="08-Dec-2026 15:39:37";row[15]="PENDING";row[16]="Task Created";
        var data=new ProductionReportService.ReportData(base.summary(),Collections.singletonList(row),base.pages(),base.generatedBy(),base.generatedAt());
        PdfReader reader=new PdfReader(ProductionReportService.pdf(data));
        try {
            StringBuilder out=new StringBuilder();
            for(int page=1;page<=reader.getNumberOfPages();page++)out.append(PdfTextExtractor.getTextFromPage(reader,page)).append('\n');
            String printed=out.toString();
            assertTrue(printed.contains("PENDING"));assertTrue(printed.contains("S.No."));
            assertTrue(printed.contains("08-Dec-2026 15:39:07"));assertTrue(printed.contains("08-Dec-2026 15:39:37"));
            assertTrue(printed.replaceAll("\\s+","").contains("FilenameStart_"));
            assertTrue(printed.replaceAll("\\s+","").contains("_FilenameEnd"));
            assertTrue(printed.contains("Total Page Count"));
        } finally {reader.close();}
    }
    private static ProductionValidationService.View checklistSample() {
        var approved=new ProductionValidationService.Item(EMP_A,"Reviewer A","CH-1","Valid",3,true,false,true,java.time.OffsetDateTime.parse("2026-12-04T10:00:00Z"),EMP_A);
        var pending=new ProductionValidationService.Item(EMP_B,"Reviewer B","CH-2","Valid",1,false,true,true,null,null);
        return new ProductionValidationService.View(List.of("Content verified","References verified"),List.of(approved,pending),true,true,"WIP",2,"Client A","Project A");
    }
    private static String pdfText(byte[] bytes) throws Exception {
        PdfReader reader=new PdfReader(bytes);
        try {StringBuilder all=new StringBuilder();for(int page=1;page<=reader.getNumberOfPages();page++)all.append(PdfTextExtractor.getTextFromPage(reader,page)).append('\n');return all.toString();}
        finally {reader.close();}
    }
    @Test void standaloneChecklistPdfContainsSavedStatesAndApprovalTime() throws Exception {
        String text=pdfText(ProductionReportService.checklistPdf("BM0752",checklistSample(),sample().generatedAt()));
        for(String expected:List.of("CLIENT A_PROJECT A_FINAL VALIDATION CHECKLIST","Client A","Project A","BM0752","Reviewer A","Reviewer B","CH-1","CH-2","Content verified","References verified","[X] Checked","[ ] Unchecked","Approved on:","04-Dec-2026 15:30 IST","Awaiting Approval"))assertTrue(text.contains(expected),expected);
    }
    @Test void checklistUsesRecordHeaderWithoutChangingWorkDetailsPdf() throws Exception {
        var data=sample();
        assertEquals(12,data.summary().length);
        String work=pdfText(ProductionReportService.pdf(data));
        assertTrue(work.contains("Work Details"));
        assertFalse(work.contains("Production Details"));
        assertFalse(work.contains("FINAL VALIDATION CHECKLIST"));
        String checklist=pdfText(ProductionReportService.checklistPdf("BM0752",checklistSample(),data.generatedAt()));
        for(String label:List.of("CLIENT","PROJECT","JOB ID","FILE NAME","EMPLOYEE","PROCESS","STATUS","Checklist progress"))
            assertTrue(checklist.contains(label),label);
        assertFalse(checklist.contains("Book Production & Allocation Report"));
        assertFalse(checklist.contains("Work Details"));
        var reader=new PdfReader(ProductionReportService.checklistPdf("BM0752",checklistSample(),data.generatedAt()));
        try {var page=reader.getPageSizeWithRotation(1);assertTrue(page.getWidth()>page.getHeight());}
        finally {reader.close();}
    }
    @Test void legacyChecklistViewConstructorRemainsCompatible() {
        var view=new ProductionValidationService.View(List.of("Check"),List.of(),true,false,"WIP",1);
        assertNull(view.clientName());assertNull(view.projectName());
    }
    @Test void reportIncludesChecklistOnlyWhenRequested() throws Exception {
        String plain=pdfText(ProductionReportService.pdf(sample()));
        String combined=pdfText(ProductionReportService.pdf(sample(),checklistSample()));
        assertFalse(plain.contains("FINAL VALIDATION CHECKLIST"));
        assertTrue(combined.contains("Work Details"));assertTrue(combined.contains("FINAL VALIDATION CHECKLIST"));assertTrue(combined.contains("Reviewer B"));
    }
    @Test void separateChecklistExportContainsOnlyAuthorizedEntries() throws Exception {
        var jobs=mock(JobService.class);
        when(jobs.getJobById(JOB)).thenReturn(book());
        var service=new ProductionReportService(jobs,mock(ProductionAllocationService.class),mock(ProductionGroupStore.class));
        var view=checklistSample();
        var all=service.exportChecklist(JOB,null,view);
        assertEquals("BM0752_Checklist.pdf",all.filename());
        String text=pdfText(Base64.getDecoder().decode(all.base64()));
        assertTrue(text.contains("Reviewer A"));assertTrue(text.contains("Reviewer B"));assertFalse(text.contains("Book Production & Allocation Report"));
        assertTrue(text.contains("VALIDATION 1"));assertTrue(text.contains("VALIDATION 2"));
        assertTrue(text.indexOf("VALIDATION 1")<text.indexOf("Reviewer A"));
        assertTrue(text.indexOf("Reviewer A")<text.indexOf("VALIDATION 2"));
        assertTrue(text.indexOf("VALIDATION 2")<text.indexOf("Reviewer B"));
        var scoped=new ProductionValidationService.View(view.items(),List.of(view.entries().get(0)),true,true,"WIP",2,"Client A","Project A");
        String own=pdfText(Base64.getDecoder().decode(service.exportChecklist(JOB,null,scoped).base64()));
        assertTrue(own.contains("Reviewer A"));assertFalse(own.contains("Reviewer B"));
        assertTrue(own.contains("VALIDATION 1"));assertFalse(own.contains("VALIDATION 2"));
    }
    @Test void consolidatedChecklistRendersLongTemplatesAndEveryValidation() throws Exception {
        var original=checklistSample();
        var items=java.util.stream.IntStream.rangeClosed(1,30)
            .mapToObj(i->"Checklist item "+i+" - verify the complete content and references. ".repeat(3)).toList();
        var longView=new ProductionValidationService.View(items,original.entries(),true,true,"WIP",2,"Client A","Project A");
        byte[] bytes=ProductionReportService.checklistPdf("BM0752",longView,sample().generatedAt());
        String text=pdfText(bytes);
        for(int i=1;i<=30;i++)assertTrue(text.contains("Checklist item "+i+" -"),"Missing checklist item "+i);
        assertTrue(text.contains("Reviewer A"));assertTrue(text.contains("Reviewer B"));
        assertTrue(text.contains("VALIDATION 1"));assertTrue(text.contains("VALIDATION 2"));
        var reader=new PdfReader(bytes);
        try {assertTrue(reader.getNumberOfPages()>1);} finally {reader.close();}
    }
    @Test void standaloneChecklistHandlesEmptyViewAndTemplate() throws Exception {
        var original=checklistSample();
        var noAssignments=new ProductionValidationService.View(original.items(),List.of(),true,false,"WIP",2,null,null);
        assertTrue(pdfText(ProductionReportService.checklistPdf("BM0752",noAssignments,sample().generatedAt())).contains("No checklist assignments available"));
        var noItems=new ProductionValidationService.View(List.of(),original.entries(),true,false,"WIP",2,null,null);
        assertTrue(pdfText(ProductionReportService.checklistPdf("BM0752",noItems,sample().generatedAt())).contains("No checklist items available"));
    }

    @Test void pdfWithUnknownBookPageCountDoesNotFail() throws Exception {
        var original=sample();
        var unknown=new ProductionReportService.ReportData(original.summary(),original.rows(),null,original.generatedBy(),original.generatedAt(),original.prefixColors());
        String text=pdfText(ProductionReportService.pdf(unknown));
        assertTrue(text.contains("Total Page Count"));
        assertTrue(text.contains("Work Details"));
    }

    @Test void standaloneExportRejectsAssignmentOutsideAuthorizedView() {
        var service=new ProductionReportService(mock(JobService.class),mock(ProductionAllocationService.class),mock(ProductionGroupStore.class));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->service.exportChecklist(JOB,UUID.randomUUID(),checklistSample()));
    }

}

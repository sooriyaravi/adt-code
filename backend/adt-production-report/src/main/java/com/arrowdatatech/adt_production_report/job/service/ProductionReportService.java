package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.JobResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Chunk;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.BaseFont;
import com.itextpdf.text.Image;
import com.itextpdf.text.Rectangle;
import com.itextpdf.text.pdf.ColumnText;
import com.itextpdf.text.pdf.DefaultSplitCharacter;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.PdfStamper;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only report generation from the same saved allocations displayed in Production. */
@Service
public class ProductionReportService {
    private final JobService jobs;
    private final ProductionAllocationService allocations;
    private final ProductionGroupStore groups;

    public ProductionReportService(JobService jobs, ProductionAllocationService allocations, ProductionGroupStore groups) {
        this.jobs=jobs; this.allocations=allocations; this.groups=groups;
    }

    static final String[] HEADERS={"S.No.","File Split","ISBN","File/Article","Start Page","End Page","Total Pages","Employee Assigned","Process","QC / VALID Employee","Task Creator","Assigned Date","Due Date","Start Time","End Time","Status","Task Creation Status","Note"};
    static final String[] SUMMARY_LABELS={"Client","Project","Task Name","Receive Date","Job ID","ISBN","Batch","Title Name","Page","PDF Type","Complexity","File Status"};
    private static final String[] SUMMARY_COLORS={"15803d","6d28d9","0369a1","92400e","1d4ed8","4338ca","9a3412","be185d","0f766e","86198f","3f6212","475569"};
    private static final String[] SUMMARY_BG={"f0fdf4","ede9fe","e0f2fe","fef3c7","dbeafe","e0e7ff","ffedd5","fce7f3","ccfbf1","fae8ff","ecfccb","f1f5f9"};
    private static final String[][] PROJECT_BADGES={{"e0e7ff","4338ca"},{"fef3c7","b45309"},{"d1fae5","047857"},{"ffe4e6","be123c"},{"ecfeff","0891b2"},{"fae8ff","86198f"},{"ffedd5","c2410c"},{"e0f2fe","0369a1"}};
    private static String[] summaryPalette(int i,Object value){
        if(!populated(value))return new String[]{"ffffff",MUTED};
        if(i==1)return PROJECT_BADGES[(int)(Math.abs((long)value.toString().hashCode())%8)];
        if(i==11)return switch(value.toString().toUpperCase(Locale.ROOT)){
            case "FINISH"->new String[]{"dcfce7","15803d"};case "WIP"->new String[]{"fef9c3","854d0e"};
            case "PENDING"->new String[]{"ffedd5","c2410c"};case "YTS"->new String[]{"e0f2fe","0369a1"};
            case "RTU","UPLOADED"->new String[]{"f3e8ff","7e22ce"};case "HOLD"->new String[]{"fee2e2","b91c1c"};
            case "QUERY"->new String[]{"fce7f3","be185d"};case "REVERT"->new String[]{"000000","ffffff"};
            default->new String[]{SUMMARY_BG[i],SUMMARY_COLORS[i]};};
        return new String[]{SUMMARY_BG[i],SUMMARY_COLORS[i]};
    }
    private static final String BEIGE="ede4d5", BEIGE_BORDER="c5b59e", INK="334155", MUTED="64748b", LINE="e2e8f0", HEADER="f8fafc";
    static final String REPORT_TITLE="Book Production & Allocation Report", COMPANY="ARROW DATA TECH", INTERNAL="Internal Production Report";
    private static final ZoneId REPORT_ZONE=ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter GENERATED_DATE=DateTimeFormatter.ofPattern("dd-MMM-uuuu HH:mm 'IST'",Locale.ENGLISH);
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd-MMM-uuuu",Locale.ENGLISH);
    private static final Pattern RANGE=Pattern.compile("^(\\d+)\\s*[-–]\\s*(\\d+)$");
    private static final Pattern SPLIT=Pattern.compile("^([A-Z]{1,12})(?:-([a-z]{1,30}(?:[1-9]\\d*)?|[2-9]|[1-9]\\d+))?$");
    public record Download(String filename,String contentType,String base64) {}
    record ReportData(Object[] summary,List<Object[]> rows,Long pages,String generatedBy,ZonedDateTime generatedAt,Map<String,String> prefixColors) {
        ReportData(Object[] summary,List<Object[]> rows,Long pages,String generatedBy,ZonedDateTime generatedAt){this(summary,rows,pages,generatedBy,generatedAt,Map.of());}
        long finishedPages(){return rows.stream().filter(r->"FINISH".equals(r[15])&&r[6] instanceof Number).mapToLong(r->((Number)r[6]).longValue()).sum();}
        Long remainingPages(){return pages==null?null:Math.max(0L,pages-finishedPages());}
        long excessPages(){return pages==null?0L:Math.max(0L,finishedPages()-pages);}
        String totalsRemark(){return "Total Records: "+rows.size()+(excessPages()>0?" | Page count mismatch: finished pages exceed total by "+excessPages()+".":"");}
        String generatedLabel(){return GENERATED_DATE.format(generatedAt.withZoneSameInstant(REPORT_ZONE));}
        String jobLabel(){return "Job ID: "+text(summary[4]);}
    }
    private static byte[] logo() throws java.io.IOException {
        try(var stream=ProductionReportService.class.getResourceAsStream("/branding/arrow-data-tech-logo.png")) {
            return stream==null?null:stream.readAllBytes();
        }
    }

    @Transactional(readOnly=true)
    public Download export(UUID jobId,String format,UUID generatedById) {
        return export(jobId,format,generatedById,null);
    }

    @Transactional(readOnly=true)
    public Download export(UUID jobId,String format,UUID generatedById,ProductionValidationService.View checklist) {
        if(checklist!=null&&!"pdf".equals(format)) throw new BadRequestException("Checklist report is available only in PDF.");
        if (!"xlsx".equals(format)&&!"pdf".equals(format)) throw new BadRequestException("Select Excel or PDF.");
        JobResponse job=jobs.getJobById(jobId);
        List<ProductionWorkDetailResponse> saved=allocations.getWorkDetails(jobId);
        List<ProductionSourceFile> sources=allocations.getSourceFiles(jobId);
        Set<UUID> employeeIds=new LinkedHashSet<>(),processIds=new LinkedHashSet<>();
        for(var r:saved) {
            employeeIds.addAll(selection(r.getEmployeeIds(),r.getEmployeeId()));
            if(r.getTaskCreatorId()!=null)employeeIds.add(r.getTaskCreatorId());
            processIds.addAll(selection(r.getProcessIds(),r.getProcessId()));
        }
        if(generatedById!=null)employeeIds.add(generatedById);
        Map<UUID,String> employeeNames=groups.employeeNames(new ArrayList<>(employeeIds));
        var data=reportData(job,saved,sources,employeeNames,groups.processNames(new ArrayList<>(processIds)),
            generatedById==null?"—":nonblank(employeeNames.get(generatedById),"—"),ZonedDateTime.now(REPORT_ZONE));
        try {
            var styled=new ReportData(data.summary(),data.rows(),data.pages(),data.generatedBy(),data.generatedAt(),groups.prefixColors());
            byte[] bytes="xlsx".equals(format)?excel(styled):pdf(styled,checklist);
            return new Download(checklist==null?filename(job.getJobIdCode(),job.getXmlIsbn(),job.getTitleName(),format):filename(job.getJobIdCode(),job.getXmlIsbn(),job.getTitleName(),format).replace("_Book_Production_Report.pdf","_Book_Production_Report_with_Checklist.pdf"),"xlsx".equals(format)?"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":"application/pdf",Base64.getEncoder().encodeToString(bytes));
        } catch(Exception e) {
            throw new IllegalStateException("Could not generate the Work Details report.",e);
        }
    }

    static String filename(String jobId,String isbn,String title,String format) {
        String name=filenamePart(jobId);
        if(name.isEmpty())name="Book";
        String identifier=filenamePart(isbn);
        if(identifier.isEmpty())identifier=filenamePart(title);
        return name+(identifier.isEmpty()?"":"_"+identifier)+"_Book_Production_Report."+format;
    }
    private static String filenamePart(String value) {
        String name=Objects.toString(value,"").trim().replaceAll("[^\\p{L}\\p{N}._-]","_");
        // Keep the whole filename below common 255-byte filesystem limits,
        // including Unicode names, and never truncate within a code point.
        while(name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>100)
            name=name.substring(0,name.offsetByCodePoints(name.length(),-1));
        return name.matches("[._-]*")?"":name;
    }
    static List<UUID> selection(List<UUID> ids,UUID fallback) {
        return ids!=null?ids.stream().filter(Objects::nonNull).distinct().toList():fallback==null?List.of():List.of(fallback);
    }
    private static String nonblank(String first,String next) {return first==null||first.isBlank()?next:first;}
    private static String names(List<UUID> ids,UUID primary,String single,Map<UUID,String> rowNames,Map<UUID,String> fallback) {
        return String.join(" | ",ids.stream().map(id->nonblank(rowNames==null?null:rowNames.get(id),nonblank(id.equals(primary)?single:null,nonblank(fallback.get(id),"—")))).toList());
    }
    static String category(String label) {
        String s=Objects.toString(label,"").trim(); if(s.isEmpty())return "";
        var m=SPLIT.matcher(s);if(m.matches())return m.group(1);
        if(s.matches("(?i)^(?:f\\s*/\\s*m|fm|front\\s+matter)(?:\\s.*)?$"))return "FM";
        return s.matches("(?i)^(?:ref(?:erences?)?|index)(?:\\s.*)?$")?"BKM":"BDM";
    }
    static String status(String s) {
        return switch(Objects.toString(s,"").trim().toLowerCase(Locale.ROOT)) {case "", "pending" -> "PENDING";case "completed", "finish" -> "FINISH";default -> "WIP";};
    }
    static String[] labels(ProductionWorkDetailResponse r) {
        if(r.isDraft()||r.isPendingTaskChanges())return new String[]{Objects.toString(r.getDraftStartPageLabel(),Objects.toString(r.getDraftStartPage(),null)),Objects.toString(r.getDraftEndPageLabel(),Objects.toString(r.getDraftEndPage(),null))};
        return ProductionPageLabels.splitRange(r.getAssignedPagesStr());
    }
    static Integer[] range(ProductionWorkDetailResponse r) {
        if(r.isDraft()||r.isPendingTaskChanges())return new Integer[]{r.getDraftStartPage(),r.getDraftEndPage()};
        var labels=labels(r);var p=ProductionPageLabels.ordinals(labels[0],labels[1]);return p==null?new Integer[]{null,null}:p;
    }
    private static Object displayPage(String label,Integer ordinal) {return label!=null&&ordinal!=null&&label.equals(ordinal.toString())?ordinal:label;}
    static Integer total(ProductionWorkDetailResponse r,Integer bookPages) {
        return total(r,bookPages,r.getSourcePageCount(),1);
    }
    static Integer total(ProductionWorkDetailResponse r,Integer bookPages,Integer sourcePages,long sourceRowCount) {
        if(r.isMultiJob()&&!r.isPendingTaskChanges())return null;
        var p=range(r);
        if(p[0]!=null&&p[1]!=null&&p[0]>0&&p[1]>=p[0])return p[1]-p[0]+1;
        return null;
    }
    private static boolean printedLabels(ProductionWorkDetailResponse r) {String s=labels(r)[0];return s!=null&&!s.matches("[0-9]+");}
    private static int startSort(ProductionWorkDetailResponse r) {Integer p=range(r)[0];return p==null||p==0?Integer.MAX_VALUE:p;}
    private static String pdfName(String s){return Objects.toString(s,"").trim().replaceAll("(?i)(?:\\.pdf)+$", "").trim();}
    static String qcNames(ProductionWorkDetailResponse r,Map<UUID,String> employeeNames,Map<UUID,String> processNames) {
        var ids=selection(r.getProcessIds(),r.getProcessId());
        boolean qc=ids.stream().anyMatch(id->JobService.isQcProductionProcess(nonblank(r.getProcessNames()==null?null:r.getProcessNames().get(id),nonblank(id.equals(r.getProcessId())?r.getProcessName():null,processNames.get(id)))));
        if(!qc)return "";
        Map<String,String> unique=new LinkedHashMap<>();
        for(UUID id:selection(r.getEmployeeIds(),r.getEmployeeId())) {
            String n=names(List.of(id),r.getEmployeeId(),r.getEmployeeName(),r.getEmployeeNames(),employeeNames);
            if(populated(n)){String clean=n.trim();unique.putIfAbsent(clean.toLowerCase(Locale.ROOT),clean);}
        }
        return String.join(" | ",unique.values());
    }
    static ReportData reportData(JobResponse j,List<ProductionWorkDetailResponse> saved,List<ProductionSourceFile> sources,Map<UUID,String> employeeNames,Map<UUID,String> processNames) {
        return reportData(j,saved,sources,employeeNames,processNames,"—",ZonedDateTime.now(REPORT_ZONE));
    }
    static ReportData reportData(JobResponse j,List<ProductionWorkDetailResponse> saved,List<ProductionSourceFile> sources,Map<UUID,String> employeeNames,Map<UUID,String> processNames,String generatedBy,ZonedDateTime generatedAt) {
        Object[] summary={j.getClientName(),j.getProjectName(),j.getWorkflowName(),j.getReceiveDate(),j.getJobIdCode(),j.getXmlIsbn(),j.getBatch(),j.getTitleName(),j.getPageCount(),j.getPdfInputType(),j.getComplexity(),nonblank(j.getQcStatus(),"PENDING")};
        List<ProductionWorkDetailResponse> sorted=new ArrayList<>(saved);
        if(sorted.stream().noneMatch(r->!pdfName(r.getPdfName()).isEmpty())&&sorted.stream().noneMatch(ProductionReportService::printedLabels))sorted.sort(Comparator.comparingInt(ProductionReportService::startSort));
        else if(sorted.stream().anyMatch(r->r.getSourceFileId()!=null)) {
            Map<UUID,Integer> order=new HashMap<>();for(int i=0;i<sources.size();i++)order.put(sources.get(i).id(),i);
            sorted.sort((a,b)->{if(a.getSourceFileId()==null)return b.getSourceFileId()==null?0:-1;if(b.getSourceFileId()==null)return 1;int c=Integer.compare(order.getOrDefault(a.getSourceFileId(),Integer.MAX_VALUE),order.getOrDefault(b.getSourceFileId(),Integer.MAX_VALUE));return c==0?(saved.stream().anyMatch(r->Objects.equals(r.getSourceFileId(),a.getSourceFileId())&&printedLabels(r))?0:Integer.compare(startSort(a),startSort(b))):c;});
        }
        // The footer uses the parent Production Pages value; source metadata is only for file handling/order.
        Long pages=j.getPageCount()==null||j.getPageCount()<0?null:j.getPageCount().longValue();
        List<Object[]> rows=new ArrayList<>();
        for(var r:sorted) {
            Integer[] p=range(r);Integer n=total(r,j.getPageCount());
            String[] label=labels(r);Object start=displayPage(label[0],p[0]),end=displayPage(label[1],p[1]);
            String creator=nonblank(r.getTaskCreatorName(),r.getTaskCreatorId()==null?null:employeeNames.get(r.getTaskCreatorId()));
            String task=r.isPendingTaskChanges()?"Update Tasks":r.isTaskCreated()?"Task Created":"Not Created";
            if(r.isGroupConflict()&&!r.isPendingTaskChanges())task+=" / Review Tasks";
            rows.add(new Object[]{rows.size()+1,category(r.getChapterArticleBatch()),j.getXmlIsbn(),pdfName(r.getPdfName()),start,end,n,
                names(selection(r.getEmployeeIds(),r.getEmployeeId()),r.getEmployeeId(),r.getEmployeeName(),r.getEmployeeNames(),employeeNames),
                names(selection(r.getProcessIds(),r.getProcessId()),r.getProcessId(),r.getProcessName(),r.getProcessNames(),processNames),qcNames(r,employeeNames,processNames),creator,r.getAssignedDate(),r.getDueDate(),workwiseTime(r,r.getWorkwiseStartedAt()),workwiseTime(r,r.getWorkwiseEndedAt()),status(r.getLiveStatus()==null?r.getStatus():r.getLiveStatus()),task,r.getNote()==null?"":r.getNote().content()});
        }
        return new ReportData(summary,rows,pages,generatedBy,generatedAt);
    }

    private static final java.time.format.DateTimeFormatter WORK_TIME=java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss",Locale.ENGLISH);
    static String workwiseTime(ProductionWorkDetailResponse row, java.time.OffsetDateTime timestamp) {
        if(timestamp==null) return "";
        var time=timestamp.atZoneSameInstant(REPORT_ZONE);
        return DATE.format(time)+" "+WORK_TIME.format(time);
    }
    private static String text(Object value) {return value==null||value.toString().isBlank()?"—":value instanceof LocalDate d?DATE.format(d):value.toString();}
    private static boolean populated(Object value) {return value!=null&&!value.toString().isBlank()&&!Set.of("—","-").contains(value.toString().trim());}
    private static String[] palette(int col,Object v,Map<String,String> colors) {
        String custom=colors==null?null:colors.get(Objects.toString(v,""));
        if(col==1&&custom!=null&&custom.matches("#[0-9A-Fa-f]{6}")){
            String fg=custom.substring(1);StringBuilder bg=new StringBuilder();
            for(int i=0;i<6;i+=2){int ch=Integer.parseInt(fg.substring(i,i+2),16);bg.append(String.format("%02x",(ch+7*255)/8));}
            return new String[]{bg.toString(),fg};
        }
        String s=Objects.toString(v,"");
        if(col==1)return switch(s){case "FM"->new String[]{"e0f2fe","0369a1"};case "BDM"->new String[]{"dcfce7","15803d"};case "BKM"->new String[]{"f3e8ff","7e22ce"};default->new String[]{"ffffff",INK};};
        if(col==7||col==9)return new String[]{"eef2ff","4338ca"};
        if(col==15)return switch(s){case "FINISH"->new String[]{"dcfce7","15803d"};case "WIP"->new String[]{"dbeafe","1d4ed8"};default->new String[]{"fef3c7","92400e"};};
        if(col==16&&s.startsWith("Task Created"))return new String[]{"dcfce7","15803d"};
        return new String[]{"ffffff",INK};
    }
    private static BaseColor color(String hex){return new BaseColor(Integer.parseInt(hex.substring(0,2),16),Integer.parseInt(hex.substring(2,4),16),Integer.parseInt(hex.substring(4,6),16));}
    private static XSSFColor xcolor(String hex){return new XSSFColor(java.awt.Color.decode("#"+hex),new DefaultIndexedColorMap());}
    private static XSSFCellStyle style(XSSFWorkbook wb,String bg,String fg,boolean bold,boolean date) {
        return style(wb,bg,fg,bold,date,10);
    }
    private static XSSFCellStyle style(XSSFWorkbook wb,String bg,String fg,boolean bold,boolean date,int size) {
        XSSFCellStyle st=wb.createCellStyle();XSSFFont f=wb.createFont();f.setFontName("Arial");f.setFontHeightInPoints((short)size);f.setBold(bold);f.setColor(xcolor(fg));st.setFont(f);
        st.setFillForegroundColor(xcolor(bg));st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        st.setAlignment(HorizontalAlignment.CENTER);st.setVerticalAlignment(VerticalAlignment.CENTER);st.setWrapText(true);
        st.setBorderBottom(BorderStyle.THIN);st.setBottomBorderColor(xcolor(LINE));
        if(date)st.setDataFormat(wb.createDataFormat().getFormat("dd-mmm-yyyy"));return st;
    }
    private static void write(Cell c,Object v) {if(v instanceof Number n)c.setCellValue(n.doubleValue());else if(v instanceof LocalDate d)c.setCellValue(d);else c.setCellValue(v==null?"":v.toString());}
    private static void merged(XSSFSheet sheet,Row row,int first,int last,Object value,XSSFCellStyle st){
        for(int i=first;i<=last;i++)row.createCell(i).setCellStyle(st);write(row.getCell(first),value);if(first<last)sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(),row.getRowNum(),first,last));
    }
    static byte[] excel(ReportData data) throws Exception {
        try(XSSFWorkbook wb=new XSSFWorkbook();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            XSSFSheet sheet=wb.createSheet("Work Details");
            XSSFCellStyle title=style(wb,BEIGE,INK,true,false),header=style(wb,HEADER,INK,true,false),normal=style(wb,"ffffff",INK,false,false);
            XSSFCellStyle date=style(wb,"ffffff",INK,false,true);
            int[] widths={7,12,20,34,13,13,13,36,34,36,23,28,17,28,28,17,23,55};
            for(int i=0;i<widths.length;i++)sheet.setColumnWidth(i,widths[i]*256);
            XSSFCellStyle brand=style(wb,"1e293b","ffffff",true,false,16),brandTitle=style(wb,"1e293b","ffffff",true,false,13);
            Row company=sheet.createRow(0),reportTitle=sheet.createRow(1),metadata=sheet.createRow(2);
            company.setHeightInPoints(28);reportTitle.setHeightInPoints(26);metadata.setHeightInPoints(25);
            for(int i=0;i<3;i++){Row row=sheet.getRow(i);for(int c=0;c<3;c++)row.createCell(c).setCellStyle(normal);}
            sheet.addMergedRegion(new CellRangeAddress(0,2,0,2));
            byte[] mark=logo();if(mark!=null){int picture=wb.addPicture(mark,Workbook.PICTURE_TYPE_PNG);XSSFDrawing drawing=sheet.createDrawingPatriarch();XSSFClientAnchor anchor=new XSSFClientAnchor();anchor.setCol1(0);anchor.setRow1(0);drawing.createPicture(anchor,picture).resize(0.17);}
            merged(sheet,company,3,HEADERS.length-1,COMPANY,brand);
            merged(sheet,reportTitle,3,HEADERS.length-1,REPORT_TITLE,brandTitle);
            merged(sheet,metadata,3,8,data.jobLabel(),header);
            merged(sheet,metadata,9,HEADERS.length-1,"Generated on: "+data.generatedLabel(),header);
            merged(sheet,sheet.createRow(3),0,HEADERS.length-1,"Generated by: "+data.generatedBy(),header);
            int[] summaryStarts={0,2,5,7,10,12},summaryEnds={1,4,6,9,11,16};
            for(int group=0;group<2;group++){
                Row labels=sheet.createRow(4+group*2),values=sheet.createRow(5+group*2);labels.setHeightInPoints(22);values.setHeightInPoints(30);
                for(int k=0;k<6;k++){
                    int i=group*6+k,a=summaryStarts[k],b=summaryEnds[k];Object v=data.summary()[i];String[] badgeColors=summaryPalette(i,v);
                    merged(sheet,labels,a,b,SUMMARY_LABELS[i].toUpperCase(Locale.ROOT),style(wb,"ffffff","000000",true,false));
                    merged(sheet,values,a,b,v,style(wb,badgeColors[0],badgeColors[1],true,v instanceof LocalDate));
                }
            }
            merged(sheet,sheet.createRow(9),0,HEADERS.length-1,"Work Details",title);
            Row timeGroup=sheet.createRow(10);timeGroup.setHeightInPoints(22);
            for(int i=0;i<HEADERS.length;i++)timeGroup.createCell(i).setCellStyle(header);
            timeGroup.getCell(13).setCellValue("Complete Time");sheet.addMergedRegion(new CellRangeAddress(10,10,13,14));
            int headerIndex=11;Row hr=sheet.createRow(headerIndex);hr.setHeightInPoints(29);
            for(int i=0;i<HEADERS.length;i++){Cell c=hr.createCell(i);c.setCellValue(HEADERS[i]);c.setCellStyle(header);}
            XSSFCellStyle noteStyle=style(wb,"ffffff",INK,false,false);noteStyle.setAlignment(HorizontalAlignment.LEFT);
            Map<String,XSSFCellStyle> styles=new HashMap<>();int rowIndex=headerIndex+1;
            for(Object[] rowData:data.rows()) {
                Row row=sheet.createRow(rowIndex++);int lines=1;
                for(int i=0;i<rowData.length;i++){
                    Cell c=row.createCell(i);Object v=rowData[i];write(c,v);
                    String[] p=palette(i,v,data.prefixColors());boolean special=i==1||i==7||i==9||i==15||i==16;
                    c.setCellStyle(i==17?noteStyle:v instanceof LocalDate?date:special?styles.computeIfAbsent(p[0]+p[1]+((i==7||i==9)?"normal":"bold"),k->style(wb,p[0],p[1],!k.endsWith("normal"),false)):normal);
                    if(v!=null) {int lineCount=0;int chars=Math.max(1,widths[i]-2);for(String line:v.toString().split("\\R",-1))lineCount+=Math.max(1,(line.length()+chars-1)/chars);lines=Math.max(lines,lineCount);}
                }
                row.setHeightInPoints(Math.min(400,Math.max(22,14*lines+8)));
            }
            if(!data.rows().isEmpty())sheet.setAutoFilter(new CellRangeAddress(headerIndex,rowIndex-1,0,HEADERS.length-1));
            Row totals=sheet.createRow(rowIndex);merged(sheet,totals,0,5,"Total Page Count",title);
            Cell sum=totals.createCell(6);sum.setCellStyle(title);
            write(sum,data.pages()==null?"—":data.pages());
            merged(sheet,totals,7,8,"Remaining Pages",title);
            Cell remaining=totals.createCell(9);remaining.setCellStyle(style(wb,"fef3c7","000000",true,false));
            write(remaining,data.remainingPages()==null?"—":data.remainingPages());
            merged(sheet,totals,10,HEADERS.length-1,data.totalsRemark(),data.excessPages()>0?style(wb,"fef2f2","b91c1c",true,false):title);
            if(data.excessPages()>0)totals.setHeightInPoints(30);
            merged(sheet,sheet.createRow(rowIndex+1),0,HEADERS.length-1,INTERNAL,header);
            sheet.createFreezePane(0,headerIndex+1);sheet.setFitToPage(true);sheet.getPrintSetup().setLandscape(true);sheet.getPrintSetup().setFitWidth((short)1);sheet.getPrintSetup().setFitHeight((short)0);
            sheet.setRepeatingRows(new CellRangeAddress(headerIndex-1,headerIndex,-1,-1));
            wb.write(out);return out.toByteArray();
        }
    }

    private static BaseFont pdfFont() throws Exception {
        String win=System.getenv("WINDIR");List<String> paths=new ArrayList<>();if(win!=null)paths.add(Path.of(win,"Fonts","arial.ttf").toString());
        paths.add("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf");paths.add("/usr/share/fonts/truetype/liberation2/LiberationSans-Regular.ttf");paths.add("/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf");
        for(String path:paths)if(Files.isRegularFile(Path.of(path)))try{return BaseFont.createFont(path,BaseFont.IDENTITY_H,BaseFont.EMBEDDED);}catch(Exception ignored){}
        return BaseFont.createFont(BaseFont.HELVETICA,BaseFont.WINANSI,BaseFont.NOT_EMBEDDED);
    }
    private static Font font(BaseFont bf,float size,boolean bold,String fg){return new Font(bf,size,bold?Font.BOLD:Font.NORMAL,color(fg));}
    private static PdfPCell pdfCell(String s,BaseFont bf,float size,boolean bold,String bg,String fg,String border) {
        PdfPCell c=new PdfPCell(new Phrase(s,font(bf,size,bold,fg)));c.setHorizontalAlignment(Element.ALIGN_CENTER);c.setVerticalAlignment(Element.ALIGN_MIDDLE);c.setPadding(5);c.setBackgroundColor(color(bg));c.setBorderColor(color(border));c.setBorderWidth(.5f);return c;
    }
    // PDF-only sizing. Use the same font and padding as the actual cells.
    private static final float PDF_TABLE_FONT=9f, PDF_TABLE_PADDING=3f, PDF_WIDTH_ALLOWANCE=3f;
    private static final String[] PDF_HEADERS={"S.No.","File Split","ISBN","File/Article","Start\nPage","End\nPage","Total\nPages","Employee\nAssigned","Process","QC / VALID\nEmployee","Task\nCreator","Assigned Date","Due Date","Start Time","End Time","Status","Task Creation\nStatus","Note"};
    private static final Set<Integer> PDF_FLEXIBLE=Set.of(1,3,7,8,9,10,17);

    private static float pdfTextWidth(BaseFont bf,String value,boolean bold) {
        float width=0;
        for(String line:value.split("\\R",-1))width=Math.max(width,bf.getWidthPoint(line,PDF_TABLE_FONT));
        // Simulated bold extends slightly beyond the regular font's advance widths.
        return width*(bold?1.03f:1f)+2*PDF_TABLE_PADDING+PDF_WIDTH_ALLOWANCE;
    }
    private static String pdfWorkValue(int column,Object value) {
        return (column==13||column==14||column==17)&&Objects.toString(value,"").isBlank()?"":text(value);
    }
    static float[] pdfColumnWidths(ReportData data,BaseFont bf,float available) {
        int n=HEADERS.length;
        float[] minimum=new float[n],comfortable=new float[n],preferred=new float[n];
        for(int i=0;i<n;i++)minimum[i]=pdfTextWidth(bf,PDF_HEADERS[i],true);
        // Reserve ordinary identifiers, dates and status words before allocating space to descriptions.
        minimum[2]=Math.max(minimum[2],pdfTextWidth(bf,"0000000000000",false));
        for(int i:new int[]{11,12})minimum[i]=Math.max(minimum[i],pdfTextWidth(bf,"28-Sep-2026",false));
        for(int i:new int[]{13,14})minimum[i]=Math.max(minimum[i],pdfTextWidth(bf,"28-Sep-2026 23:59:59",false));
        for(String label:List.of("FINISH","WIP","PENDING"))minimum[15]=Math.max(minimum[15],pdfTextWidth(bf,label,true));
        for(String label:List.of("Task Created","Not Created"))minimum[16]=Math.max(minimum[16],pdfTextWidth(bf,label,true));
        minimum[6]=Math.max(minimum[6],bf.getWidthPoint(text(data.pages()),10f)*1.03f+2*PDF_TABLE_PADDING+PDF_WIDTH_ALLOWANCE);
        for(Object[] row:data.rows())for(int i=0;i<n;i++) {
            String value=pdfWorkValue(i,row[i]);boolean bold=i==1||i==15||i==16;
            float measured=pdfTextWidth(bf,value,bold);
            if(PDF_FLEXIBLE.contains(i)) {
                // Prefer full values, but do not let one unusually long name consume the page.
                preferred[i]=Math.max(preferred[i],Math.min(measured,available*.24f));
                if(i==3)minimum[i]=Math.max(minimum[i],Math.min(measured,available*.12f));
                for(String word:value.split("\\s+"))
                    comfortable[i]=Math.max(comfortable[i],Math.min(pdfTextWidth(bf,word,bold),available*.075f));
            } else {
                // Reserve actual compact values; very unusual identifiers may still wrap.
                minimum[i]=Math.max(minimum[i],Math.min(measured,available*.11f));
                preferred[i]=Math.max(preferred[i],Math.min(measured,available*.16f));
            }
        }
        for(int i=0;i<n;i++) {
            comfortable[i]=Math.max(comfortable[i],minimum[i]);
            preferred[i]=Math.max(preferred[i],comfortable[i]);
        }
        float[] widths=minimum.clone();float base=0;
        for(float width:minimum)base+=width;
        if(base>available) {
            // Defensive fallback for unusually wide fonts or compact identifiers: retain every column.
            for(int i=0;i<n;i++)widths[i]*=available/base;
            return widths;
        }
        float remaining=pdfDistribute(widths,comfortable,available-base);
        remaining=pdfDistribute(widths,preferred,remaining);
        // Allocate leftover width primarily to descriptive fields, not page numbers or split codes.
        float[] weights={0,.5f,0,3,0,0,0,2,2.5f,2,1,0,0,0,0,0,0,3};
        if(data.rows().stream().noneMatch(r->populated(r[17])))weights[17]=0;
        float weight=0;for(float w:weights)weight+=w;
        for(int i=0;i<n;i++)widths[i]+=remaining*weights[i]/weight;
        return widths;
    }
    private static float pdfDistribute(float[] widths,float[] targets,float available) {
        float demand=0;for(int i=0;i<widths.length;i++)demand+=Math.max(0,targets[i]-widths[i]);
        if(demand<=0||available<=0)return Math.max(0,available);
        float share=Math.min(1f,available/demand);
        for(int i=0;i<widths.length;i++)widths[i]+=Math.max(0,targets[i]-widths[i])*share;
        return Math.max(0,available-demand*share);
    }
    private static PdfPCell pdfWorkCell(String value,BaseFont bf,boolean bold,String bg,String fg) {
        PdfPCell cell=pdfCell(value,bf,PDF_TABLE_FONT,bold,bg,fg,LINE);
        cell.setPaddingLeft(PDF_TABLE_PADDING);cell.setPaddingRight(PDF_TABLE_PADDING);
        // No fixed height and no clipping: iText wraps and expands rows naturally.
        return cell;
    }
    static byte[] pdf(ReportData data) throws Exception {
        return pdf(data,null);
    }
    static byte[] pdf(ReportData data,ProductionValidationService.View checklist) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();Document doc=new Document(PageSize.A3.rotate(),24,24,24,44);
        PdfWriter.getInstance(doc,out);BaseFont bf=pdfFont();doc.open();
        try {
            doc.addTitle(REPORT_TITLE);doc.addAuthor(COMPANY);
            PdfPTable branding=new PdfPTable(new float[]{1,7,1});branding.setWidthPercentage(100);branding.setSpacingAfter(8);branding.setKeepTogether(true);
            PdfPCell logoCell=new PdfPCell();logoCell.setBorder(Rectangle.NO_BORDER);logoCell.setVerticalAlignment(Element.ALIGN_MIDDLE);byte[] mark=logo();
            if(mark!=null){Image image=Image.getInstance(mark);image.scaleToFit(86,52);logoCell.addElement(image);}branding.addCell(logoCell);
            PdfPCell heading=new PdfPCell();heading.setBorder(Rectangle.NO_BORDER);heading.setVerticalAlignment(Element.ALIGN_MIDDLE);
            Paragraph company=new Paragraph(COMPANY,font(bf,19,true,INK));company.setAlignment(Element.ALIGN_CENTER);heading.addElement(company);
            Paragraph title=new Paragraph(REPORT_TITLE,font(bf,15,true,INK));title.setAlignment(Element.ALIGN_CENTER);heading.addElement(title);branding.addCell(heading);
            PdfPCell blank=new PdfPCell();blank.setBorder(Rectangle.NO_BORDER);branding.addCell(blank);doc.add(branding);
            PdfPTable metadata=new PdfPTable(2);metadata.setWidthPercentage(100);metadata.setSpacingAfter(10);
            PdfPCell jobId=pdfCell(data.jobLabel(),bf,10,true,"ffffff",INK,LINE);jobId.setHorizontalAlignment(Element.ALIGN_LEFT);jobId.setBorder(Rectangle.BOTTOM);metadata.addCell(jobId);
            PdfPCell generated=pdfCell("Generated on: "+data.generatedLabel(),bf,10,false,"ffffff",INK,LINE);generated.setHorizontalAlignment(Element.ALIGN_RIGHT);generated.setBorder(Rectangle.BOTTOM);metadata.addCell(generated);doc.add(metadata);
            PdfPTable summary=new PdfPTable(new float[]{1,1.5f,1,1,1,1.3f});summary.setWidthPercentage(100);summary.setSpacingAfter(12);summary.setKeepTogether(true);
            for(int group=0;group<2;group++){
                for(int k=0;k<6;k++){int i=group*6+k;summary.addCell(pdfCell(SUMMARY_LABELS[i].toUpperCase(Locale.ROOT),bf,9,true,"ffffff","000000",LINE));}
                for(int k=0;k<6;k++){
                    int i=group*6+k;Object v=data.summary()[i];String[] badgeColors=summaryPalette(i,v);
                    PdfPCell c=pdfCell("",bf,9,false,"ffffff",INK,LINE);
                    PdfPTable badge=new PdfPTable(1);badge.setWidthPercentage(92);PdfPCell value=pdfCell(text(v),bf,10,true,badgeColors[0],badgeColors[1],LINE);value.setBorder(Rectangle.NO_BORDER);badge.addCell(value);c.addElement(badge);summary.addCell(c);
                }
            }
            doc.add(summary);Paragraph section=new Paragraph("Work Details",font(bf,12,true,INK));section.setSpacingAfter(5);doc.add(section);
            float[] widths=pdfColumnWidths(data,bf,doc.right()-doc.left());
            PdfPTable table=new PdfPTable(widths);table.setWidthPercentage(100);table.setHeaderRows(1);table.setSplitRows(true);table.setSplitLate(false);
            for(int i=0;i<HEADERS.length;i++) {
                if(i==14)continue;
                if(i==13) {
                    // Use one outer header row with a nested two-column header. This keeps
                    // the complete heading together when the table repeats across pages.
                    PdfPTable times=new PdfPTable(new float[]{widths[13],widths[14]});
                    times.setWidthPercentage(100);
                    PdfPCell group=pdfWorkCell("Complete Time",bf,true,HEADER,INK);group.setColspan(2);times.addCell(group);
                    times.addCell(pdfWorkCell("Start Time",bf,true,HEADER,INK));
                    times.addCell(pdfWorkCell("End Time",bf,true,HEADER,INK));
                    PdfPCell nested=new PdfPCell(times);nested.setPadding(0);nested.setBorder(Rectangle.NO_BORDER);nested.setColspan(2);nested.setBackgroundColor(color(HEADER));table.addCell(nested);
                } else table.addCell(pdfWorkCell(PDF_HEADERS[i],bf,true,HEADER,INK));
            }
            for(Object[] row:data.rows())for(int i=0;i<row.length;i++){
                String[] p=palette(i,row[i],data.prefixColors());String value=pdfWorkValue(i,row[i]);
                PdfPCell cell=pdfWorkCell(value,bf,i==1||i==15||i==16,p[0],p[1]);
                if(i==3) {
                    // Prefer a natural filename separator over splitting an identifier mid-segment.
                    Chunk filename=new Chunk(value,font(bf,PDF_TABLE_FONT,false,p[1]));
                    filename.setSplitCharacter((start,current,end,cc,ck)->cc[current]=='_'||DefaultSplitCharacter.DEFAULT.isSplitCharacter(start,current,end,cc,ck));
                    cell.setPhrase(new Phrase(filename));
                }
                if(i==17)cell.setHorizontalAlignment(Element.ALIGN_LEFT);
                table.addCell(cell);
            }
            if(data.rows().isEmpty()){PdfPCell empty=pdfCell("No saved Work Details records.",bf,10,false,"ffffff",MUTED,LINE);empty.setColspan(HEADERS.length);table.addCell(empty);}
            PdfPCell totalLabel=pdfCell("Total Page Count",bf,10,true,HEADER,INK,LINE);totalLabel.setColspan(6);totalLabel.setHorizontalAlignment(Element.ALIGN_RIGHT);table.addCell(totalLabel);
            table.addCell(pdfCell(text(data.pages()),bf,10,true,"e0f2fe","0369a1",LINE));
            PdfPCell remainingLabel=pdfCell("Remaining Pages",bf,10,true,HEADER,INK,LINE);remainingLabel.setColspan(2);remainingLabel.setHorizontalAlignment(Element.ALIGN_RIGHT);table.addCell(remainingLabel);
            table.addCell(pdfCell(text(data.remainingPages()),bf,10,true,"fef3c7","000000",LINE));
            PdfPCell recordCount=pdfCell(data.totalsRemark(),bf,10,true,data.excessPages()>0?"fef2f2":HEADER,data.excessPages()>0?"b91c1c":INK,LINE);recordCount.setColspan(HEADERS.length-10);table.addCell(recordCount);doc.add(table);
            if(checklist!=null){
                doc.newPage();
                addChecklistPages(doc,bf,text(data.summary()[4]),checklist,data.generatedAt());
            }
        } finally {doc.close();}
        // Stamp after pagination so the footer can show the actual total on every page.
        ByteArrayOutputStream finished=new ByteArrayOutputStream();PdfReader reader=new PdfReader(out.toByteArray());
        try {
            PdfStamper stamper=new PdfStamper(reader,finished);
            try {
                int total=reader.getNumberOfPages();
                for(int page=1;page<=total;page++){
                    Rectangle size=reader.getPageSizeWithRotation(page);
                    var canvas=stamper.getOverContent(page);
                    ColumnText.showTextAligned(canvas,Element.ALIGN_LEFT,new Phrase("Generated by: "+data.generatedBy(),font(bf,9,false,MUTED)),24,22,0);
                    ColumnText.showTextAligned(canvas,Element.ALIGN_CENTER,new Phrase(INTERNAL,font(bf,9,false,MUTED)),size.getWidth()/2,22,0);
                    ColumnText.showTextAligned(canvas,Element.ALIGN_RIGHT,new Phrase("Page "+page+" of "+total,font(bf,9,false,MUTED)),size.getWidth()-24,22,0);
                }
            } finally {stamper.close();}
        } finally {reader.close();}
        return finished.toByteArray();
    }

    public static class ChecklistPdfException extends RuntimeException {
        public ChecklistPdfException(Throwable cause) { super("Could not generate the Final Checklist PDF.",cause); }
    }

    /** Download the saved checklist snapshot. The caller must first obtain the authorized view. */
    @Transactional(readOnly=true)
    public Download exportChecklist(UUID jobId,UUID assignmentId,ProductionValidationService.View view) {
        // With no assignment ID, export only the entries already authorized by validation.view.
        var selected=assignmentId==null?view.entries():view.entries().stream().filter(e->assignmentId.equals(e.assignmentId())).toList();
        if(assignmentId!=null&&selected.isEmpty()) throw new org.springframework.security.access.AccessDeniedException("No access to this checklist assignment.");
        var scoped=new ProductionValidationService.View(view.items(),selected,view.visible(),view.canUpload(),view.qcStatus(),view.templateVersion(),view.clientName(),view.projectName());
        String jobCode=jobs.getJobById(jobId).getJobIdCode();
        try {
            byte[] bytes=checklistPdf(jobCode,scoped,ZonedDateTime.now(REPORT_ZONE));
            String name=filenamePart(jobCode);if(name.isEmpty())name="Book";
            String file=assignmentId==null?"":filenamePart(selected.get(0).fileName());
            return new Download(assignmentId==null?name+"_Checklist.pdf":name+(file.isEmpty()?"":"_"+file)+"_Final_Checklist.pdf","application/pdf",Base64.getEncoder().encodeToString(bytes));
        } catch(Exception e) {throw new ChecklistPdfException(e);}
    }

    static byte[] checklistPdf(String jobCode,ProductionValidationService.View view,ZonedDateTime generatedAt) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        Document doc=new Document(PageSize.A4.rotate(),30,30,30,30);
        PdfWriter.getInstance(doc,out);BaseFont bf=pdfFont();doc.open();
        try {
            doc.addTitle("Final Validation Checklist");doc.addAuthor(COMPANY);
            addChecklistPages(doc,bf,jobCode,view,generatedAt);
        } finally {doc.close();}
        return out.toByteArray();
    }

    /** Flat record header: avoid nesting a PdfPTable inside a repeating header cell. */
    private static void addChecklistRecordHeader(PdfPTable record,BaseFont bf,String jobCode,ProductionValidationService.View view,
                                                   ProductionValidationService.Item entry,String state) {
        for(String label:List.of("CLIENT","PROJECT","JOB ID","FILE NAME","EMPLOYEE","PROCESS","STATUS")) {
            PdfPCell header=pdfCell(label,bf,9,true,HEADER,INK,LINE);
            header.setPadding(6);record.addCell(header);
        }
        String[] client=summaryPalette(0,view.clientName());
        String[] project=summaryPalette(1,view.projectName());
        String[] status=entry.approved()?new String[]{"dcfce7","166534"}:entry.ready()?new String[]{"fef3c7","92400e"}:new String[]{"ffedd5","9a3412"};
        Object[] values={view.clientName(),view.projectName(),jobCode,entry.fileName(),entry.employeeName(),entry.processName(),state};
        String[][] palettes={client,project,{"dcfce7","166534"},{"dcfce7","166534"},{"dbeafe","1e40af"},{"e0f2fe","0369a1"},status};
        for(int i=0;i<values.length;i++) {
            PdfPCell value=pdfCell(text(values[i]),bf,10,true,palettes[i][0],palettes[i][1],LINE);
            value.setPadding(6);record.addCell(value);
        }
    }

    private static void addChecklistPages(Document doc,BaseFont bf,String jobCode,ProductionValidationService.View view,ZonedDateTime generatedAt) throws Exception {
        Paragraph company=new Paragraph(COMPANY,font(bf,16,true,INK));company.setAlignment(Element.ALIGN_CENTER);doc.add(company);
        Paragraph heading=new Paragraph("FINAL VALIDATION CHECKLIST",font(bf,16,true,"15803d"));heading.setAlignment(Element.ALIGN_CENTER);heading.setSpacingAfter(6);doc.add(heading);
        if(populated(view.clientName())||populated(view.projectName())) {
            Paragraph context=new Paragraph("Client: "+text(view.clientName())+" | Project: "+text(view.projectName()),font(bf,11,true,"166534"));context.setAlignment(Element.ALIGN_CENTER);context.setSpacingAfter(10);doc.add(context);
        }
        Paragraph meta=new Paragraph("Job ID: "+text(jobCode)+" | Generated: "+GENERATED_DATE.format(generatedAt.withZoneSameInstant(REPORT_ZONE))+" | Template version: "+view.templateVersion(),font(bf,10,false,MUTED));meta.setSpacingAfter(12);doc.add(meta);
        if(view.entries().isEmpty()) {doc.add(new Paragraph("No checklist assignments available for this report.",font(bf,11,false,INK)));return;}
        int validationNumber=0;
        for(var entry:view.entries()) {
            PdfPTable table=new PdfPTable(new float[]{1.05f,1.15f,1.05f,1.5f,1.25f,1.35f,1.4f});table.setWidthPercentage(100);table.setSplitRows(true);table.setSplitLate(false);table.setSpacingAfter(18);
            PdfPCell section=pdfCell("VALIDATION "+(++validationNumber),bf,11,true,"dcfce7","166534",LINE);
            section.setColspan(7);section.setHorizontalAlignment(Element.ALIGN_LEFT);section.setPadding(7);table.addCell(section);
            long checked=java.util.stream.IntStream.range(0,view.items().size()).filter(i->(entry.checkedMask()&(1<<i))!=0).count();
            String state=entry.approved()?"Approved":entry.ready()?"Awaiting Approval":"Pending";
            addChecklistRecordHeader(table,bf,jobCode,view,entry,state);
            String approval=entry.approved()&&entry.approvedAt()!=null?" | Approved on: "+GENERATED_DATE.format(entry.approvedAt().atZoneSameInstant(REPORT_ZONE)):"";
            PdfPCell info=pdfCell("Checklist progress: "+checked+" / "+view.items().size()+approval,bf,10,true,"f0fdf4","166534",LINE);info.setColspan(7);info.setHorizontalAlignment(Element.ALIGN_LEFT);table.addCell(info);
            table.addCell(pdfCell("S.No.",bf,10,true,HEADER,INK,LINE));
            PdfPCell itemHeading=pdfCell("Checklist Item",bf,10,true,HEADER,INK,LINE);itemHeading.setColspan(5);table.addCell(itemHeading);
            table.addCell(pdfCell("Result",bf,10,true,HEADER,INK,LINE));
            table.setHeaderRows(5);
            if(view.items().isEmpty()){
                PdfPCell empty=pdfCell("No checklist items available.",bf,10,false,"ffffff",MUTED,LINE);empty.setColspan(7);table.addCell(empty);
            }
            for(int i=0;i<view.items().size();i++) {
                boolean done=(entry.checkedMask()&(1<<i))!=0;
                String bg=done?"f0fdf4":"ffffff";
                table.addCell(pdfCell(String.valueOf(i+1),bf,10,false,bg,INK,LINE));
                PdfPCell item=pdfCell(view.items().get(i),bf,10,false,bg,INK,LINE);item.setColspan(5);item.setHorizontalAlignment(Element.ALIGN_LEFT);table.addCell(item);
                table.addCell(pdfCell(done?"[X] Checked":"[ ] Unchecked",bf,10,true,done?"dcfce7":"fef3c7",done?"166534":"92400e",LINE));
            }
            doc.add(table);
        }
    }

}

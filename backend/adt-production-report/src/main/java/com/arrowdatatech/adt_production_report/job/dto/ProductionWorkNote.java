package com.arrowdatatech.adt_production_report.job.dto;

import java.time.OffsetDateTime;

public record ProductionWorkNote(String content, long revision, String updatedBy, OffsetDateTime updatedAt) {
    public static final int MAX_LENGTH = 10000;
    public static ProductionWorkNote empty() { return new ProductionWorkNote("",0,null,null); }
    public record Change(String content, Long revision) {}
}

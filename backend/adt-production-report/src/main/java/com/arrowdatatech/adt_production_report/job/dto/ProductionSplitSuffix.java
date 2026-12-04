package com.arrowdatatech.adt_production_report.job.dto;

import java.util.UUID;

/** The code is immutable for existing allocations; renaming retires the old code. */
public record ProductionSplitSuffix(UUID id, String category, String code, String name,
                                    String numbering, boolean active, boolean deleted) {
    public ProductionSplitSuffix(UUID id, String category, String code, String name,
                                 String numbering, boolean active) {
        this(id,category,code,name,numbering,active,false);
    }
}

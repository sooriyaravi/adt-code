package com.arrowdatatech.adt_production_report.job.dto;

import java.util.UUID;

/** Source PDF metadata only. PDF bytes are not uploaded or stored. */
public record ProductionSourceFile(UUID id, String filename, Integer pageCount, Boolean detected) {
    public ProductionSourceFile(UUID id,String filename,Integer pageCount){this(id,filename,pageCount,null);}
}

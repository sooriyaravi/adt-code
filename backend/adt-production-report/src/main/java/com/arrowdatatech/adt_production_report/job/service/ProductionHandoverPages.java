package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.workwise.service.CompletedPageRanges;

final class ProductionHandoverPages {
    record Partition(int original, int completed, int remaining, String completedRange, String remainingRange) {}
    static Partition validate(String scope, Integer total, Integer assigned, Integer done, String known, int from, int to) {
        int[] bounds=CompletedPageRanges.bounds(scope,total);
        if(bounds==null || assigned==null || done==null || done<0 || done>=assigned || (long)bounds[1]-bounds[0]+1!=assigned)
            throw new BadRequestException("The allocation must have an exact page range and unfinished pages.");
        long expected=(long)bounds[0]+done;
        if(from!=expected || to!=bounds[1]) throw new BadRequestException("Confirm the exact remaining contiguous range. Non-contiguous transfers require review.");
        if(known!=null&&!known.isBlank()) {
            if(done==0) throw new BadRequestException("Recorded completed ranges conflict with the page count.");
            var ranges=new java.util.TreeMap<Integer,Integer>();
            long knownCount=0;
            for(String part:known.split(",",-1)) {
                String v=part.strip();
                int[] r=CompletedPageRanges.bounds(v.contains("-")||v.contains("–")?v:v+"-"+v,null);
                if(r==null||r[0]<bounds[0]||r[1]>=from) throw new BadRequestException("Recorded completed ranges overlap the proposed transfer.");
                var floor=ranges.floorEntry(r[0]); var ceil=ranges.ceilingEntry(r[0]);
                if((floor!=null&&floor.getValue()>=r[0])||(ceil!=null&&ceil.getKey()<=r[1])) throw new BadRequestException("Recorded completed ranges overlap.");
                ranges.put(r[0],r[1]); knownCount+=(long)r[1]-r[0]+1;
                if(knownCount>done) throw new BadRequestException("Recorded completed ranges conflict with the page count.");
            }
        }
        return new Partition(assigned,done,assigned-done,done==0?null:bounds[0]+"-"+(from-1),from+"-"+to);
    }
}

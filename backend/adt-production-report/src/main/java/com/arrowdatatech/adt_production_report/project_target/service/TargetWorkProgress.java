package com.arrowdatatech.adt_production_report.project_target.service;

import java.util.*;

/** Pure book-level workload aggregation. Never use this as billable output. */
final class TargetWorkProgress {
    record Slice(String source, Integer start, Integer end, Integer pages, Integer remaining) {}
    record Range(String source, int start, int end) {}
    record Totals(Integer completed, Integer remaining) {}
    static Totals calculate(Integer original, List<Slice> slices) {
        if (original == null || original < 0) return new Totals(null, null);
        if (slices.isEmpty()) return new Totals(0, original);
        Map<Range,Integer> ranges = new HashMap<>();
        boolean knownSource = slices.stream().anyMatch(s -> s.source()!=null);
        for (Slice s : slices) {
            if (s.pages()==null || s.pages()<1 || s.remaining()==null || s.remaining()<0 || s.remaining()>s.pages()) return new Totals(null,null);
            if (s.start()==null || s.end()==null) {
                if (slices.size()!=1 || s.pages()>original) return new Totals(null,null);
                int completed=s.pages()-s.remaining();
                return new Totals(completed,original-completed);
            }
            if (knownSource && s.source()==null || s.start()<1 || (long)s.end()-s.start()+1!=s.pages()) return new Totals(null,null);
            Range range=new Range(s.source(),s.start(),s.end());
            ranges.merge(range,s.remaining(),Math::max);
        }
        List<Range> sorted=new ArrayList<>(ranges.keySet());
        sorted.sort(Comparator.comparing(Range::source,Comparator.nullsFirst(Comparator.naturalOrder())).thenComparingInt(Range::start));
        Range prev=null; long covered=0, completed=0;
        for (Range r: sorted) {
            if (prev!=null && Objects.equals(prev.source(),r.source()) && r.start()<=prev.end()) return new Totals(null,null);
            long pages=(long)r.end()-r.start()+1;
            covered+=pages; completed+=pages-ranges.get(r); prev=r;
        }
        if (covered>original) return new Totals(null,null);
        return new Totals((int)completed,original-(int)completed);
    }
}

package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import java.util.*;

public final class CompletedPageRanges {
    private CompletedPageRanges() {}
    public static int[] bounds(String assigned, Integer total) {
        if (assigned == null) return null;
        if ("All Pages".equalsIgnoreCase(assigned.trim()) && total != null && total > 0) return new int[]{1,total};
        if (!assigned.trim().matches("[0-9]+\\s*[-–]\\s*[0-9]+")) return null;
        try {
            String[] parts = assigned.trim().split("\\s*[-–]\\s*");
            int a = Integer.parseInt(parts[0]), b = Integer.parseInt(parts[1]);
            return a > 0 && b >= a ? new int[]{a,b} : null;
        } catch (NumberFormatException e) { return null; }
    }
    public static String append(String existing, String entered, int pages, int[] bounds) {
        if (entered == null || entered.isBlank()) return existing; // older clients and unknown historical ranges
        if (bounds == null || pages <= 0) throw new BadRequestException("Completed range requires a known allocation and positive page count.");
        TreeMap<Integer,Integer> all = new TreeMap<>();
        add(all, existing, bounds);
        long count = add(all, entered, bounds);
        if (count != pages) throw new BadRequestException("Completed range must match the number of pages completed this session.");
        StringJoiner result = new StringJoiner(", ");
        all.forEach((a,b) -> result.add(a.equals(b) ? a.toString() : a + "-" + b));
        return result.toString();
    }
    private static long add(TreeMap<Integer,Integer> all, String text, int[] bounds) {
        if (text == null || text.isBlank()) return 0;
        if (text.length() > 10000) throw new BadRequestException("Page range is too long.");
        long count = 0;
        for (String piece : text.split(",", -1)) {
            String v = piece.trim();
            int[] r = bounds(v.contains("-") || v.contains("–") ? v : v + "-" + v, null);
            if (r == null || r[0] < bounds[0] || r[1] > bounds[1]) throw new BadRequestException("Completed pages must be within the assigned page range.");
            var floor = all.floorEntry(r[0]); var ceil = all.ceilingEntry(r[0]);
            if ((floor != null && floor.getValue() >= r[0]) || (ceil != null && ceil.getKey() <= r[1]))
                throw new BadRequestException("Completed page ranges overlap previously recorded pages.");
            all.put(r[0],r[1]); count += (long)r[1]-r[0]+1;
        }
        return count;
    }
}

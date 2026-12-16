package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ReferenceTypeService {
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<String> list() {
        return jdbc.query("SELECT code FROM job_reference_types WHERE active ORDER BY display_order",
                (rs, row) -> rs.getString(1));
    }

    @Transactional
    public List<String> add(String input) {
        String code = normalize(input);
        int changed = jdbc.update("INSERT INTO job_reference_types(code) VALUES (?) " +
                "ON CONFLICT (code) DO UPDATE SET active = true WHERE NOT job_reference_types.active", code);
        if (changed == 0) throw new BadRequestException("This Ref Type already exists.");
        return list();
    }

    @Transactional
    public List<String> remove(String input) {
        String code = normalize(input);
        int changed = jdbc.update("UPDATE job_reference_types SET active = false WHERE code = ? AND active", code);
        if (changed == 0) throw new BadRequestException("Ref Type not found. Refresh the list and try again.");
        return list();
    }

    public record Entry(String code, String color, boolean active) {}

    @Transactional(readOnly = true)
    public List<Entry> catalog() {
        // Keep retired colours available for historical jobs, not for new selections.
        return jdbc.query("SELECT code, color, active FROM job_reference_types ORDER BY display_order",
                (rs, row) -> new Entry(rs.getString("code"), rs.getString("color"), rs.getBoolean("active")));
    }

    @Transactional
    public List<Entry> addWithColor(String input, String color) {
        String code = normalize(input);
        String validColor = normalizeColor(color);
        add(code);
        jdbc.update("UPDATE job_reference_types SET color = ? WHERE code = ?", validColor, code);
        return catalog();
    }

    @Transactional
    public List<Entry> updateColor(String input, String color) {
        String code = normalize(input);
        String validColor = normalizeColor(color);
        int changed = jdbc.update("UPDATE job_reference_types SET color = ? WHERE code = ? AND active", validColor, code);
        if (changed == 0) throw new BadRequestException("Ref Type not found. Refresh the list and try again.");
        return catalog();
    }

    @Transactional
    public List<Entry> removeFromCatalog(String input) {
        remove(input);
        return catalog();
    }

    static String normalizeColor(String color) {
        if (color == null || !color.matches("#[0-9A-Fa-f]{6}")) {
            throw new BadRequestException("Choose a valid Ref Type colour.");
        }
        return color.toUpperCase(Locale.ROOT);
    }

    static String normalize(String input) {
        String code = input == null ? "" : input.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.equals("-") || code.length() > 50 ||
                code.codePoints().anyMatch(Character::isISOControl)) {
            throw new BadRequestException("Enter a Ref Type of 1–50 characters. The dash is reserved for no selection.");
        }
        return code;
    }
}

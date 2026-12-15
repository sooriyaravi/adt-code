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

    static String normalize(String input) {
        String code = input == null ? "" : input.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.equals("-") || code.length() > 50 ||
                code.codePoints().anyMatch(Character::isISOControl)) {
            throw new BadRequestException("Enter a Ref Type of 1–50 characters. The dash is reserved for no selection.");
        }
        return code;
    }
}

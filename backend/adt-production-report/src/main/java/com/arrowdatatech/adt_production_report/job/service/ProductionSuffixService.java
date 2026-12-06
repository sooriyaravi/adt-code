package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitSuffix;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductionSuffixService {
    private final JdbcTemplate jdbc;
    private static final Set<String> CATEGORIES = Set.of("FM", "BDM", "BKM");
    private static final Set<String> NUMBERING = Set.of("repeat", "always");

    @Transactional(readOnly=true)
    public List<ProductionSplitSuffix> list() {
        return jdbc.query("SELECT id, category, code, name, numbering, active, deleted FROM production_split_suffixes WHERE NOT (category='FM' AND code='fm') ORDER BY CASE category WHEN 'FM' THEN 1 WHEN 'BDM' THEN 2 ELSE 3 END, display_order",
            (rs,i)->new ProductionSplitSuffix(rs.getObject("id",UUID.class),rs.getString("category"),rs.getString("code"),rs.getString("name").toUpperCase(Locale.ROOT),rs.getString("numbering"),rs.getBoolean("active"),rs.getBoolean("deleted")));
    }

    static ProductionSplitSuffix validated(ProductionSplitSuffix input) {
        return validated(input,false);
    }
    static ProductionSplitSuffix validated(ProductionSplitSuffix input,boolean catalogChecked) {
        if(input==null || (!catalogChecked && !CATEGORIES.contains(Objects.toString(input.category(),"")))) throw new BadRequestException("Select FM, BDM or BKM.");
        String name=Objects.toString(input.name(),"").strip();
        if(!name.matches("[A-Za-z]{1,30}")) throw new BadRequestException("Enter 1 to 30 letters for the suffix name (no spaces or numbers).");
        if(!NUMBERING.contains(Objects.toString(input.numbering(),""))) throw new BadRequestException("Select a numbering rule.");
        String code=name.toLowerCase(Locale.ROOT);
        if(input.category().equals("FM") && code.equals("fm")) throw new BadRequestException("FM is already a built-in classification, not a suffix.");
        return new ProductionSplitSuffix(input.id(),input.category(),code,name.toUpperCase(Locale.ROOT),input.numbering(),input.active());
    }

    @Transactional
    public void save(UUID id,ProductionSplitSuffix input) {
        if(input==null || jdbc.query("SELECT code FROM production_split_prefixes WHERE code=? AND NOT deleted FOR SHARE",(r,i)->r.getString(1),input.category()).isEmpty()) throw new BadRequestException("Select an existing prefix.");
        var value=validated(input,true);
        if(id==null) { insert(value); return; }
        var existing=jdbc.query("SELECT category,code FROM production_split_suffixes WHERE id=? AND NOT deleted FOR UPDATE",(rs,i)->List.of(rs.getString(1),rs.getString(2)),id);
        if(existing.isEmpty()) throw new BadRequestException("Suffix not found.");
        if(existing.get(0).equals(List.of("FM","fm"))) throw new BadRequestException("FM is a built-in classification.");
        if(!existing.get(0).get(0).equals(value.category())) throw new BadRequestException("A saved suffix cannot change category.");
        if(!existing.get(0).get(1).equals(value.code())) {
            // Keep the historical code and numbering available to already-saved rows.
            insert(value);
            jdbc.update("UPDATE production_split_suffixes SET active=false WHERE id=?",id);
        } else {
            jdbc.update("UPDATE production_split_suffixes SET name=?, numbering=?, active=? WHERE id=?",value.name(),value.numbering(),value.active(),id);
        }
    }

    private void insert(ProductionSplitSuffix value) {
        int count=jdbc.update("INSERT INTO production_split_suffixes(id,category,code,name,numbering,active) VALUES (?,?,?,?,?,?) ON CONFLICT (category,code) DO UPDATE SET id=EXCLUDED.id, name=EXCLUDED.name, numbering=EXCLUDED.numbering, active=EXCLUDED.active, deleted=false, display_order=EXCLUDED.display_order WHERE production_split_suffixes.deleted",
            UUID.randomUUID(),value.category(),value.code(),value.name(),value.numbering(),value.active());
        if(count==0) throw new BadRequestException("This suffix already exists. Edit or reactivate it instead.");
    }

    @Transactional
    public void delete(UUID id) {
        // Keep the code and numbering for existing records and reject new selections of deleted codes.
        if(jdbc.update("UPDATE production_split_suffixes SET active=false, deleted=true WHERE id=? AND NOT deleted AND NOT (category='FM' AND code='fm')",id)==0)
            throw new BadRequestException("Suffix not found or cannot be deleted.");
    }
}

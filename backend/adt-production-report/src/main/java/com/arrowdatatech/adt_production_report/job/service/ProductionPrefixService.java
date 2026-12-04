package com.arrowdatatech.adt_production_report.job.service;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitPrefix;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service @RequiredArgsConstructor
public class ProductionPrefixService {
 private final JdbcTemplate jdbc;
 @Transactional(readOnly=true)
 public List<ProductionSplitPrefix> list() {return jdbc.query("SELECT code,color,active,deleted FROM production_split_prefixes ORDER BY display_order",(r,i)->new ProductionSplitPrefix(r.getString(1),r.getString(2),r.getBoolean(3),r.getBoolean(4)));}
 @Transactional
 public void save(String old,ProductionSplitPrefix input) {
  if(input==null)throw new BadRequestException("Enter a prefix.");
  String code=Objects.toString(input.code(),"").strip().toUpperCase(Locale.ROOT), color=Objects.toString(input.color(),"");
  if(!code.matches("[A-Z]{1,12}")||!color.matches("#[0-9A-Fa-f]{6}"))throw new BadRequestException("Enter 1–12 letters and a valid colour.");
  if(old!=null) {
   var found=jdbc.query("SELECT code FROM production_split_prefixes WHERE code=? AND NOT deleted FOR UPDATE",(r,i)->r.getString(1),old);
   if(found.isEmpty())throw new BadRequestException("Prefix not found.");
   if(old.equals(code)){jdbc.update("UPDATE production_split_prefixes SET color=?,active=? WHERE code=?",color,input.active(),code);return;}
  }
  int n=jdbc.update("INSERT INTO production_split_prefixes(code,color,active) VALUES (?,?,?) ON CONFLICT(code) DO UPDATE SET color=EXCLUDED.color,active=EXCLUDED.active,deleted=false WHERE production_split_prefixes.deleted",code,color,input.active());
  if(n==0)throw new BadRequestException("This prefix already exists.");
  if(old!=null){
   var inherited=jdbc.query("SELECT code,name,numbering,active,deleted FROM production_split_suffixes WHERE category=? AND NOT (category='FM' AND code='fm') AND NOT deleted",(r,i)->new Object[]{r.getString(1),r.getString(2),r.getString(3),r.getBoolean(4),r.getBoolean(5)},old);
   for(Object[] suffix:inherited)jdbc.update("INSERT INTO production_split_suffixes(id,category,code,name,numbering,active,deleted) VALUES(?,?,?,?,?,?,?) ON CONFLICT(category,code) DO NOTHING",UUID.randomUUID(),code,suffix[0],suffix[1],suffix[2],suffix[3],suffix[4]);
   delete(old);
  }
 }
 @Transactional public void delete(String code){if(jdbc.update("UPDATE production_split_prefixes SET active=false,deleted=true WHERE code=? AND NOT deleted",code)==0)throw new BadRequestException("Prefix not found.");}
}

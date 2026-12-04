package com.arrowdatatech.adt_production_report.job.service;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitPrefix;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProductionPrefixServiceTest {
 @Test void customPrefixCanBeAddedAndNormalized(){JdbcTemplate jdbc=mock(JdbcTemplate.class);when(jdbc.update(anyString(),eq("APP"),eq("#0f766e"),eq(true))).thenReturn(1);new ProductionPrefixService(jdbc).save(null,new ProductionSplitPrefix("app","#0f766e",true,false));verify(jdbc).update(contains("ON CONFLICT(code)"),eq("APP"),eq("#0f766e"),eq(true));}
 @Test void deletionRetainsHistoricalCode(){JdbcTemplate jdbc=mock(JdbcTemplate.class);when(jdbc.update(anyString(),eq("APP"))).thenReturn(1);new ProductionPrefixService(jdbc).delete("APP");verify(jdbc).update(contains("active=false,deleted=true"),eq("APP"));}
 @Test void invalidPrefixAndColourRejected(){var service=new ProductionPrefixService(mock(JdbcTemplate.class));assertThrows(BadRequestException.class,()->service.save(null,new ProductionSplitPrefix("A-1","#0f766e",true,false)));assertThrows(BadRequestException.class,()->service.save(null,new ProductionSplitPrefix("APP","red",true,false)));}
}

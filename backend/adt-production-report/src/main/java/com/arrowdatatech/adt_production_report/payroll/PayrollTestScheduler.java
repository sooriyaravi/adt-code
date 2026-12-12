package com.arrowdatatech.adt_production_report.payroll;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.UUID;
@Component
public class PayrollTestScheduler {
    private static final Logger log=LoggerFactory.getLogger(PayrollTestScheduler.class);
    private final PayrollTestService service;
    public PayrollTestScheduler(PayrollTestService service){this.service=service;}
    @Scheduled(fixedDelay=60000,initialDelay=60000)
    public void runDue(){for(UUID id:service.due()){try{service.runScheduled(id);}catch(RuntimeException ex){log.warn("Scheduled payroll simulation failed for batch {}; no live transfer exists.",id);}}}
}

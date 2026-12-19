package com.arrowdatatech.adt_production_report.job.service;

import org.junit.jupiter.api.Test;
import java.time.OffsetDateTime;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static com.arrowdatatech.adt_production_report.job.service.ProductionValidationService.*;

class ProductionValidationRulesTest {
    private Entry entry(String status, boolean complete, int mask, boolean approved, boolean reopened) {
        return new Entry(UUID.randomUUID(),UUID.randomUUID(),"QC","File","Valid",status,complete?UUID.randomUUID():null,mask,approved?OffsetDateTime.now():null,null,reopened,false,ALL);
    }
    @Test void stoppedValidWorkCanBeReviewedWithoutCompletingTask() {
        var pending=entry("In Progress",true,ALL,false,false);
        assertTrue(pending.ready()); assertFalse(pending.approved()); assertEquals("In Progress",pending.displayStatus());
        assertFalse(entry("In Progress",false,ALL,false,false).ready());
        assertFalse(entry("Pending",true,ALL,false,false).ready());
    }
    @Test void onlyStagedSingleJobWorkCanResumeChecklist() {
        assertTrue(entry("In Progress",true,0,false,false).awaitingApproval());
        assertTrue(entry("In Progress",true,ALL,false,false).awaitingApproval());
        assertFalse(entry("In Progress",false,0,false,false).awaitingApproval());
        assertFalse(entry("Pending",true,0,false,false).awaitingApproval());
        assertFalse(entry("Completed",true,ALL,true,false).awaitingApproval());
        var multiJob=new Entry(UUID.randomUUID(),UUID.randomUUID(),"QC","File","Valid","In Progress",UUID.randomUUID(),0,null,null,false,true,ALL);
        assertFalse(multiJob.awaitingApproval());
    }
    @Test void fullyCheckedButNotApprovedStillWip() {
        assertEquals("In Progress",entry("In Progress",true,ALL,false,false).displayStatus());
        assertFalse(entry("In Progress",true,ALL-1,true,false).approved());
        assertFalse(entry("In Progress",true,ALL,true,false).approved());
    }
    @Test void workwiseCompletionRequiresApproval() { assertEquals("In Progress",entry("Completed",true,ALL,false,false).displayStatus()); }
    @Test void allChecksAndApprovalFinish() { assertEquals("Completed",entry("Completed",true,ALL,true,false).displayStatus()); }
    @Test void missingCheckboxOrCompletionBlocksApproval() { assertFalse(entry("Completed",true,ALL-1,true,false).approved());assertFalse(entry("Completed",false,ALL,true,false).approved()); }
    @Test void reopenReturnsPending() { assertEquals("Pending",entry("Completed",true,0,false,true).displayStatus()); }
    @Test void customTemplateRequiresEveryItem() {
        var template=new Template(2,java.util.List.of("One","Two","Three"));
        assertEquals(7,template.mask());
        var incomplete=new Entry(UUID.randomUUID(),UUID.randomUUID(),"QC","File","Valid","Completed",UUID.randomUUID(),3,OffsetDateTime.now(),null,false,false,template.mask());
        assertFalse(incomplete.approved());
        var complete=new Entry(UUID.randomUUID(),UUID.randomUUID(),"QC","File","Valid","Completed",UUID.randomUUID(),7,OffsetDateTime.now(),null,false,false,template.mask());
        assertTrue(complete.approved());
    }
    @Test void maximumTemplateMaskFitsInteger() { assertEquals(1073741823,new Template(3,java.util.Collections.nCopies(30,"Item")).mask()); }
    @Test void pendingUsesFullCount() { assertEquals(new Remaining(50,"pending"),remaining(50,false,"Pending",new Progress(0,false,false),false,"Pending")); }
    @Test void holdUsesCumulativeProgress() { assertEquals(new Remaining(30,"hold"),remaining(50,false,"In Progress",new Progress(20,true,false),false,"In Progress")); }
    @Test void holdWithZeroCompletedIsAmber() { assertEquals(new Remaining(50,"hold"),remaining(50,false,"In Progress",new Progress(0,true,false),false,"In Progress")); }
    @Test void finishUsesZero() { assertEquals(new Remaining(0,"finish"),remaining(50,false,"Completed",new Progress(50,true,true),false,"Completed")); }
    @Test void validationWaitingIsNotGreen() { assertEquals(new Remaining(50,"hold"),remaining(50,false,"Completed",new Progress(50,false,true),true,"In Progress")); }
    @Test void ambiguousMultiJobDoesNotCopyCombinedCount() { assertNull(remaining(50,true,"In Progress",new Progress(20,true,false),false,"In Progress").pages()); }
    @Test void manualCompletionIsNotWorkwiseCompletion() { assertEquals(new Remaining(50,"pending"),remaining(50,false,"Completed",new Progress(0,false,false),false,"Completed")); }
    @Test void taskSharedReviewersAreNotDoubleCounted() {
        assertEquals(new Remaining(30,"hold"),taskRemaining(java.util.List.of(new Remaining(30,"hold"),new Remaining(0,"finish")),false,50));
    }
    @Test void taskHandoverSuccessorsSumTheirDisjointRemainingPages() {
        assertEquals(new Remaining(30,"hold"),taskRemaining(java.util.List.of(new Remaining(20,"hold"),new Remaining(10,"pending")),true,50));
    }
    @Test void taskAllApprovedAndFinishedIsGreenZero() {
        assertEquals(new Remaining(0,"finish"),taskRemaining(java.util.List.of(new Remaining(0,"finish"),new Remaining(0,"finish")),false,50));
    }
    @Test void taskUnknownProgressDoesNotInventCount() {
        assertNull(taskRemaining(java.util.List.of(new Remaining(null,"pending"),new Remaining(0,"finish")),false,50).pages());
    }
}

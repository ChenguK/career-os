package com.chengukargbo.careeros.applications;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.dto.ApplicationTrackerResponse;
import com.chengukargbo.careeros.applications.tracker.*;
import com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary;
class NeedsYouTrackerProjectionTest {
 @Test void dashboardTotalAndFilteredRowsUseTypedOwnershipNotCoarseStatusOrTaskCount(){
  var user=row("USER",true,"MATERIAL");var system=row("CAREEROS",false,"WRITING_GENERATION");var provider=row("PROVIDER",false,"PROVIDER_VERIFICATION");var submitted=row("TERMINAL",false,"APPLIED");
  var query=new ApplicationTrackerQuery(null,List.of(),List.of(),List.of(),null,null,null,null,null,null,null,"priority","asc",0,1,true);
  var engine=new ApplicationTrackerQueryEngine();var page=engine.execute(List.of(user,system,provider,submitted),query);
  assertThat(page.totalRows()).isEqualTo(1);assertThat(page.content()).containsExactly(user);
  assertThat(engine.executeAll(List.of(user,system,provider,submitted),new ApplicationTrackerQuery(null,List.of(),List.of(),List.of(),null,null,null,null,null,null,null,"priority","asc",0,25,false))).hasSize(4);
 }
 private ApplicationTrackerResponse row(String owner,boolean actionable,String kind){var row=mock(ApplicationTrackerResponse.class);when(row.nextBoundary()).thenReturn(new Boundary(kind,null,"FIXTURE","Fixture",owner,actionable,"Fixture",null,actionable?"PAUSE":"WAIT"));return row;}
}

package com.chengukargbo.careeros.intelligence;
import java.util.*;
/** Model capability only. No provider-browser, approval, material or submission authority. */
public interface WritingIntelligenceProvider {
 enum Capability { KNOWLEDGE_INTERPRETER, ANSWER_WRITER, COVER_LETTER_WRITER, WRITING_CRITIC, SEMANTIC_WRITING_IMPROVEMENTS }
 record Evidence(String id,String kind,String text) {}
 record Request(Capability capability,String question,String controlType,List<Evidence> evidence,
   List<Evidence> styleReferences,String preferences,String priorDraft,List<String> revisionInstructions) {}
 record Claim(String text,String evidenceId,String supportingQuote) {}
 record Result(String text,String strategy,List<String> selectedEvidenceIds,List<Claim> claims,
   List<String> criticFindings,boolean revisionRecommended) {}
 String id();String model();boolean available();Result generate(Request request);
 class Failure extends com.chengukargbo.careeros.common.exception.BusinessValidationException {
  private final String code;
  public Failure(String code,String message){super(message);this.code=code;}
  public String code(){return code;}
 }
}

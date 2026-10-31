package com.chengukargbo.careeros.intelligence;
import java.util.*;import java.util.regex.*;import org.springframework.stereotype.Component;
@Component
public class WritingEvidenceVerifier {
 public enum ClaimStatus { CLAIM_REFERENCE_INVALID, CLAIM_UNSUPPORTED, CLAIM_AMBIGUOUS, CLAIM_SUPPORTED }
 public record ClaimCheck(String text,String evidenceId,ClaimStatus status,String explanation) {}
 public record Outcome(boolean passed,List<String> findings,List<ClaimCheck> claims) {}
 public Outcome verify(WritingIntelligenceProvider.Request packet,WritingIntelligenceProvider.Result draft){
  Map<String,String> evidence=new HashMap<>();packet.evidence().forEach(e->evidence.put(e.id(),e.text()));List<String> findings=new ArrayList<>();
  List<ClaimCheck> checks=new ArrayList<>();if(draft.claims().isEmpty())findings.add("Factual claim coverage has not been established");
  for(var claim:draft.claims()){
   String source=evidence.get(claim.evidenceId());
   ClaimStatus status;String explanation;
   if(source==null||claim.supportingQuote()==null||claim.supportingQuote().isBlank()||!source.contains(claim.supportingQuote())){status=ClaimStatus.CLAIM_REFERENCE_INVALID;explanation="Evidence reference cannot be resolved; this does not establish that the underlying fact is false";}
   else if(claim.text()==null||claim.text().isBlank()||!draft.text().contains(claim.text())){status=ClaimStatus.CLAIM_REFERENCE_INVALID;explanation="Model supplied a paraphrase rather than an exact draft span; factual support is not decided by this formatting defect";}
   else if(source.contains(claim.text())){status=ClaimStatus.CLAIM_SUPPORTED;explanation="Exact draft span appears in the cited source; broader implication still requires review";}
   else {status=ClaimStatus.CLAIM_AMBIGUOUS;explanation="Citation resolves but deterministic matching cannot establish semantic entailment";}
   checks.add(new ClaimCheck(claim.text(),claim.evidenceId(),status,explanation));if(status!=ClaimStatus.CLAIM_SUPPORTED)findings.add(status+": "+explanation);
  }
  for(String selected:draft.selectedEvidenceIds())if(!evidence.containsKey(selected))findings.add("Selected evidence is not in the supplied packet: "+selected);
  Matcher quantities=Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s*(?:years?|months?|%)\\b",Pattern.CASE_INSENSITIVE).matcher(draft.text());
  while(quantities.find())if(packet.evidence().stream().filter(e->e.kind().startsWith("APPLICANT")).noneMatch(e->e.text().contains(quantities.group()))){String span=quantities.group();findings.add("Unsupported quantitative applicant claim: "+span);checks.add(new ClaimCheck(span,null,ClaimStatus.CLAIM_UNSUPPORTED,"Core-extracted quantitative span has no matching applicant evidence"));}
  if(Pattern.compile("(?i)\\b\\d+\\s+years?\\s+(?:of\\s+)?professional").matcher(draft.text()).find()&&packet.evidence().stream().noneMatch(e->e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")&&draft.text().contains(e.text())))findings.add("Professional duration requires separately explicit evidence");
  // Nonprofessional quantities must never be promoted to professional duration.
  Matcher professional=Pattern.compile("(?i)\\b(\\d+(?:\\.\\d+)?)\\s+(years?|months?)\\s+(?:of\\s+)?professional").matcher(draft.text());
  while(professional.find()){
   String quantity=professional.group(1)+" "+professional.group(2).toLowerCase(Locale.ROOT);
   boolean supported=packet.evidence().stream().filter(e->e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")).anyMatch(e->e.text().toLowerCase(Locale.ROOT).contains(quantity+" of professional")||e.text().toLowerCase(Locale.ROOT).contains(quantity+" professional")||e.text().toLowerCase(Locale.ROOT).contains(quantity+" of paid "));
   if(!supported)findings.add("Professional duration differs from the separately verified professional evidence: "+quantity);
  }
  return new Outcome(findings.isEmpty(),List.copyOf(findings),List.copyOf(checks));
 }
}

package com.chengukargbo.careeros.intelligence;
import java.util.*;import java.util.regex.*;import org.springframework.stereotype.Component;
@Component
public class WritingEvidenceVerifier {
 public record Outcome(boolean passed,List<String> findings) {}
 public Outcome verify(WritingIntelligenceProvider.Request packet,WritingIntelligenceProvider.Result draft){
  Map<String,String> evidence=new HashMap<>();packet.evidence().forEach(e->evidence.put(e.id(),e.text()));List<String> findings=new ArrayList<>();
  if(draft.claims().isEmpty())findings.add("Factual claim coverage has not been established");
  for(var claim:draft.claims()){
   String source=evidence.get(claim.evidenceId());
   if(source==null||claim.supportingQuote()==null||claim.supportingQuote().isBlank()||!source.contains(claim.supportingQuote()))findings.add("Unverified evidence citation: "+Objects.toString(claim.evidenceId(),"missing"));
   if(claim.text()==null||claim.text().isBlank()||!draft.text().contains(claim.text()))findings.add("Claim is not traceable to exact draft text");
  }
  for(String selected:draft.selectedEvidenceIds())if(!evidence.containsKey(selected))findings.add("Selected evidence is not in the supplied packet: "+selected);
  Matcher quantities=Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s*(?:years?|months?|%)\\b",Pattern.CASE_INSENSITIVE).matcher(draft.text());
  while(quantities.find())if(packet.evidence().stream().filter(e->e.kind().startsWith("APPLICANT")).noneMatch(e->e.text().contains(quantities.group())))findings.add("Unsupported quantitative applicant claim: "+quantities.group());
  if(Pattern.compile("(?i)\\b\\d+\\s+years?\\s+(?:of\\s+)?professional").matcher(draft.text()).find()&&packet.evidence().stream().noneMatch(e->e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")&&draft.text().contains(e.text())))findings.add("Professional duration requires separately explicit evidence");
  return new Outcome(findings.isEmpty(),List.copyOf(findings));
 }
}

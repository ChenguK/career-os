package com.chengukargbo.careeros.humanreview;

import java.util.*;
import com.chengukargbo.careeros.resume.StructuredResume;

/** Selects source records, not claims: zero-relevance records are never a fallback. */
public final class ApplicantEvidenceRetriever {
 public record Match(String kind,String title,StructuredResume.Provenance provenance,int score){}
 public List<Match> retrieve(String question,StructuredResume resume){return retrieve(question,resume,6);}
 private List<Match> retrieve(String question,StructuredResume resume,int limit){
  if(factualOrOpaque(question))return List.of();
  Set<String> query=tokens(question);query.removeAll(Set.of("what","which","have","with","your","you","most","experience","years","many","how","the","do","of","and","in","a","is","are"));
  if(query.contains("frameworks")||query.contains("frontend"))query.addAll(Set.of("react","angular","vue","svelte","javascript","typescript","frontend","ui"));
  if(query.contains("python"))query.addAll(Set.of("python","fastapi","django","flask"));
  List<Match> matches=new ArrayList<>();
  for(var skill:resume.skills())add(matches,"RESUME_SKILL",skill.name(),skill.provenance(),score(query,skill.name()));
  for(var project:resume.projects())add(matches,"RESUME_PROJECT",project.name(),project.provenance(),score(query,String.join(" ",project.technologies()))*3+score(query,project.description()));
  for(var role:resume.employment())add(matches,"RESUME_EMPLOYMENT",role.title()+" at "+role.employer(),role.provenance(),score(query,String.join(" ",role.technologies()))*3+score(query,String.join(" ",role.responsibilities()))+score(query,String.join(" ",role.achievements())));
  return matches.stream().sorted(Comparator.comparingInt(Match::score).reversed()).limit(limit).toList();
 }
 public static boolean factualOrOpaque(String question){return Objects.toString(question,"").matches("(?:id|name):.*")||!new com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver().resolve(question,com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT).requiresHumanConfirmation();}
 /** Uses the same ranking engine with technical role context, rather than broad job prose. */
 public String writingQuery(String question,String job){
  Set<String> direct=tokens(question);direct.remove("");direct.removeAll(Set.of("what","which","have","with","your","you","most","experience","years","months","many","how","the","do","of","and","in","a","is","are","please","indicate","approximately","professional","each","following","tools","technologies","describe","work","skills","would","this","role"));
  Set<String> related=tokens(job);related.retainAll(Set.of("azure","aws","cloud","backend","frontend","fullstack","react","node","express","api","apis","deployment","deployments","javascript","typescript","python","java","sql","docker","kubernetes"));
  direct.addAll(related);return String.join(" ",direct);
 }
 public List<Match> retrieveForWriting(String question,String job,StructuredResume resume){
  var matches=retrieve(writingQuery(question,job),resume,Integer.MAX_VALUE);Set<String> direct=tokens(Objects.toString(com.chengukargbo.careeros.preparation.ExperienceQuestion.requestedSubject(question),""));
  return matches.stream().sorted(Comparator.comparingInt((Match m)->m.score()+directScore(m,resume,direct)*10).reversed()).limit(3).toList();
 }
 private int directScore(Match m,StructuredResume resume,Set<String> direct){
  String source=switch(m.kind()){
   case "RESUME_PROJECT"->resume.projects().stream().filter(p->p.name().equals(m.title())).map(p->p.description()+" "+String.join(" ",p.technologies())).findFirst().orElse("");
   case "RESUME_EMPLOYMENT"->resume.employment().stream().filter(e->(e.title()+" at "+e.employer()).equals(m.title())).map(e->String.join(" ",e.responsibilities())+" "+String.join(" ",e.technologies())).findFirst().orElse("");
   default->m.title();};return score(direct,source);
 }
 private void add(List<Match> out,String kind,String title,StructuredResume.Provenance provenance,int score){if(score>0&&provenance!=null)out.add(new Match(kind,title,provenance,score));}
 private int score(Set<String> query,String source){query=new LinkedHashSet<>(query);query.remove("");Set<String> words=tokens(source);return (int)query.stream().filter(words::contains).count();}
 private Set<String> tokens(String text){return new LinkedHashSet<>(Arrays.asList(Objects.toString(text,"").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+"," ").trim().split(" +")));}
}

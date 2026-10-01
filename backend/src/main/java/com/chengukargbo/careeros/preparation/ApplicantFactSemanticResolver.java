package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Service;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

/** Provider-neutral, conservative semantic grammar for applicant facts, never personal judgments. */
@Service
public class ApplicantFactSemanticResolver {
 public enum Identity { FIRST_NAME,LAST_NAME,FULL_NAME,EMAIL,PHONE,LINKEDIN_URL,GITHUB_URL,PORTFOLIO_URL,CITY,STATE_REGION }
 public record Mapping(Identity identity,String canonicalKey,double confidence,String evidence,boolean requiresHumanConfirmation){}
 private static final Set<String> WRAPPER=Set.of("what","which","is","are","your","you","please","provide","enter","the","a","an","of","to","for","do","live","in","current","primary","personal");
 public Mapping resolve(String label,AnswerType type){
  if(type!=AnswerType.TEXT)return ambiguous("Applicant facts require a compatible text control");
  Set<String> words=new LinkedHashSet<>(Arrays.asList(Objects.toString(label,"").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+"," ").trim().split(" +")));words.removeAll(WRAPPER);
  List<Identity> candidates=new ArrayList<>();
  if(words.contains("linkedin"))candidates.add(Identity.LINKEDIN_URL);
  if(words.contains("github"))candidates.add(Identity.GITHUB_URL);
  if(words.contains("portfolio"))candidates.add(Identity.PORTFOLIO_URL);
  if(words.contains("phone")||words.contains("telephone")||words.contains("mobile")||words.contains("cell"))candidates.add(Identity.PHONE);
  if(words.contains("email")||words.containsAll(Set.of("e","mail")))candidates.add(Identity.EMAIL);
  if(words.contains("city"))candidates.add(Identity.CITY);
  if(words.contains("state")||words.contains("region")||words.contains("province"))candidates.add(Identity.STATE_REGION);
  if(words.contains("name")){if(words.contains("first")||words.contains("given"))candidates.add(Identity.FIRST_NAME);else if(words.contains("last")||words.contains("family")||words.contains("surname"))candidates.add(Identity.LAST_NAME);else candidates.add(Identity.FULL_NAME);}
  if(words.equals(Set.of("surname")))candidates.add(Identity.LAST_NAME);
  if(candidates.size()!=1)return ambiguous("No single canonical applicant fact is identified; composite or ambiguous wording needs review");
  Identity identity=candidates.getFirst();Set<String> permitted=switch(identity){
   case LINKEDIN_URL->Set.of("linkedin","url","profile","account","website","link","address");
   case GITHUB_URL->Set.of("github","url","profile","account","website","link","address");
   case PORTFOLIO_URL->Set.of("portfolio","url","website","link","address","site");
   case PHONE->Set.of("phone","telephone","mobile","cell","number","contact");
   case EMAIL->Set.of("email","e","mail","address");
   case FIRST_NAME->Set.of("first","given","name");case LAST_NAME->Set.of("last","family","surname","name");case FULL_NAME->Set.of("full","complete","name");
   case CITY->Set.of("city","residence");case STATE_REGION->Set.of("state","region","province","residence","or");
  };
  if(!permitted.containsAll(words))return ambiguous("Additional wording changes or obscures the applicant-fact meaning");
  return new Mapping(identity,identity.name().toLowerCase(Locale.ROOT),1.0,"Deterministic semantic applicant-fact grammar: "+String.join(" ",words),false);
 }
 private Mapping ambiguous(String evidence){return new Mapping(null,null,0,evidence,true);}
}

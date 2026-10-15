import { useEffect, useState } from "react";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";
import type { ApprovedAnswer } from "../answers/types/approvedAnswer";
import {getQuestions,answerQuestion,questionAction,type Question} from "./questionsApi";
import ReusableAnswersTable from "./ReusableAnswersTable";

export default function QuestionsPage() {
 const applicationId=Number(new URLSearchParams(window.location.search).get('applicationId'));
 return applicationId>0?<ApplicationQuestionReview applicationId={applicationId}/>:<ReusableQuestionPage/>;
}
function ReusableQuestionPage() {
  const [answers, setAnswers] = useState<ApprovedAnswer[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    let cancelled = false;
    getApprovedAnswers()
      .then((loaded) => { if (!cancelled) setAnswers(loaded); })
      .catch((caught: unknown) => { if (!cancelled) setError(caught instanceof Error ? caught.message : "Reusable answers could not be loaded."); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, []);
  return <main className="questions-page">
    <header><p>Career OS</p><h1>Questions &amp; Answers</h1>
      <p>Your approved reusable answers. Application-specific questions appear in Needs You.</p></header>
    {error && <p role="alert">{error}</p>}
    {loading ? <p>Loading reusable answers…</p> : <ReusableAnswersTable answers={answers} onChange={setAnswers}/>}
  </main>;
}

function ApplicationQuestionReview({applicationId}:{applicationId:number}){
 const [questions,setQuestions]=useState<Question[]>([]),[drafts,setDrafts]=useState<Record<number,string>>({}),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 useEffect(()=>{let active=true;getQuestions(applicationId).then(items=>{if(active)setQuestions(items);}).catch(reason=>{if(active)setError(reason instanceof Error?reason.message:'Questions could not be loaded');});return()=>{active=false;};},[applicationId]);
 async function act(q:Question,approve=false){setBusy(true);setError('');try{const value=approve?await questionAction(q.id,'approve',q.observedFingerprint):await answerQuestion(q.id,drafts[q.id]??q.proposedAnswer??'',q.observedFingerprint);setQuestions(items=>items.map(item=>item.id===q.id?value:item));}catch(reason){setError(reason instanceof Error?reason.message:'The answer could not be saved');}finally{setBusy(false);}}
 function item(q:Question){const draft=drafts[q.id]??q.proposedAnswer??'';const choices=q.options?.filter(o=>o.active)??[];const survey=q.context?.classification==='SURVEY';return <article key={q.id} aria-label={q.questionText}><h3>{q.questionText}</h3><p>{q.context?.sectionLabel|| (survey?'Employer survey':q.context?'Application question':'Legacy question — source metadata unavailable')} · {q.required?'Required':'Optional — you may leave this unanswered'} · {q.answerType.replaceAll('_',' ').toLowerCase()}</p><p>{q.status==='BLOCKED'?'This question is unavailable for answering.':q.status==='APPROVED'?'Approved for this exact question version.':q.status==='ANSWERED'?'Saved; review and approve your final answer.':'Your review is required. No answer has been inferred.'}</p>{q.notes&&<p role="note">{q.notes}</p>}{q.approvedAnswer&&<p><strong>{q.status==='BLOCKED'?'Previously approved answer — historical:':'Approved answer:'}</strong> {q.approvedAnswer}</p>}
 <label>Answer
 {q.answerType==='BOOLEAN'?<select value={draft} onChange={e=>setDrafts(d=>({...d,[q.id]:e.target.value}))}><option value="">Choose an answer</option><option value="true">Yes</option><option value="false">No</option></select>:q.answerType==='SINGLE_SELECT'?<select value={draft} onChange={e=>setDrafts(d=>({...d,[q.id]:e.target.value}))}><option value="">Choose an answer</option>{choices.map(o=><option key={o.externalOptionId} value={o.value}>{o.label}</option>)}</select>:q.answerType==='MULTI_SELECT'?<select multiple value={(()=>{try{return JSON.parse(draft||'[]') as string[];}catch{return [];}})()} onChange={e=>setDrafts(d=>({...d,[q.id]:JSON.stringify(Array.from(e.target.selectedOptions,o=>o.value))}))}>{choices.map(o=><option key={o.externalOptionId} value={o.value}>{o.label}</option>)}</select>:q.answerType==='NUMBER'?<input type="number" value={draft} onChange={e=>setDrafts(d=>({...d,[q.id]:e.target.value}))}/>:<textarea value={draft} onChange={e=>setDrafts(d=>({...d,[q.id]:e.target.value}))}/>}
 </label>{survey&&<p>Supply your own answer. CareerOS does not infer legal, consent, or self-identification answers or generate survey prose. Follow the employer’s original writing instructions.</p>}
 <button type="button" disabled={busy||q.status==='BLOCKED'||q.context?.classification==='UNKNOWN'||!draft.trim()||draft==='[]'} onClick={()=>void act(q)}>Save answer for review</button><button type="button" disabled={busy||q.status==='BLOCKED'||q.context?.classification==='UNKNOWN'||!q.proposedAnswer||q.status==='APPROVED'||draft!==q.proposedAnswer} onClick={()=>void act(q,true)}>Approve final answer</button></article>;}
 return <main><h1>Application questions</h1><p>Answers stay in CareerOS. Approval does not authorize employer-side entry, upload, or submission.</p>{error&&<p role="alert">{error}</p>}<section aria-label="Application questions"><h2>Application questions</h2>{questions.filter(q=>!q.context||q.context.classification==='APPLICATION').map(item)}</section><section aria-label="Employer surveys"><h2>Employer surveys</h2>{questions.filter(q=>q.context?.classification==='SURVEY').map(item)}</section><section aria-label="Unclassified questions"><h2>Unclassified questions</h2>{questions.filter(q=>q.context?.classification==='UNKNOWN').map(item)}</section></main>;
}

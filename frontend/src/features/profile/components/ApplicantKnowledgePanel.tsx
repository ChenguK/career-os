import { useEffect, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";

type Meaning = { firstUseTimeframe?:string; approximateDuration?:string; professionalDuration?:string;
  frequency?:string; recency?:string; usageContexts:string[]; supportingProjects:string[];
  supportingEmployment:string[]; training?:string; interpretations:string[] };
type Knowledge = {id:number;topic:string;kind:string;originalLanguage:string;meaning:Meaning;
  disposition:string;parentRevisionId:number|null;sourceQuestionText:string|null;sourceExecutableAnswer:string|null};
type Style = {sourceKind:string;sourceId:number;title:string;authorship:string;applicationApproved:boolean;
  disposition:string;archetype:string;limitation:string|null;text:string|null};
const emptyMeaning:Meaning={usageContexts:[],supportingProjects:[],supportingEmployment:[],interpretations:[]};

export default function ApplicantKnowledgePanel(){
 const [history,setHistory]=useState<Knowledge[]>([]),[sources,setSources]=useState<Style[]>([]);
 const [topic,setTopic]=useState(""),[kind,setKind]=useState("SKILL"),[original,setOriginal]=useState("");
 const [meaning,setMeaning]=useState<Meaning>(emptyMeaning),[parent,setParent]=useState<number|null>(null);
 const [error,setError]=useState(""),[message,setMessage]=useState(""),[busy,setBusy]=useState(false);
 useEffect(()=>{let live=true;void Promise.all([apiRequest<Knowledge[]>("/api/applicant-knowledge"),apiRequest<Style[]>("/api/writing-style-sources")]).then(([h,s])=>{if(live){setHistory(h);setSources(s);}}).catch(e=>{if(live)setError(e instanceof Error?e.message:"Knowledge could not be loaded");});return()=>{live=false;};},[]);
 async function save(disposition:string){setBusy(true);setError("");try{await apiRequest("/api/applicant-knowledge",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({topic,kind,originalLanguage:original,meaning,disposition,parentRevisionId:parent})});setHistory(await apiRequest<Knowledge[]>("/api/applicant-knowledge"));setMessage(disposition==="SKIPPED"?"Skipped. CareerOS can ask later when an application needs this information.":"Knowledge retained as your approved account. Historical application answers were not changed.");setParent(null);setTopic("");setOriginal("");setMeaning(emptyMeaning);}catch(e){setError(e instanceof Error?e.message:"Knowledge could not be saved");}finally{setBusy(false);}}
 async function choose(source:Style,disposition:string){setBusy(true);setError("");try{setSources(await apiRequest<Style[]>(`/api/writing-style-sources/${source.sourceKind}/${source.sourceId}`,{method:"PUT",headers:{"Content-Type":"application/json"},body:JSON.stringify({disposition,archetype:source.archetype})}));setMessage("Style preference saved separately from application approval.");}catch(e){setError(e instanceof Error?e.message:"Style choice could not be saved");}finally{setBusy(false);}}
 const latest=history.filter(v=>!history.some(next=>next.parentRevisionId===v.id));
 return <section aria-label="Applicant Knowledge" className="applicant-knowledge"><h2>Experience &amp; Knowledge</h2>
  <p>Optional context in your own words. Skip anything you do not want to answer; CareerOS can ask later when an application needs it. General exposure and professional duration are separate.</p>
  <label>Kind <select value={kind} disabled={parent!==null} onChange={e=>setKind(e.target.value)}><option value="SKILL">Skill experience</option><option value="CAREER_STORY">Career story</option></select></label>
  <label>Topic <input value={topic} disabled={parent!==null} onChange={e=>setTopic(e.target.value)} placeholder="Skill, project, motivation, or career goal"/></label>
  <label>Your original description <textarea value={original} onChange={e=>setOriginal(e.target.value)} rows={5}/></label>
  {kind==="SKILL"&&<fieldset><legend>Optional experience prompts</legend><p>Your description stays exactly as entered. These fields are your account, not an AI interpretation; none is required to save or skip.</p><label>How often have you used it?<select value={meaning.frequency??""} onChange={e=>setMeaning(v=>({...v,frequency:e.target.value}))}><option value="">Not specified</option>{["Regularly","Occasionally / on and off","Previously regularly, not recently","Currently learning","Other — describe in your original words"].map(v=><option key={v} value={v}>{v}</option>)}</select></label><p>In what contexts? Choose any that apply.</p>{["Employment","Client work","Personal projects","Training / education","Open source","Other"].map(context=><label key={context}><input type="checkbox" checked={meaning.usageContexts.includes(context)} onChange={e=>setMeaning(v=>({...v,usageContexts:e.target.checked?[...v.usageContexts,context]:v.usageContexts.filter(c=>c!==context)}))}/>{context}</label>)}</fieldset>}
  <details><summary>Optional structured context — keep your original language above</summary>
   {([['firstUseTimeframe','First learned / first used'],['approximateDuration','Approximate general duration'],['professionalDuration','Professional duration — only if separately known'],['frequency','Frequency / on-and-off use'],['recency','Last used'],['training','Education or training']] as const).map(([key,label])=><label key={key}>{label}<input value={meaning[key]??""} onChange={e=>setMeaning(v=>({...v,[key]:e.target.value}))}/></label>)}
   {([['usageContexts','Usage contexts'],['supportingProjects','Supporting projects'],['supportingEmployment','Supporting employment']] as const).map(([key,label])=><label key={key}>{label} (one per line)<textarea value={meaning[key].join("\n")} onChange={e=>setMeaning(v=>({...v,[key]:e.target.value.split("\n").filter(Boolean)}))}/></label>)}
  </details>
  <button disabled={busy||!topic.trim()||!original.trim()} onClick={()=>void save("APPROVED")}>{parent?"Save correction as new revision":"Retain for future applications"}</button>
  <button disabled={busy||!topic.trim()} onClick={()=>void save("SKIPPED")}>Skip for now</button>
  {latest.map(v=><article key={v.id}><h3>{v.topic}</h3><p>{v.disposition}</p><p style={{whiteSpace:"pre-wrap"}}>{v.originalLanguage}</p>{v.sourceQuestionText&&<p>Originally asked: {v.sourceQuestionText} · Executable answer: {v.sourceExecutableAnswer}</p>}<button disabled={busy} onClick={()=>{setTopic(v.topic);setKind(v.kind);setOriginal(v.originalLanguage);setMeaning(v.meaning);setParent(v.id);}}>Correct or refine</button></article>)}
  <details><summary>Knowledge revision history ({history.length})</summary>{history.map(v=><p key={v.id}>Revision {v.id} · {v.topic} · {v.disposition} · {v.originalLanguage}</p>)}</details>
  <h2>Writing-style references</h2><p>Application approval does not mean style approval. Only sources you explicitly choose are supplied to writing generation, with their authorship disclosed.</p>
  {sources.map(s=><article key={`${s.sourceKind}:${s.sourceId}`}><h3>{s.title}</h3><p>{s.sourceKind} {s.sourceId} · {s.authorship} · {s.disposition}</p>{s.limitation&&<p>{s.limitation}</p>}{s.authorship!=="USER_AUTHORED"&&!s.limitation&&<p>This source is not established as personally authored writing. Approval alone does not make it eligible as your writing-style reference.</p>}{s.text&&<details><summary>View existing writing</summary><p style={{whiteSpace:"pre-wrap"}}>{s.text}</p></details>}<button disabled={busy||!!s.limitation||!s.text||s.authorship!=="USER_AUTHORED"} onClick={()=>void choose(s,"USE")}>Use as writing-style reference</button><button disabled={busy} onClick={()=>void choose(s,"DO_NOT_USE")}>Do not use as writing-style reference</button><button disabled={busy} onClick={()=>void choose(s,"UNDECIDED")}>Not yet decided</button></article>)}
  {message&&<p role="status">{message}</p>}{error&&<p role="alert">{error}</p>}
 </section>;
}

import { useEffect, useRef, useState } from "react";
import WritingProviderDisclosure from "./WritingProviderDisclosure";
import {
  approveWritingSample, copyWritingSample, generateWritingArtifact, generateWritingDraft, generateBasicWritingDraft,
  openWritingWorkspace, runWritingCheck, saveWritingWorkspace,
  selectWritingArtifact, writingArtifactDownloadUrl,
  type WritingReference, type WritingWorkspace as Workspace,
} from "../api/applicationsApi";

export default function WritingWorkspace({applicationId,taskId,onReady}:{applicationId:number;taskId:number;onReady:()=>void}) {
  const [data,setData]=useState<Workspace|null>(null),[text,setText]=useState("");
  const [error,setError]=useState(""),[busy,setBusy]=useState(false),[preview,setPreview]=useState(false),[saved,setSaved]=useState(true);
  const [sampleTitle,setSampleTitle]=useState(""),[archetypes,setArchetypes]=useState<string[]>([]);
  const loaded=useRef(false);
  useEffect(()=>{void openWritingWorkspace(applicationId,taskId).then(value=>{setData(value);setText(value.content);loaded.current=true;}).catch(reason=>setError(message(reason)));},[applicationId,taskId]);
  useEffect(()=>{if(!data||!loaded.current||text===data.content)return;setSaved(false);const timer=window.setTimeout(()=>void saveWritingWorkspace(applicationId,data.id,text).then(value=>{setData(value);setSaved(true);}).catch(reason=>setError(message(reason))),700);return()=>window.clearTimeout(timer);},[applicationId,data,text]);
  async function persist(){if(!data)return data;const value=text===data.content?data:await saveWritingWorkspace(applicationId,data.id,text);setData(value);setSaved(true);return value;}
  async function action(work:(current:Workspace)=>Promise<Workspace>){setBusy(true);setError("");try{const current=await persist();if(current){const next=await work(current);setData(next);setText(next.content);setSaved(true);}}catch(reason){setError(message(reason));}finally{setBusy(false);}}
  if(!data)return <section className="writing-workspace"><p role={error?"alert":"status"}>{error||"Opening writing workspace…"}</p></section>;
  const prohibited=data.aiPolicy==="AI_PROHIBITED";
  const evidence=data.currentGenerationEvidenceJson?JSON.parse(data.currentGenerationEvidenceJson):null;
  return <section className="writing-workspace" aria-label="Writing workspace">
    <header>
      <WritingProviderDisclosure applicationId={applicationId}/>
      <p className={`writing-policy ${prohibited?"writing-policy--human":""}`}><strong>{prohibited?"This application does not allow AI to write this response.":data.aiPolicy==="AI_ALLOWED"?"AI writing assistance is permitted.":"The employer’s AI policy is not explicit."}</strong><br/>{prohibited?"CareerOS won’t write it for you. Use the verified information and your own prior writing below to build it yourself.":"Your editable text remains authoritative; generated files are copies of that text."}</p>
      <h4>Employer is asking for</h4><p>{data.employerInstruction}</p><p>{data.requestType.replaceAll("_"," ")} · Authorship: {data.authorship}</p>
    </header>
    <div className="writing-layout">
      <aside><Support title="Relevant parts of your résumé" values={data.applicantFacts}/><Support title="Company context" values={data.companyContext}/><Support title="Possible stories/projects" values={data.possibleStories}/>{data.samples.length>0&&<section><h4>Your previous writing</h4>{data.samples.map(sample=><article key={sample.id}><strong>{sample.title}</strong><p>{sample.archetypes.join(" · ")}</p><button type="button" disabled={busy} onClick={()=>void action(current=>copyWritingSample(applicationId,current.id,sample.id))}>Use as starting point</button></article>)}</section>}</aside>
      <main><label htmlFor={"writing-"+data.id}>Your writing</label><textarea id={"writing-"+data.id} value={text} onChange={event=>setText(event.target.value)} rows={24} spellCheck/><p aria-live="polite">{countWords(text)} words · {text.length} characters · {saved?"Saved":"Saving…"}</p>
        {data.firstGeneratedDraft&&<details><summary>CareerOS first generated draft — preserved unchanged</summary><pre style={{whiteSpace:"pre-wrap"}}>{data.firstGeneratedDraft}</pre><p>{countWords(data.firstGeneratedDraft)} words. The editable current version above is separate; this draft has not been approved for upload.</p><button type="button" disabled={busy} onClick={()=>setText("")}>Reject suggestion — write my own</button></details>}
        {evidence&&<section><h4>Why CareerOS wrote this</h4><p>{evidence.firstDraft?.strategy??"CareerOS basic composer — not model-assisted writing"}</p>{evidence.provider&&<p>{evidence.provider} · {evidence.model} · {evidence.automaticRevision?"One automatic revision":"No automatic revision"}</p>}{evidence.limitations?.map((v:string)=><p key={v}>{v}</p>)}<details><summary>View evidence and validation</summary><pre style={{whiteSpace:"pre-wrap"}}>{JSON.stringify(evidence,null,2)}</pre></details></section>}
        {data.generationProvenance&&<details><summary>Generation provenance</summary><ul>{data.generationProvenance.map(value=><li key={value}>{value}</li>)}</ul></details>}
        {data.firstGenerationEvidenceJson&&<details><summary>Immutable first-generation evidence snapshot</summary><pre style={{whiteSpace:"pre-wrap"}}>{JSON.stringify(JSON.parse(data.firstGenerationEvidenceJson),null,2)}</pre></details>}
        <p>Review the editable text before generating a document. Generating a PDF or DOCX records your approval of that text; it does not authorize provider upload or submission.</p>
        {!prohibited&&<details><summary>Basic draft alternative</summary><p>This uses CareerOS’s deterministic composer, not the AI writing agent. It is not equivalent to assisted generation.</p><button disabled={busy} onClick={()=>void action(current=>generateBasicWritingDraft(applicationId,current.id))}>Choose basic draft explicitly</button></details>}
        {prohibited&&<section><h4>Questions to help you start</h4><ul><li>Which verified experience best answers what the employer asked?</li><li>What did you personally do, and what changed because of it?</li><li>Which company principle genuinely connects to that experience?</li></ul><p>Use these only as prompts. Write the response in your own words.</p></section>}
        <div className="writing-actions">{data.aiGenerationAvailable&&<button type="button" disabled={busy} onClick={()=>void action(current=>generateWritingDraft(applicationId,current.id))}>Generate editable draft</button>}<button type="button" onClick={()=>document.execCommand("undo")}>Undo</button><button type="button" onClick={()=>document.execCommand("redo")}>Redo</button><button type="button" onClick={()=>setPreview(value=>!value)}>Preview document</button><button type="button" disabled={busy} onClick={()=>void action(current=>runWritingCheck(applicationId,current.id))}>Run Final Writing Check</button><button type="button" disabled={busy} onClick={()=>void action(current=>generateWritingArtifact(applicationId,current.id,"PDF"))}>Generate PDF</button><button type="button" disabled={busy} onClick={()=>void action(current=>generateWritingArtifact(applicationId,current.id,"DOCX"))}>Generate DOCX</button></div>
        {preview&&<pre className="writing-preview">{text}</pre>}
        {data.checks.length>0&&<section><h4>Writing checks</h4><ul>{data.checks.map(check=><li key={check.key} className={"writing-check writing-check--"+check.category.toLowerCase()}><strong>{check.category==="STYLE"?"Style suggestion":check.category}</strong>: {check.message} <small>{check.state}</small></li>)}</ul></section>}
        {data.artifacts.length>0&&<section><h4>Documents</h4><ul>{data.artifacts.map(artifact=><li key={artifact.id}><strong>{artifact.format}</strong> · {artifact.filename} · {artifact.selected?"Selected for application":"Not selected"} · <a href={writingArtifactDownloadUrl(applicationId,artifact.id)}>Download {artifact.format}</a>{!artifact.selected&&<button type="button" disabled={busy} onClick={()=>void action(current=>selectWritingArtifact(applicationId,current.id,artifact.id))}>Use {artifact.format} for Application</button>}</li>)}</ul><p>Provider upload: Not yet authorized</p></section>}
        <details><summary>Save this as reusable writing</summary><label>Sample title<input value={sampleTitle} onChange={event=>setSampleTitle(event.target.value)} placeholder={data.title}/></label><fieldset><legend>Writing archetypes</legend>{["PERSONAL_NARRATIVE","TECHNICAL","PROJECT_FOCUSED","COMPANY_VALUES","CONCISE","TRADITIONAL"].map(value=><label key={value}><input type="checkbox" checked={archetypes.includes(value)} onChange={event=>setArchetypes(current=>event.target.checked?[...current,value]:current.filter(item=>item!==value))}/>{value.replaceAll("_"," ")}</label>)}</fieldset><button type="button" disabled={busy||!text.trim()} onClick={()=>void action(current=>approveWritingSample(applicationId,current.id,sampleTitle,archetypes))}>Save as writing sample</button></details>
        <section aria-label="Writing status"><h4>Status</h4><ul><li>Writing: {text.trim()?"Complete":"In progress"}</li><li>Review: {data.checks.length?"Checked":"Not checked"}</li><li>PDF: {data.artifacts.some(a=>a.format==="PDF")?"Generated":"Not generated"}</li><li>DOCX: {data.artifacts.some(a=>a.format==="DOCX")?"Generated":"Not generated"}</li><li>Application document: {data.artifacts.some(a=>a.selected)?"Selected":"Not selected"}</li><li>Provider upload: Not authorized</li></ul></section>
        {data.artifacts.some(a=>a.selected)&&<button type="button" onClick={onReady}>Writing complete — return to Needs You</button>}{error&&<p role="alert">{error}</p>}
      </main>
    </div>
  </section>;
}

function Support({title,values}:{title:string;values:WritingReference[]}){return <section><h4>{title}</h4>{values.length?<ul>{values.map((value,index)=><li key={value.kind+"-"+index}><strong>{value.title}</strong><p>{value.text}</p>{value.sourceIdentity?.startsWith("http")&&<a href={value.sourceIdentity} target="_blank" rel="noreferrer">View verified source ↗</a>}</li>)}</ul>:<p>No verified information is available in this category.</p>}</section>}
function countWords(value:string){return value.trim()?value.trim().split(/\s+/).length:0}
function message(reason:unknown){return reason instanceof Error?reason.message:"Writing workspace action failed."}

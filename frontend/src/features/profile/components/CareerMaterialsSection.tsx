import { apiRequest } from "../../../shared/api/apiClient";
import ResumeRoutingEditor from "./ResumeRoutingEditor";
import { type FormEvent, useState } from "react";
import type { CareerMaterial } from "../types/careerMaterial";
import { careerMaterialDownloadUrl, deactivateCareerMaterial, deleteCareerMaterial, setDefaultCareerMaterial, uploadCareerMaterial } from "../api/careerMaterialsApi";

export default function CareerMaterialsSection({materials,onChange}:{materials:CareerMaterial[];onChange:()=>Promise<void>}){
  const [file,setFile]=useState<File|null>(null);const [displayName,setDisplayName]=useState("");
  const [family,setFamily]=useState("");const [seniority,setSeniority]=useState("");const [version,setVersion]=useState("");
  const [notes,setNotes]=useState("");
  const [busy,setBusy]=useState(false);const [error,setError]=useState("");const [message,setMessage]=useState("");
  async function upload(event:FormEvent){event.preventDefault();if(!file)return;setBusy(true);setError("");setMessage("");
    try{await uploadCareerMaterial(file,{displayName,targetJobFamily:family,targetSeniority:seniority,versionLabel:version,notes});await onChange();setFile(null);setDisplayName("");setFamily("");setSeniority("");setVersion("");setNotes("");setMessage("Resume uploaded to CareerOS.");}
    catch(caught){setError(caught instanceof Error?caught.message:"Resume could not be uploaded.");}finally{setBusy(false);}}
  async function action(work:()=>Promise<unknown>,success:string){setBusy(true);setError("");try{await work();await onChange();setMessage(success);}catch(caught){setError(caught instanceof Error?caught.message:"Resume action failed.");}finally{setBusy(false);}}
  async function remove(material: CareerMaterial) {
    setBusy(true);setError("");setMessage("");
    try {
      const impact=await apiRequest<{selections:number;activeSessions:number;approvals:number;uploadAuthorizations:number;selectionEvents:number;shared:boolean}>(
        `/api/applicant-profile/materials/${material.id}/deletion-impact`);
      const references=`${impact.selections} application selections, ${impact.activeSessions} open preparation sessions, ${impact.approvals} approval records, ${impact.uploadAuthorizations} upload authorizations, and ${impact.selectionEvents} selection history events.`;
      if(!window.confirm(`Permanently delete "${material.displayName}" from your library? ${references} Application history is preserved. ${impact.shared || impact.approvals || impact.uploadAuthorizations ? "Stored bytes may be retained for another document or application record." : "CareerOS will attempt to remove the stored file."}`))return;
      const result=await deleteCareerMaterial(material.id);
      await onChange();
      const messages:Record<string,string>={
        REMOVED:"Résumé deleted from your library and its stored file removed.",
        SHARED:"Résumé deleted from your library. A separate document still references the stored file.",
        RETAINED_FOR_APPLICATION_HISTORY:"Résumé deleted from your library. The file is retained for existing application records.",
        CLEANUP_FAILED:"Résumé deleted from your library. CareerOS could not remove the stored file.",
      };
      setMessage(messages[result.bytes]??"Résumé deleted from your library. File erasure was not confirmed.");
    } catch(error) {setError(error instanceof Error?error.message:"Résumé could not be deleted.");}
    finally {setBusy(false);}
  }
  function rename(material: CareerMaterial) {
    const name=window.prompt("Résumé display name",material.displayName)?.trim();
    if(name && name!==material.displayName) void action(() => apiRequest(`/api/applicant-profile/materials/${material.id}`,{
      method:"PATCH",headers:{"Content-Type":"application/json"},body:JSON.stringify({displayName:name}),
    }),"Résumé renamed.");
  }
  function replace(material: CareerMaterial, selected:File) {
    if(!window.confirm("Replace this résumé with a new version? The old version will be archived and existing approvals will still reference it."))return;
    const body=new FormData();
    body.append("file",selected);
    void action(()=>apiRequest(`/api/applicant-profile/materials/${material.id}/replace`,{method:"POST",body}),
      "New résumé version saved. Review its job matches before using it.");
  }
  return <section className="career-materials-manager" aria-labelledby="career-materials-heading"><h2 id="career-materials-heading">Career Materials</h2>
    <p>Upload reusable PDF or DOCX résumés. CareerOS stores them locally and never uploads them to an ATS from this page.</p>
    <form id="upload" onSubmit={upload}><label>Resume file <input type="file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" onChange={e=>{const selected=e.target.files?.[0]??null;setFile(selected);if(selected&&!displayName)setDisplayName(selected.name.replace(/\.(pdf|docx)$/i,""));}} required /></label>
      <label>Display name <input value={displayName} onChange={e=>setDisplayName(e.target.value)} required maxLength={200}/></label>
      <label>Target job family <input value={family} onChange={e=>setFamily(e.target.value)} maxLength={120}/></label>
      <label>Target seniority <input value={seniority} onChange={e=>setSeniority(e.target.value)} maxLength={80}/></label>
      <label>Version label <input value={version} onChange={e=>setVersion(e.target.value)} maxLength={100}/></label>
      <label>Notes <textarea value={notes} onChange={e=>setNotes(e.target.value)} maxLength={2000}/></label>
      <button disabled={busy||!file}>{busy?"Working…":"Upload resume"}</button></form>
    {error&&<p role="alert">{error}</p>}{message&&<p role="status">{message}</p>}
    {materials.length===0?<p>No resume materials uploaded yet.</p>:<ul>{materials.map(material=><li key={material.id}>
      <strong>{material.displayName}</strong>{material.profileDefault?" — Profile default":""}{material.active?" — Active":" — Archived"}<br/>
      {material.originalFilename} · {(material.fileSize/1024).toFixed(1)} KB
      {material.targetJobFamily&&<> · {material.targetJobFamily}</>}{material.targetSeniority&&<> · {material.targetSeniority}</>}
      <p>{material.routing?.primaryFamily || "No approved primary family"}
        {material.routing?.additionalFamilies ? ` · ${material.routing.additionalFamilies} additional families` : ""}
        {material.routing?.current ? " · Routing configured" : " · Routing needs review"}
      </p>
      <div>
        <a href={careerMaterialDownloadUrl(material.id)}>Download</a>
        <button type="button" disabled={busy} onClick={()=>rename(material)}>Rename</button>
        <label>Replace file <input type="file" disabled={busy} accept=".pdf,.docx" onChange={event=>{
          const selected=event.currentTarget.files?.[0];
          event.currentTarget.value="";
          if(selected)replace(material,selected);
        }}/></label>
        {material.active&&!material.profileDefault&&<button type="button" disabled={busy} onClick={()=>void action(()=>setDefaultCareerMaterial(material.id),"Default résumé updated.")}>Set as default</button>}
        {material.active ? <button type="button" disabled={busy} onClick={()=>void action(()=>deactivateCareerMaterial(material.id),"Résumé archived.")}>Archive</button> :
          <button type="button" disabled={busy} onClick={()=>void action(()=>apiRequest(`/api/applicant-profile/materials/${material.id}/restore`,{method:"POST"}),"Résumé restored.")}>Restore</button>}
        <button type="button" disabled={busy} onClick={()=>void remove(material)}>Delete Permanently</button>
      </div>
      {material.active&&<ResumeRoutingEditor material={material} onSaved={onChange}/>}
    </li>)}</ul>}
  </section>;
}

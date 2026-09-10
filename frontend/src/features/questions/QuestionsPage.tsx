import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { getApplications, getApplicationAutomation,
  getApplicationPreparation, getPreparationCompletion,
  getResumeUploadStatus,
  type ApplicationAutomation, type ApplicationPreparation,
  type PreparationCompletion, type ResumeUploadStatus } from "../applications/api/applicationsApi";
import type { Application } from "../applications/types/application";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";
import type { ApprovedAnswer } from "../answers/types/approvedAnswer";
import ReusableAnswersTable from "./ReusableAnswersTable";
import { addTemplates, answerQuestion, createManualQuestion, getQuestions,
  getTemplates, linkApprovedAnswer, questionAction, getPreparationPlan,
  type PreparationPlan, type Question, type Template } from "./questionsApi";
import { approvePreparation, getPreparationApproval, revokePreparationApproval,
  getPreparationWorkflow,savePreparationResponse,approvePreparationResponse,revokePreparationResponse,
  continuePreparation,
  completePreparationReview,
  getResumeUploadEligibility,authorizeResumeUpload,getSubmissionReadiness,authorizeSubmission,
  type PreparationApproval,type PreparationWorkflow } from "./questionsApi";

const humanize = (value: string) => value.toLowerCase().replaceAll("_", " ")
  .replace(/\b\w/g, (character) => character.toUpperCase());

export default function QuestionsPage() {
  const [params] = useSearchParams();
  const focusedId = Number(params.get("applicationId")) || undefined;
  const [targetId, setTargetId] = useState<number | null>(focusedId ?? null);
  const [applications, setApplications] = useState<Application[]>([]);
  const [answers, setAnswers] = useState<ApprovedAnswer[]>([]);
  const [questions, setQuestions] = useState<Question[]>([]);
  const [templates, setTemplates] = useState<Template[]>([]);
  const [selected, setSelected] = useState<number[]>([]);
  const [family, setFamily] = useState("SOFTWARE_ENGINEER");
  const [seniority, setSeniority] = useState("");
  const [manualOpen, setManualOpen] = useState(false);
  const [error, setError] = useState("");
  const [automation, setAutomation] = useState<Record<number, ApplicationAutomation>>({});
  const [plan, setPlan] = useState<PreparationPlan | null>(null);
  const [approval,setApproval]=useState<PreparationApproval|null>(null);
  const [approvalBusy,setApprovalBusy]=useState(false);
  const [preparation,setPreparation]=useState<ApplicationPreparation|null>(null);
  const [completion,setCompletion]=useState<PreparationCompletion|null>(null);
  const [uploadStatus,setUploadStatus]=useState<ResumeUploadStatus|null>(null);
  const [workflow,setWorkflow]=useState<PreparationWorkflow|null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([getQuestions(focusedId), getApplications(), getApprovedAnswers()])
      .then(([loadedQuestions, loadedApplications, loadedAnswers]) => {
        if (cancelled) return;
        setQuestions(loadedQuestions); setApplications(loadedApplications);
        setAnswers(loadedAnswers);
        void Promise.all(loadedApplications.map((application) =>
          getApplicationAutomation(application.id))).then((values) => {
            if (!cancelled) setAutomation(Object.fromEntries(values.map((value) =>
              [value.applicationId, value])));
          });
      }).catch((caught: unknown) => {
        if (!cancelled) setError(caught instanceof Error ? caught.message : "Question Queue could not be loaded.");
      });
    return () => { cancelled = true; };
  }, [focusedId]);

  useEffect(() => {
    let cancelled=false;if(!targetId)return;
    Promise.all([getPreparationPlan(targetId),getPreparationApproval(targetId)]).then(([value,current])=>{if(!cancelled){setPlan(value);setApproval(current);}}).catch((caught:unknown)=>{if(!cancelled)setError(caught instanceof Error?caught.message:"Preparation plan could not be loaded.");});
    return()=>{cancelled=true;};
  },[targetId]);

  useEffect(()=>{
    let cancelled=false;
    if(!targetId)return;
    getApplicationPreparation(targetId).then(async(value)=>{
      const [completed,currentUpload]=value.session?.state==="READY_FOR_REVIEW"
        ? await Promise.all([getPreparationCompletion(targetId,value.session.id),getResumeUploadStatus(targetId)])
        :[null,null];
      if(!cancelled){setPreparation(value);setCompletion(completed);setUploadStatus(currentUpload);}
    }).catch((caught:unknown)=>{if(!cancelled)setError(caught instanceof Error
      ?caught.message:"Preparation status could not be loaded.");});
    return()=>{cancelled=true;};
  },[targetId]);

  useEffect(()=>{let cancelled=false;if(!targetId)return;Promise.resolve(getPreparationWorkflow(targetId))
    .then(value=>{if(!cancelled)setWorkflow(value);}).catch(()=>{if(!cancelled)setWorkflow(null);});
    return()=>{cancelled=true;};},[targetId]);

  const reload = () => getQuestions(focusedId).then(setQuestions);
  const reloadPlan = () => targetId ? Promise.all([getPreparationPlan(targetId).then(setPlan),getPreparationApproval(targetId).then(setApproval)]).then(()=>undefined) : Promise.resolve();
  const replace = (updated: Question) => setQuestions((current) =>
    current.map((question) => question.id === updated.id ? updated : question));
  const groups = questions.reduce((map, question) => {
    const group = map.get(question.applicationId) ?? []; group.push(question);
    map.set(question.applicationId, group); return map;
  }, new Map<number, Question[]>());
  const readyForReview=preparation?.session?.state==="READY_FOR_REVIEW"&&completion!==null;

  async function preview() {
    try { const loaded = await getTemplates(family, seniority); setTemplates(loaded);
      setSelected(loaded.map((template) => template.id)); }
    catch (caught) { setError(caught instanceof Error ? caught.message : "Templates could not be loaded."); }
  }

  return <main className="questions-page">
    <header><p>Career OS</p><h1>Questions &amp; Answers</h1>
      <p>Manage reusable answers and application questions in one place. Nothing here submits an application.</p></header>
    {error && <p role="alert">{error}</p>}
    <ReusableAnswersTable answers={answers} onChange={setAnswers}/>
    <label>Application <select value={targetId ?? ""}
      onChange={(event) => { setTargetId(Number(event.target.value) || null); setPlan(null); setApproval(null); setPreparation(null); setCompletion(null); setUploadStatus(null); setWorkflow(null); }}>
      <option value="">Choose an application</option>{applications.map((application) =>
        <option key={application.id} value={application.id}>{application.companyName ?? "No company"} — {application.positionTitle} (Application {application.id})</option>)}
    </select></label>

    {targetId&&workflow&&<PreparationWorkflowSection workflow={workflow} submissionSummary={{resumeFilename:plan?.items.find(item=>item.kind==="UPLOAD"&&item.artifactName?.toLowerCase().endsWith(".pdf"))?.artifactName??plan?.items.find(item=>item.kind==="UPLOAD"&&item.externalId==="_systemfield_resume")?.artifactName??null,coverLetterFilename:plan?.items.find(item=>item.kind==="UPLOAD"&&item.externalId!=="_systemfield_resume")?.artifactName??null}} onSave={async(requirementId,answer,answerScope)=>{
      const next=await savePreparationResponse(targetId,{requirementId,answer,answerScope,userConfirmed:true});setWorkflow(next);
      await Promise.all([reload(),reloadPlan()]);if(next.needsInputCount===0){const started=await continuePreparation(targetId);return started.message;}return "Saved. Next required answer is ready.";
    }} onApprove={async responseId=>setWorkflow(await approvePreparationResponse(targetId,responseId))}
      onRevoke={async responseId=>setWorkflow(await revokePreparationResponse(targetId,responseId))}
      onCompleteReview={async()=>setWorkflow(await completePreparationReview(targetId))}
      onAuthorizeMaterial={async()=>{const eligibility=await getResumeUploadEligibility(targetId);if(!eligibility.eligible||!approval?.approvedPlanHash)throw new Error(eligibility.reason??"Resume upload is not eligible");await authorizeResumeUpload(targetId,{sessionId:eligibility.sessionId,snapshotId:eligibility.snapshotId,preparationApprovalId:eligibility.preparationApprovalId,executionAuthorizationId:eligibility.executionAuthorizationId,approvedFieldPlanId:eligibility.approvedFieldPlanId,careerMaterialId:eligibility.materialId,expectedPlanHash:approval.approvedPlanHash,acknowledged:true});setWorkflow(await getPreparationWorkflow(targetId));}}
      onAuthorizeSubmission={async()=>{const readiness=await getSubmissionReadiness(targetId);if(!readiness.eligible)throw new Error(readiness.reason??"Submission is not eligible");await authorizeSubmission(targetId,{sessionId:readiness.sessionId,snapshotId:readiness.snapshotId,preparationApprovalId:readiness.preparationApprovalId,executionAuthorizationId:readiness.executionAuthorizationId,approvedFieldPlanId:readiness.approvedFieldPlanId,planHash:readiness.planHash,userAcknowledgedFinalSubmission:true});}} />}

    {readyForReview&&plan&&<ManualReviewSummary completion={completion}
      plan={plan} permission={automation[targetId!]} uploadStatus={uploadStatus} />}

    <details className="question-technical-details">
      <summary>{readyForReview?"Advanced preparation details":"Question preparation tools"}</summary>

    <section className="likely-questions"><h2>Add Likely Questions</h2>
      <label>Job family <select value={family} onChange={(event) => setFamily(event.target.value)}>
        <option value="SOFTWARE_ENGINEER">Software Engineer</option><option value="FULL_STACK_ENGINEER">Full Stack Engineer</option>
        <option value="FRONTEND_ENGINEER">Frontend Engineer</option><option value="BACKEND_ENGINEER">Backend Engineer</option>
      </select></label>
      <label>Seniority <select value={seniority} onChange={(event) => setSeniority(event.target.value)}>
        <option value="">Any</option><option value="ENTRY_LEVEL">Entry Level</option><option value="MID_LEVEL">Mid Level</option><option value="SENIOR">Senior</option>
      </select></label>
      <button type="button" onClick={() => void preview()}>Preview templates</button>
      {templates.length > 0 && <button type="button" onClick={() => setSelected(
        selected.length === templates.length ? [] : templates.map((template) => template.id))}>
        {selected.length === templates.length ? "Clear selection" : "Select all"}</button>}
      {templates.map((template) => <label key={template.id}><input type="checkbox"
        checked={selected.includes(template.id)} onChange={(event) => setSelected((current) =>
          event.target.checked ? [...current, template.id] : current.filter((id) => id !== template.id))} />
        {template.representativeQuestion}</label>)}
      {templates.length > 0 && <button type="button" disabled={!targetId || selected.length === 0}
        onClick={() => targetId && void addTemplates(targetId, selected).then(reload)}>
        Add selected questions</button>}
    </section>

    {targetId && <PreparationPlanSection plan={plan} approval={approval} loading={plan===null||approval===null} busy={approvalBusy}
      onApprove={async()=>{if(!approval?.currentPlanHash)return;setApprovalBusy(true);setError("");try{setApproval(await approvePreparation(targetId,approval.currentPlanHash));}catch(caught){setError(caught instanceof Error?caught.message:"Preparation could not be approved.");}finally{setApprovalBusy(false);}}}
      onRevoke={async()=>{setApprovalBusy(true);setError("");try{setApproval(await revokePreparationApproval(targetId));}catch(caught){setError(caught instanceof Error?caught.message:"Preparation approval could not be revoked.");}finally{setApprovalBusy(false);}}} />}

    <button type="button" disabled={!targetId} onClick={() => setManualOpen((open) => !open)}>Add manual question</button>
    {manualOpen && targetId && <ManualForm applicationId={targetId}
      onCreated={(question) => { setQuestions((current) => [...current, question]); setManualOpen(false); }} />}

    {questions.length === 0 ? <p>No saved Application Answers yet. Observed provider questions remain available in the preparation plan above.</p> : [...groups.entries()].map(([id, items]) =>
      <section className="question-group" key={id}>
        <h2>{items[0].companyName ?? "No company"} — {items[0].positionTitle}</h2>
        <p>{humanize(items[0].lifecycleStatus)} · {items.filter((q) => q.readiness === "READY").length} ready · {items.filter((q) => q.readiness === "UNRESOLVED").length} unresolved · {items.filter((q) => q.blocking).length} blockers</p>
        {automation[id] && <p>Preparation: <strong>{humanize(automation[id].state)}</strong>
          {automation[id].unresolvedRequiredCount > 0 && ` — ${automation[id].unresolvedRequiredCount} required questions need answers or approval.`}
          {automation[id].blockerCount > 0 && ` — ${automation[id].blockerCount} question blockers must be resolved.`}</p>}
        <Link to={`/applications?editJob=${items[0].jobOpportunityId}`}>Back to Application Tracker</Link>
        {items.map((question) => <QuestionCard key={question.id} question={question}
          answers={answers} onReplace={replace} />)}
      </section>)}
    </details>
  </main>;
}

function PreparationWorkflowSection({workflow,submissionSummary,onSave,onApprove,onRevoke,onCompleteReview,onAuthorizeMaterial,onAuthorizeSubmission}:{workflow:PreparationWorkflow;submissionSummary:{resumeFilename:string|null;coverLetterFilename:string|null};
  onSave:(requirementId:string,answer:string,answerScope:"APPLICATION_ONLY"|"REUSABLE_WITH_EXPLICIT_APPROVAL")=>Promise<string|void>;onApprove:(responseId:number)=>Promise<void>;
  onRevoke:(responseId:number)=>Promise<void>;onCompleteReview:()=>Promise<void>;onAuthorizeMaterial:()=>Promise<void>;onAuthorizeSubmission:()=>Promise<void>}){
  const [values,setValues]=useState<Record<string,string>>({});const [reusable,setReusable]=useState<Record<string,boolean>>({});const [busy,setBusy]=useState(false);const [error,setError]=useState("");const [notice,setNotice]=useState("");const [confirmingSubmission,setConfirmingSubmission]=useState(false);
  return <section className="preparation-workflow" aria-labelledby="preparation-workflow-heading" aria-live="polite">
    <h2 id="preparation-workflow-heading">CareerOS preparation</h2><h3>{workflow.company??"Application"} — {workflow.role}</h3>
    <p><strong>{humanize(workflow.state)}</strong></p><p>✓ {workflow.readyCount} items ready · ✓ {workflow.completedCount} deterministic items completed</p>
    {workflow.humanRequests.length>0&&<div><h3>Needs your input</h3><p>{workflow.humanRequests.length} questions</p>
      {workflow.humanRequests.map(request=><form key={request.requirementId} onSubmit={event=>{event.preventDefault();setBusy(true);setError("");setNotice("");void onSave(request.requirementId,values[request.requirementId]??"",reusable[request.requirementId]?"REUSABLE_WITH_EXPLICIT_APPROVAL":"APPLICATION_ONLY").then(message=>setNotice(message??"Saved")).catch(caught=>setError(caught instanceof Error?caught.message:"Response could not be saved.")).finally(()=>setBusy(false));}}>
        <label>{request.question}{request.required?" *":""}{request.expectedAnswerType==="BOOLEAN"?<select required aria-invalid={Boolean(error)} aria-describedby={error?"preparation-workflow-error":undefined} value={values[request.requirementId]??""} onChange={event=>setValues(current=>({...current,[request.requirementId]:event.target.value}))}><option value="">Choose an answer</option><option value="Yes">Yes</option><option value="No">No</option></select>:<textarea required aria-invalid={Boolean(error)} aria-describedby={error?"preparation-workflow-error":undefined} value={values[request.requirementId]??""} onChange={event=>setValues(current=>({...current,[request.requirementId]:event.target.value}))}/>}</label>
        {request.reusableAllowed&&<label><input type="checkbox" checked={reusable[request.requirementId]??false} onChange={event=>setReusable(current=>({...current,[request.requirementId]:event.target.checked}))}/> Remember this explicitly approved answer for future matching questions</label>}
        <p>{request.reason}</p><button disabled={busy} type="submit">{busy?"Saving…":"Save and continue"}</button></form>)}</div>}
    {workflow.optionalRequests.length>0&&<div><h3>Optional</h3><p>These may be left unanswered.</p>{workflow.optionalRequests.map(request=><form key={request.requirementId} onSubmit={event=>{event.preventDefault();setBusy(true);setError("");void onSave(request.requirementId,values[request.requirementId]??"","APPLICATION_ONLY").catch(caught=>setError(caught instanceof Error?caught.message:"Optional response could not be saved.")).finally(()=>setBusy(false));}}><label>{request.question}{request.expectedAnswerType==="BOOLEAN"?<select value={values[request.requirementId]??""} onChange={event=>setValues(current=>({...current,[request.requirementId]:event.target.value}))}><option value="">Leave unanswered</option><option value="Yes">Yes</option><option value="No">No</option></select>:<textarea value={values[request.requirementId]??""} onChange={event=>setValues(current=>({...current,[request.requirementId]:event.target.value}))}/>}</label><button disabled={busy||!(values[request.requirementId]??"")} type="submit">Save optional answer</button></form>)}</div>}
    {workflow.responses.filter(response=>response.status==="DRAFT").map(response=><div key={response.id}><p>A written response is saved and still needs your approval.</p><button disabled={busy} onClick={()=>void onApprove(response.id)}>Approve written response</button><button disabled={busy} onClick={()=>void onRevoke(response.id)}>Discard response</button></div>)}
    {workflow.nextAction==="MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED"&&<div><h3>Resume</h3><p>CareerOS has your approved resume. Upload permission is required.</p><button disabled={busy} onClick={()=>{setBusy(true);setError("");void onAuthorizeMaterial().catch(caught=>setError(caught instanceof Error?caught.message:"Resume upload could not be authorized.")).finally(()=>setBusy(false));}}>Authorize resume upload</button></div>}
    {workflow.state==="WAITING_FOR_PROVIDER_VERIFICATION"&&<div><h3>Checking resume attachment</h3><p>CareerOS is waiting for upload evidence that is safe enough to continue. Nothing has been submitted.</p></div>}
    {workflow.blockers.length>0&&<div role="alert"><h3>Manual handling required</h3><ul>{workflow.blockers.map(blocker=><li key={blocker}>{blocker}</li>)}</ul></div>}
    {workflow.state==="READY_FOR_REVIEW"&&<div><h3>Preparation complete</h3><p>Required information is complete under the current preparation policy. The provider will finally validate required fields when submission is separately authorized.</p><p>Nothing has been submitted.</p><button disabled={busy} onClick={()=>{setBusy(true);setError("");void onCompleteReview().catch(caught=>setError(caught instanceof Error?caught.message:"Final review could not be completed.")).finally(()=>setBusy(false));}}>Complete final review</button></div>}
    {workflow.readyForSubmission&&<div><h3>Ready to submit</h3><p>All required preparation and final review are complete. Nothing has been submitted.</p><p>Approval is required for one final submission attempt.</p><button type="button" disabled={busy} onClick={()=>setConfirmingSubmission(true)}>Submit Application</button></div>}
    {confirmingSubmission&&<div role="dialog" aria-modal="true" aria-labelledby="final-submission-heading"><h3 id="final-submission-heading">CareerOS is ready to submit this application.</h3><p><strong>This will send the application to the employer.</strong></p><dl><dt>Company</dt><dd>{workflow.company??"Not provided"}</dd><dt>Position</dt><dd>{workflow.role}</dd><dt>Resume</dt><dd>{submissionSummary.resumeFilename??"Approved resume"}</dd>{submissionSummary.coverLetterFilename&&<><dt>Cover Letter</dt><dd>{submissionSummary.coverLetterFilename}</dd></>}<dt>Human Review</dt><dd>{workflow.manualReviewComplete?"Complete":"Incomplete"}</dd><dt>Preparation</dt><dd>{humanize(workflow.state)}</dd></dl>{workflow.optionalRequests.length>0&&<><h4>Optional fields intentionally omitted</h4><ul>{workflow.optionalRequests.map(item=><li key={item.requirementId}>{item.question}</li>)}</ul></>}<button type="button" disabled={busy} onClick={()=>{setBusy(true);setError("");setNotice("Starting submission session…");void onAuthorizeSubmission().then(()=>setConfirmingSubmission(false)).catch(caught=>setError(caught instanceof Error?caught.message:"Submission could not be authorized.")).finally(()=>setBusy(false));}}>Submit Application</button><button type="button" disabled={busy} onClick={()=>setConfirmingSubmission(false)}>Cancel</button></div>}
    {!workflow.readyForSubmission&&workflow.state!=="READY_FOR_REVIEW"&&<p><strong>Nothing has been submitted.</strong></p>}
    {notice&&<p role="status">{notice}</p>}{error&&<p id="preparation-workflow-error" role="alert">{error}</p>}<details><summary>Advanced preparation details</summary>{workflow.advanced&&<p>Session {workflow.advanced.sessionId} · Snapshot {workflow.advanced.snapshotId}</p>}</details>
  </section>;
}

function ManualReviewSummary({completion,plan,permission,uploadStatus}:{completion:PreparationCompletion;
  plan:PreparationPlan;permission:ApplicationAutomation|undefined;uploadStatus:ResumeUploadStatus|null}) {
  const prepared=completion.fields.map((field)=>({field,
    label:plan.items.find((item)=>item.externalId===field.externalId)?.label??humanize(field.canonicalKey)}));
  const contextual=plan.items.filter((item)=>item.kind==="QUESTION"&&item.mappingState==="INTENTIONALLY_UNMAPPED");
  return <section className="manual-review-summary" aria-labelledby="manual-review-heading">
    <header><p>Ready for manual review</p><h2 id="manual-review-heading">Supervised preparation completed</h2>
      <p><strong>{completion.preparedCount} of {completion.plannedCount} approved text fields were filled successfully during the supervised preparation session.</strong></p></header>
    <section aria-labelledby="prepared-fields-heading"><h3 id="prepared-fields-heading">Historical preparation result</h3>
      <ul>{prepared.map(({field,label})=><li key={field.externalId}>{label} — <strong>Filled during supervised preparation</strong></li>)}</ul>
      <h3>Current ATS status</h3>
      <p>Those values were not retained when Ashby was reopened in a fresh browser. CareerOS still retains the approved preparation contract.</p>
      <p>Continuing will require separate explicit permission to restore the approved text fields and to upload the selected resume. No continuation action is available yet.</p>
    </section>
    <section aria-labelledby="human-review-heading"><h3 id="human-review-heading">Still needs your review</h3>
      {completion.materials.some((item)=>item.materialType==="RESUME")&&<article><h4>Resume</h4>
        <p>Resume selected · <strong>{uploadStatus?.materialSatisfaction==="VERIFIED_ATTACHED"?"Provider verified":
          uploadStatus?.materialSatisfaction==="PROVISIONALLY_SATISFIED_FOR_SUBMISSION"?"Ready for provider submission validation":
          uploadStatus?.interactionAttempted?"Provider verification incomplete":"Not uploaded"}</strong></p>
        <p>{uploadStatus?.summary??"Upload remains manual and is not authorized."}</p></article>}
      {contextual.length>0&&<div><h4>Contextual questions</h4><ul>{contextual.map((item)=><li key={item.externalId}><strong>{item.label}</strong> — {item.required?"Required":"Optional"} · Left for manual review</li>)}</ul><p>CareerOS will not infer these answers.</p></div>}
      <article><h4>Final review and submission</h4><p>Review the application manually before any separate submission action.</p></article>
    </section>
    <p><strong>Nothing has been submitted.</strong></p>
    <p>Automation permission: <strong>{permission?.state==="APPROVED_FOR_PREP"
      ?"Approved for preparation only":permission?humanize(permission.state):"Loading"}</strong></p>
  </section>;
}

function PreparationPlanSection({plan,approval,loading,busy,onApprove,onRevoke}:{plan:PreparationPlan|null;approval:PreparationApproval|null;loading:boolean;busy:boolean;onApprove:()=>Promise<void>;onRevoke:()=>Promise<void>}) {
  if(loading)return <section aria-labelledby="preparation-plan-heading"><h2 id="preparation-plan-heading">Preparation Plan</h2><p>Loading preparation plan…</p></section>;
  if(!plan)return <section aria-labelledby="preparation-plan-heading"><h2 id="preparation-plan-heading">Preparation Plan</h2><p>Preparation plan is unavailable.</p></section>;
  return <section aria-labelledby="preparation-plan-heading"><h2 id="preparation-plan-heading">Preparation Plan</h2>
    <p>Overall readiness: <strong>{plan.summary.automationReady?"Ready":"Blocked"}</strong> · {plan.summary.readyRequired} required ready · {plan.summary.blockedRequired} required blocked · {plan.summary.optionalUnresolved} optional unresolved</p>
    {plan.summary.blockers.length>0&&<div role="alert"><strong>Required items need your input</strong><p>Answer or complete the required application items before preparation can continue.</p></div>}
    <div className="preparation-plan-items">{plan.items.map((item)=><article key={`${item.kind}-${item.externalId}`}>
      <h3>{item.label}</h3><p><strong>{item.required?"Required":"Optional"}</strong> · {humanize(item.inputType)} · <strong>{humanize(item.status)}</strong>{item.blocker?" · Blocker":""}</p>
      <p>{item.kind==="UPLOAD"?"Selected application material":item.status==="READY"?"CareerOS recognized this field safely.":item.required?"This required item needs your input.":"This optional item may be left unanswered."}</p>
      {item.safeValue&&<p>Prepared value: {item.safeValue}</p>}{item.artifactName&&<p>Approved artifact: {item.artifactName}</p>}
    </article>)}</div>
    <div aria-labelledby="preparation-approval-heading"><h3 id="preparation-approval-heading">Preparation Approval</h3>
      <p>Approval freezes the exact prepared values, reviewed mappings, intentionally unmapped controls, observation fingerprint, and material artifact references shown above for later supervised execution. It does not open or submit an application.</p>
      {approval?.status==="NONE"&&<p>No preparation has been approved.</p>}
      {approval?.status==="CURRENT"&&<p role="status"><strong>Approved</strong> · Current · {approval.approvedAt&&new Date(approval.approvedAt).toLocaleString()}</p>}
      {approval?.status==="EXECUTED"&&<p role="status"><strong>Executed</strong> — used for supervised preparation; immutable approval retained.</p>}
      {approval?.status==="INACTIVE"&&<p role="status"><strong>Not executable.</strong> The immutable approval still matches, but its preparation session is not available for execution.</p>}
      {approval?.status==="STALE"&&<p role="alert"><strong>Approved snapshot is stale.</strong> Review and approve the current preparation before future execution.</p>}
      {approval?.status==="REVOKED"&&<p role="status"><strong>Approval revoked.</strong> Review the current preparation before approving again.</p>}
      {plan.summary.automationReady&&(approval?.status==="NONE"||approval?.status==="STALE"||approval?.status==="REVOKED")&&<button type="button" disabled={busy||!approval?.currentPlanHash} onClick={()=>void onApprove()}>{busy?"Approving…":"Approve Preparation"}</button>}
      {!plan.summary.automationReady&&<p>Resolve all required blockers before approval.</p>}
      {approval?.status==="CURRENT"&&<button type="button" disabled={busy} onClick={()=>void onRevoke()}>Revoke Preparation Approval</button>}
    </div>
  </section>;
}

function ManualForm({ applicationId, onCreated }: { applicationId: number; onCreated: (question: Question) => void }) {
  const [text, setText] = useState(""); const [key, setKey] = useState("");
  return <form className="manual-question-form" onSubmit={(event) => {
    event.preventDefault(); void createManualQuestion({ applicationId,
      canonicalQuestionKey: key.trim() || null, questionText: text,
      answerType: "TEXT", required: false, classification: "UNKNOWN", notes: null,
    }).then(onCreated);
  }}><h2>Manual question</h2><label>Question text<input required value={text}
      onChange={(event) => setText(event.target.value)} /></label>
    <label>Canonical key (optional)<input value={key} onChange={(event) => setKey(event.target.value)} /></label>
    <button type="submit">Save question</button></form>;
}

function QuestionCard({ question, answers, onReplace }: { question: Question;
  answers: ApprovedAnswer[]; onReplace: (question: Question) => void }) {
  const [answer, setAnswer] = useState(question.proposedAnswer ?? "");
  const matches = answers.filter((candidate) => candidate.canonicalKey === question.canonicalQuestionKey
    && candidate.userApproved && candidate.authorityAvailable);
  const action = (name: "approve" | "block" | "unblock" | "reject-suggestion") =>
    questionAction(question.id, name).then(onReplace);
  return <article><h3>{question.questionText}{question.required ? " *" : ""}</h3>
    <p>{humanize(question.classification)} · {humanize(question.source)}</p>
    <p>Readiness: <strong>{humanize(question.readiness)}</strong>{question.blocking ? " · Blocking" : ""}</p>
    <p>Mapping: <strong>{question.mappingState ? humanize(question.mappingState) : "Not applicable"}</strong></p>
    <p>Answer authority: <strong>{humanize(question.authoritySource)}</strong></p>
    <p>Persisted answer state: <strong>{humanize(question.status)}</strong></p>
    {question.proposedAnswer && <p>Suggested: {question.proposedAnswer}</p>}
    {question.approvedAnswer && <p>Approved: {question.approvedAnswer}</p>}
    <form onSubmit={(event) => { event.preventDefault(); void answerQuestion(question.id, answer).then(onReplace); }}>
      <label>Answer<input value={answer} onChange={(event) => setAnswer(event.target.value)} /></label>
      <button type="submit">Save answer</button></form>
    {matches.length > 0 && <label>Link exact Approved Answer<select defaultValue=""
      onChange={(event) => event.target.value && void linkApprovedAnswer(question.id, Number(event.target.value)).then(onReplace)}>
      <option value="">Choose approved answer</option>{matches.map((candidate) =>
        <option key={candidate.id} value={candidate.id}>{candidate.canonicalKey}</option>)}</select></label>}
    <button type="button" onClick={() => void action("approve")}>Approve answer</button>
    {question.status === "BLOCKED" ? <button type="button" onClick={() => void action("unblock")}>Unblock</button>
      : <button type="button" onClick={() => void action("block")}>Mark blocked</button>}
    {question.status === "NEEDS_REVIEW" && <button type="button"
      onClick={() => void action("reject-suggestion")}>Reject suggestion</button>}
  </article>;
}

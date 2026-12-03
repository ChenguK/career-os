// Loaded only by the isolated headed integration fixture, never by the app router.
import {useEffect,useState} from 'react';
import {createRoot} from 'react-dom/client';
import {MemoryRouter} from 'react-router-dom';
import ManualSubmissionDialog from '../features/applications/components/ManualSubmissionDialog';
import {markApplicationApplied} from '../features/applications/api/applicationsApi';
import TrackerRecordEditor from '../features/applications/components/TrackerRecordEditor';
import {apiRequest} from '../shared/api/apiClient';
import {presentNeedsYouTask} from '../features/applications/components/needsYouPresentation';
import type {ApplicationTrackerRow} from '../features/applications/types/applicationTracker';
import type {Application,ApplicationInput} from '../features/applications/types/application';
import type {JobOpportunity,JobOpportunityInput} from '../features/jobs/types/job';
import type {CareerMaterial} from '../features/profile/types/careerMaterial';
import type {Company} from '../features/companies/types/company';
import type {HumanReviewTask} from '../features/applications/api/applicationsApi';
import '../index.css';
if(window.location.pathname!=='/__editor')throw new Error('Isolated editor fixture only');
const initial=(window as unknown as Window&{__CAREEROS_EDITOR_FIXTURE__:ApplicationTrackerRow}).__CAREEROS_EDITOR_FIXTURE__;
export default function Fixture(){
 const [manual,setManual]=useState(false);
 const [row,setRow]=useState(initial),[open,setOpen]=useState(false),[materials,setMaterials]=useState<CareerMaterial[]>([]),[companies,setCompanies]=useState<Company[]>([]);
 useEffect(()=>{void apiRequest<CareerMaterial[]>('/api/applicant-profile/materials').then(setMaterials);void apiRequest<Company[]>('/api/companies').then(setCompanies);},[]);
 async function reload(){setRow(await apiRequest<ApplicationTrackerRow>(`/api/applications/tracker/jobs/${row.jobOpportunityId}`));}
 async function saveJob(input:JobOpportunityInput){const result=await apiRequest<JobOpportunity>(`/api/jobs/${row.jobOpportunityId}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(input)});await reload();return result;}
 async function saveApplication(input:ApplicationInput){const result=await apiRequest<Application>(`/api/applications/${row.applicationId}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(input)});await reload();return result;}
 async function review(){const tasks=await apiRequest<HumanReviewTask[]>(`/api/applications/${row.applicationId}/human-review`);const task=tasks.find(t=>t.state!=='RESOLVED');if(!task)throw new Error('Missing canonical task');return presentNeedsYouTask(task,'USER_CLICK')?{kind:"COMPANION" as const}:{kind:"FAILED" as const,message:"CareerOS could not open the companion."};}
 return manual?<ManualSubmissionDialog row={row} onCancel={()=>setManual(false)} onConfirm={async(date,notes)=>{await markApplicationApplied(row.applicationId!,date,notes);await reload();setManual(false);}}/>:open?<TrackerRecordEditor row={row} companies={companies} jobs={[{...row,id:row.jobOpportunityId,notes:row.jobNotes,createdAt:row.jobCreatedAt,updatedAt:row.jobUpdatedAt}]} resumeMaterials={materials} onSaveJob={saveJob} onSaveApplication={saveApplication} onReview={review} onRefresh={reload} onClose={()=>setOpen(false)} onAddApplication={()=>{throw new Error('Fixture already has an application');}} onMarkApplied={()=>setManual(true)}/>:<button onClick={()=>setOpen(true)}>Edit Application</button>;
}
createRoot(document.getElementById('root')!).render(<MemoryRouter><Fixture/></MemoryRouter>);

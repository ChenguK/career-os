import {expect,test} from 'vitest';
import {needsYouLabel,statusLabel} from './applicationPresentation';
import type {ApplicationTrackerRow} from '../types/applicationTracker';
test('uses short task actions without repeating saved explanations',()=>{
 for(const [kind,label] of Object.entries({ELIGIBILITY:'Review work arrangement',APPLICATION_QUESTIONS:'Answer question',WRITING:'Review cover letter',CAPTCHA:'Complete verification',APPLICATION_LINK:'Review job details'}))expect(needsYouLabel({nextBoundary:{kind,compactStatus:'A long internal explanation'}} as ApplicationTrackerRow)).toBe('Needs You: '+label);
});
test('formats canonical statuses without modifying them',()=>{for(const [value,label] of Object.entries({REJECTED:'Rejected',APPLIED:'Applied',IN_PROGRESS:'In Progress',ARCHIVED:'Archived',FAILED:'Failed',NEEDS_YOU:'Needs You'}))expect(statusLabel(value)).toBe(label);});

// These cases exercise precedence between independent persisted evidence sources.
// The presentation must follow the current backend action, not infer retry authority.
import {applicationProgress, type ApplicationActivity} from './applicationPresentation';
function activity(overrides: Partial<ApplicationActivity> = {}): ApplicationActivity {
 return {
  row: {applicationId: 7, jobOpportunityId: 8, status: 'SAVED', applicationUrl: 'https://fixture.example/apply'} as ApplicationTrackerRow,
  batch: null, execution: null, upload: null, browser: null, preparation: null,
  ...overrides,
 };
}
test.each(['CHECK_STATUS', 'REVIEW', 'EDIT_MATERIALS', 'EDIT_LINK'])(
 'current %s action takes precedence over stale processing evidence', kind => {
  const current = activity();
  current.row = {...current.row, nextBoundary: {action: {kind, reason: 'Current saved action'}}} as ApplicationTrackerRow;
  current.execution = {state: 'PREPARING'} as ApplicationActivity['execution'];
  expect(applicationProgress(current)).toEqual({label: 'Needs You', message: 'Current saved action', start: false});
 });
test.each(['execution', 'upload'] as const)('%s uncertainty never becomes a start action without a backend decision', source => {
 const current = activity({[source]: {state: 'INDETERMINATE'}});
 expect(applicationProgress(current)).toMatchObject({label: 'Needs You', start: false});
});
test('job-context explanation is preserved ahead of non-actionable fallback and old failure', () => {
 const current = activity();
 current.row = {...current.row, nextBoundary: {kind: 'JOB_CONTEXT_CAPTURE', safeReason: 'Retrieve the missing description.', action: {kind: 'NONE'}}} as ApplicationTrackerRow;
 expect(applicationProgress(current)).toEqual({label: 'Needs job details', message: 'Retrieve the missing description.', start: false});
});
test('confirmed execution remains submitted without a second start action', () => {
 expect(applicationProgress(activity({execution: {state: 'CONFIRMED'} as ApplicationActivity['execution']})))
  .toEqual({label: 'Submitted', message: 'Application submitted successfully.', start: false});
});

test('does not animate expired execution or a paused batch as active work',()=>{
 const activity={row:{applicationId:7,status:'SAVED',applicationUrl:'https://fixture.example/app'},batch:null,execution:{state:'UPLOADING_DOCUMENTS',expiresAt:'2000-01-01T00:00:00Z'},upload:null,browser:null,preparation:null} as never;
 expect(applicationProgress(activity)).toMatchObject({label:'Authorization expired',start:false});expect(applicationProgress(activity).active).toBeFalsy();
});

import {expect,test} from 'vitest';
import {needsYouLabel,statusLabel} from './applicationPresentation';
import type {ApplicationTrackerRow} from '../types/applicationTracker';
test('uses short task actions without repeating saved explanations',()=>{
 for(const [kind,label] of Object.entries({ELIGIBILITY:'Review work arrangement',APPLICATION_QUESTIONS:'Answer question',WRITING:'Review cover letter',CAPTCHA:'Complete verification',APPLICATION_LINK:'Review job details'}))expect(needsYouLabel({nextBoundary:{kind,compactStatus:'A long internal explanation'}} as ApplicationTrackerRow)).toBe('Needs You: '+label);
});
test('formats canonical statuses without modifying them',()=>{for(const [value,label] of Object.entries({REJECTED:'Rejected',APPLIED:'Applied',IN_PROGRESS:'In Progress',ARCHIVED:'Archived',FAILED:'Failed',NEEDS_YOU:'Needs You'}))expect(statusLabel(value)).toBe(label);});

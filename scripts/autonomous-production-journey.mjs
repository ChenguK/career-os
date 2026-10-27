// Disposable PostgreSQL + synthetic employer only. Browser traffic cannot reach a live provider.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { createInterface } from 'node:readline';
import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { CareerOsClient } from '../careeros-worker/dist/backend/CareerOsClient.js';
import { GenericHtmlAdapter } from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import { AshbyGuardedSelections } from '../careeros-worker/dist/adapters/AshbyGuardedSelections.js';
const { chromium } = createRequire(new URL('../careeros-worker/package.json', import.meta.url))('playwright');
const [port, appText, batchText] = process.argv.slice(2);
assert.match(port, /^\d+$/);
assert.match(appText, /^\d+$/);
const app = Number(appText), api = `http://127.0.0.1:${port}`;
const request = async (path, body) => { const r = await fetch(api + path, body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); if (!r.ok)
    throw new Error(`${path}: ${r.status} ${await r.text()}`); const text=await r.text();return text?JSON.parse(text):null; };
let review = await request(`/api/applications/${app}/execution/review`);
// Fail before authorization unless the isolated Java fixture owns this application.
assert.equal(review.applicationId, app);
assert.match(review.employer, /^Synthetic 176 /);
assert.equal(review.role, 'Scoped upload fixture');

// Missing-writing fixtures become authorizable only after the real delegated writing pipeline.


const {runProductionBatch}=await import('../careeros-worker/dist/ProductionBatchRunner.js');
await runProductionBatch(Number(batchText),api,{client:new CareerOsClient(api),adapters:[],launchBrowser:()=>{throw new Error('No browser before dispatch');}});
const operation=await request(`/api/applications/${app}/execution/operations`);
assert(operation,JSON.stringify(await request(`/api/application-batches/${batchText}`)));assert.equal(operation.state, 'AUTHORIZED');
assert.equal(operation.review.destinationUrl,'https://jobs.ashbyhq.com/upload-fixture/requisition');
assert.equal(operation.review.answers.length,7);assert.equal(operation.review.documents.length,2);
review=operation.review;
console.log('AUTHORIZED');
const reader = createInterface({ input: process.stdin });
let identity;
for await (const line of reader) {
    identity = JSON.parse(line);
    break;
}
reader.close();
process.stdin.destroy();
assert.equal(identity.applicationId, app);
const client = new CareerOsClient(api), url = review.destinationUrl, origin = new URL(url).origin;
const questions = await client.getSnapshotQuestions(app, identity.snapshotId), fields = identity.fields;
const hash = value => createHash('sha256').update(value).digest('hex');
const field = id => fields.find(f => f.externalId === id);
const manifest = questions.filter(q => q.context?.classification === 'SURVEY').map(q => ({ canonicalId: q.externalQuestionId, context: q.context, renderEntryId: q.context.providerQuestionId, required: q.required, visible: true, fieldType: 'ValueSelect' }));
const candidate = new AshbyGuardedSelections(() => manifest);
// The synthetic DOM below verifies this exact contract. It does not register the live Ashby candidate.
const guarded = { verification: 'VERIFIED', contractVersion: 'SYNTHETIC_176_V1', supportedTypes: candidate.supportedTypes, explicitOptionalSkipSupported: false, preflight: candidate.preflight.bind(candidate), readSelection: candidate.readSelection.bind(candidate), selectExact: candidate.selectExact.bind(candidate) };
const textQuestions = questions.filter(q => q.context?.classification !== 'SURVEY');
const controls = textQuestions.map((q, i) => q.answerType === 'BOOLEAN' ? `<label>Approved checkbox<input required type="checkbox" id="${q.externalQuestionId.slice(3)}"></label>` : i === 1 ? `<label>Approved narrative<textarea required id="${q.externalQuestionId.slice(3)}"></textarea></label>` : `<label>Approved text<input required id="${q.externalQuestionId.slice(3)}"></label>`).join('');
const surveys = manifest.map(f => `<div class="ashby-survey-form-container" data-source-form-id="${f.context.sourceFormId}"><section data-section-id="${f.context.sectionId}"><div data-field-entry-id="${f.renderEntryId}" data-field-path="${f.context.fieldId}"><select><option value="">Choose</option><option data-option-id="one" value="1">Synthetic choice</option><option data-option-id="two" value="2">Synthetic choice</option></select></div></section></div>`).join('');
const uploads = new Map(), uploadCounts = new Map(), releaseUploads = new Map();
const uploadGates = new Map(identity.materials.map(m => [m.externalId, new Promise(resolve => releaseUploads.set(m.externalId, resolve))]));
let submissionCount = 0, browser, providerPage, networkEscapes = 0;
const fixtureForms = [...new Map(questions.map(q => [q.context.classification + '|' + q.context.sourceFormId, { formId: q.context.sourceFormId, classification: q.context.classification, outcome: 'ACCEPTED' }])).values()];
const server = createServer(async (req, res) => {
    res.setHeader('Content-Type', 'application/json');
    const chunks = [];
    for await (const chunk of req)
        chunks.push(chunk);
    const bytes = Buffer.concat(chunks);
    if (req.url.startsWith('/upload/')) {
        const id = decodeURIComponent(req.url.slice(8)), expected = identity.materials.find(m => m.externalId === id);
        assert(expected);
        assert.equal(hash(bytes), expected.sha256);
        assert.equal(uploadCounts.get(id) ?? 0, 0);
        uploadCounts.set(id, 1);
        const result = { field: id, filename: decodeURIComponent(req.headers['x-filename']), sha256: hash(bytes), bytes: bytes.length, application: app };
        uploads.set(id, result);
        await uploadGates.get(id);
        res.end(JSON.stringify(result));
    }
    else if (req.url === '/submit') {
        assert.equal(uploads.size, 2);
        assert.equal(submissionCount, 0);
        submissionCount++;
        const body = JSON.parse(bytes);
        assert.equal(body.application, app);
        assert.deepEqual(body.values, questions.map(q => { const f = field(q.externalQuestionId); return f.selectionBinding ? f.selectionBinding.selectedValue : f.answerType === 'BOOLEAN' ? f.booleanValue : f.textValue; }));
        res.end(JSON.stringify({ application: app, requisition: 'ashby:upload-fixture:requisition', receipt: `synthetic-${app}`, forms: fixtureForms }));
    }
    else {
        res.statusCode = 404;
        res.end('{}');
    }
});
await new Promise(r => server.listen(0, '127.0.0.1', r));
const employer = `http://127.0.0.1:${server.address().port}`;
const html = `<!doctype html><html><body><p id="loading">Restoring employer form…</p><template><form id="application" data-application="${app}" data-requisition="ashby:upload-fixture:requisition">${controls}${surveys}<section id="resume-region"><input id="_systemfield_resume" type="file"><span class="filename"></span><p role="status"></p></section><section id="cover-region"><input hidden id="cover" type="file"><button type="button" id="choose-cover">Choose File</button><button type="button" id="upload-cover">Upload</button><span class="filename"></span><p role="status"></p></section><button type="button" id="submit">Submit application</button></form></template><script>
 setTimeout(()=>{document.querySelector('#loading').remove();document.body.append(document.querySelector('template').content.cloneNode(true));
 const send=async(id)=>{const input=document.getElementById(id),section=input.closest('section');section.querySelector('[role=status]').textContent='Uploading';const r=await fetch('/upload/'+id,{method:'POST',headers:{'X-Filename':encodeURIComponent(input.files[0].name)},body:input.files[0]});const data=await r.json();section.dataset.receipt=JSON.stringify(data);section.querySelector('[role=status]').textContent='Upload complete';};
 for(const id of ['_systemfield_resume','cover'])document.getElementById(id).addEventListener('change',()=>{const input=document.getElementById(id);input.closest('section').querySelector('.filename').textContent=input.files[0].name;if(id!=='cover')void send(id);});
 document.querySelector('#choose-cover').onclick=()=>document.querySelector('#cover').click();document.querySelector('#upload-cover').onclick=()=>void send('cover');
 document.querySelector('#submit').onclick=async()=>{const response=await fetch('/submit',{method:'POST',body:JSON.stringify({application:${app},values:Array.from(document.querySelectorAll('input:not([type=file]),textarea,select')).map(n=>n.type==='checkbox'?n.checked:n.value)})});const receipt=await response.json();document.body.innerHTML='<h1>Application received</h1><p id="confirmation"></p>';document.querySelector('#confirmation').textContent=JSON.stringify(receipt);};
 },100);
 </script></body></html>`;
const native = new GenericHtmlAdapter();
async function verifyAnswers() { const values = []; for (const f of fields) {
    if (f.selectionBinding) {
        const q = questions.find(q => q.externalQuestionId === f.externalId);
        await guarded.preflight(providerPage, f.selectionBinding, q);
        const actual = await guarded.readSelection(providerPage, f.selectionBinding, q);
        assert.deepEqual(actual, { externalOptionId: f.selectionBinding.selectedOptionId, value: f.selectionBinding.selectedValue });
        values.push({ externalId: f.externalId, valueJson: JSON.stringify(actual) });
    }
    else {
        const control = providerPage.locator(`[id="${f.externalId.slice(3)}"]`);
        const actual = f.answerType === 'BOOLEAN' ? await control.isChecked() : await control.inputValue();
        assert.equal(actual, f.answerType === 'BOOLEAN' ? f.booleanValue : f.textValue);
        values.push({ externalId: f.externalId, valueJson: JSON.stringify(actual) });
    }
} return values; }
async function verifyAttachments() { for (const material of identity.materials) {
    const region = providerPage.locator(material.externalId === 'cover' ? '#cover-region' : '#resume-region');
    assert.equal(await region.locator('[role=status]').textContent(), 'Upload complete');
    const receipt = JSON.parse(await region.getAttribute('data-receipt'));
    assert.equal(receipt.field, material.externalId);
    assert.equal(receipt.application, app);
    assert.equal(receipt.sha256, material.sha256);
    assert.equal(receipt.filename, review.documents.find(d => d.materialType === material.materialType).filename);
} }
async function uploadOnPage(page, id, payload) {
    const region = page.locator(id === 'cover' ? '#cover-region' : '#resume-region'), started = Date.now();
    const response = page.waitForResponse(r => r.url() === origin + '/upload/' + id && r.request().method() === 'POST');
    void response.catch(() => { });
    if (id === 'cover') {
        const chooser = page.waitForEvent('filechooser');
        void chooser.catch(() => { });
        await region.getByRole('button', { name: 'Choose File', exact: true }).click();
        await (await chooser).setFiles(payload);
    }
    else
        await native.prepareSingleFile(page, `id:${id}`, payload);
    assert.equal(await region.locator('.filename').textContent(), payload.name);
    assert.notEqual(await region.locator('[role=status]').textContent(), 'Upload complete');
    if (id === 'cover') {
        assert.equal(uploadCounts.has(id), false);
        await region.getByRole('button', { name: 'Upload', exact: true }).click();
    }
    releaseUploads.get(id)();
    const acknowledged = await response;
    assert.equal(acknowledged.status(), 200);
    await region.getByText('Upload complete', { exact: true }).waitFor();
    const receipt = JSON.parse(await region.getAttribute('data-receipt'));
    assert.equal(receipt.sha256, identity.materials.find(m => m.externalId === id).sha256);
    assert.equal(receipt.filename, payload.name);
    assert.equal(receipt.application, app);
    return { result: { status: 'INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION', interactionAttempted: true, safeMessage: 'Synthetic employer attachment acknowledgment observed' }, diagnostic: { outcome: 'PROVIDER_ACCEPTED', network: [{ sequence: 1, method: 'POST', host: new URL(url).host, pathname: '/upload/' + id, resourceType: 'fetch', state: 'COMPLETED', status: 200, durationMs: Date.now() - started }], widget: { candidateCount: 1, enabled: true, attachmentPresent: true, removeControlPresent: false, replaceControlPresent: false, statusRolePresent: true, progressPresent: false, errorState: false, successState: true, additionalActionPresent: false }, timedOut: false, observationDurationMs: Date.now() - started, pendingRequestCount: 0, uploadHandleCreated: true, fileValueAttached: true, uploadTargetPresent: true, directTransferAttempted: true, directTransferSucceeded: true, directTransferFailed: false, directTransferDurationMs: Date.now() - started, fileAssociationRecognized: true, targetFieldCorrelated: true, providerErrorsPresent: false, observedFile: { filename: payload.name, size: payload.buffer.length, mimeType: payload.mimeType, providerFieldId: id, displayedFilenameMatch: true } } };
}
const adapter = { provider: 'ASHBY', canHandle: u => u.toString() === url, capabilities: { observation: { openApplicationForm: page => native.openApplicationForm(page), inspectIdentity: async (page) => { assert.equal(page.url(), url); assert.equal(await page.locator('#application').getAttribute('data-application'), String(app)); assert.equal(await page.locator('#application').getAttribute('data-requisition'), 'ashby:upload-fixture:requisition'); return { normalizedFormUrl: page.url(), externalFormKey: 'ashby:upload-fixture:requisition' }; }, collectObservation: async () => ({ questions, materialRequirements: identity.materials.map(m=>({externalFieldId:m.externalId,materialType:m.materialType,required:true,acceptTypes:"application/pdf"})) }) }, fieldPreparation: native, guardedSelections: guarded, singleFileUpload: { openApplicationForm: page => native.openApplicationForm(page), inspectFileControl: (page, id) => native.inspectFileControl(page, `id:${id}`), prepareSingleFile: uploadOnPage }, humanChallenge: native, requiredStateVerification: { inspectRequiredState: async (page) => { const observed = await native.inspectRequiredState(page, [...textQuestions.map(q => q.externalQuestionId), ...identity.materials.map(m => 'id:' + m.externalId)], []); return { ...observed, controls: observed.controls.map(c => ({ ...c, externalId: c.kind === 'MATERIAL' ? c.externalId.slice(3) : c.externalId })), finalizationState: await page.locator('#submit').isEnabled() ? 'READY' : 'BLOCKED' }; } } } };

const launchBrowser=async()=>{
 browser=await chromium.launch({headless:false});const create=browser.newContext.bind(browser);
 browser.newContext=async options=>{const context=await create({...options,serviceWorkers:'block'});
  // Register transport before the production guard, so its contact journaling runs first.
  await context.route('**/*',async route=>{const requested=new URL(route.request().url());
   if(requested.origin!==origin){networkEscapes++;return route.abort();}
   if(requested.pathname===new URL(url).pathname)return route.fulfill({contentType:'text/html',body:html});
   if(requested.pathname.startsWith('/upload/')||requested.pathname==='/submit'){const response=await route.fetch({url:employer+requested.pathname});return route.fulfill({response});}
   networkEscapes++;return route.abort();
  });return context;};return browser;
};
adapter.capabilities.materialRetentionVerification={verifyPreparedFileIdentity:async(page,id,expected)=>{providerPage=page;await verifyAttachments();const receipt=JSON.parse(await page.locator(id==='cover'?'#cover-region':'#resume-region').getAttribute('data-receipt'));return receipt.filename===expected.filename&&receipt.bytes===expected.bytes;}};
adapter.capabilities.humanAnswerCapture={captureApplicationAnswers:async(page)=>{providerPage=page;return (await verifyAnswers()).map(value=>({externalFieldId:value.externalId,valueJson:value.valueJson,questionFingerprint:questions.find(q=>q.externalQuestionId===value.externalId).fingerprint,controlType:questions.find(q=>q.externalQuestionId===value.externalId).answerType,provenance:'CAREEROS_UNCHANGED'}));}};
adapter.capabilities.submission={submissionSupported:true,inspectSubmissionControl:async page=>await page.getByRole('button',{name:'Submit application',exact:true}).isEnabled()?'READY':'DISABLED',finalizeOnce:async(page)=>{await verifyAnswers();await verifyAttachments();await page.getByRole('button',{name:'Submit application',exact:true}).click();await page.getByRole('heading',{name:'Application received',exact:true}).waitFor();const receipt=JSON.parse(await page.locator('#confirmation').textContent());assert.equal(receipt.application,app);return {interactionAttempted:true,outcome:'ACCEPTED',confirmationStatePresent:true,applicationConfirmationSource:'VISIBLE_APPLICATION_SUCCESS',providerSubmissionReferenceHash:hash(receipt.receipt),safeMessage:'Synthetic application-specific visible confirmation'};}};
try{
 const {startWorker}=await import('../careeros-worker/dist/index.js');
 await startWorker({CAREEROS_API_URL:api,CAREEROS_APPLICATION_ID:String(app),CAREEROS_SUPERVISED_CONTINUATION:'true',CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:identity.uploadOperationId,CAREEROS_APPLICATION_EXECUTION_OPERATION_ID:operation.id,CAREEROS_SESSION_ID:String(identity.sessionId),CAREEROS_SNAPSHOT_ID:String(identity.snapshotId),CAREEROS_PREPARATION_APPROVAL_ID:String(identity.preparationApprovalId),CAREEROS_EXECUTION_AUTHORIZATION_ID:String(identity.executionAuthorizationId),CAREEROS_APPROVED_FIELD_PLAN_ID:String(identity.approvedFieldPlanId),CAREEROS_APPROVED_PLAN_HASH:identity.planHash,CAREEROS_MATERIAL_UPLOADS:identity.materials.map(m=>[m.materialId,m.materialType,m.externalId].join('|')).join(';')},{client,adapters:[adapter],launchBrowser});
 assert.equal(submissionCount,1);assert.deepEqual([...uploadCounts.values()],[1,1]);assert.equal(networkEscapes,0);
 assert.equal((await request(`/api/applications/${app}/execution/operations`)).state,'CONFIRMED');
 console.log('VERIFIED_AUTONOMOUS_PRODUCTION_JOURNEY: production batch dispatch and continuous worker; seven answers, two verified uploads, one submit, confirmed outcome; no applicant intervention.');
}finally{for(const release of releaseUploads.values())release();await browser?.close();await new Promise(resolve=>server.close(resolve));}

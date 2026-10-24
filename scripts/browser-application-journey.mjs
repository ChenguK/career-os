// Disposable PostgreSQL + synthetic employer only. Browser traffic cannot reach a live provider.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { createInterface } from 'node:readline';
import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { CareerOsClient } from '../careeros-worker/dist/backend/CareerOsClient.js';
import { GenericHtmlAdapter } from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import { AshbyGuardedSelections } from '../careeros-worker/dist/adapters/AshbyGuardedSelections.js';
import { executeApprovedFields } from '../careeros-worker/dist/GuardedFieldExecution.js';
import { runContinuousSupervisedApplicationSession } from '../careeros-worker/dist/ContinuousSupervisedApplicationSession.js';
import { waitForCareerOsCommand } from '../careeros-worker/dist/continuousSessionWorker.js';
import { verificationRequest } from '../careeros-worker/dist/worker.js';
import { enforceSubmissionParticipation } from '../careeros-worker/dist/SubmissionParticipation.js';
const { chromium } = createRequire(new URL('../careeros-worker/package.json', import.meta.url))('playwright');
const [port, appText, batchText] = process.argv.slice(2);
assert.match(port, /^\d+$/);
assert.match(appText, /^\d+$/);
const app = Number(appText), api = `http://127.0.0.1:${port}`;
const request = async (path, body) => { const r = await fetch(api + path, body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); if (!r.ok)
    throw new Error(`${path}: ${r.status} ${await r.text()}`); return r.status === 204 ? null : r.json(); };
const review = await request(`/api/applications/${app}/execution/review`);
// Fail before authorization unless the isolated Java fixture owns this application.
assert.equal(review.applicationId, app);
assert.match(review.employer, /^Synthetic 176 /);
assert.equal(review.role, 'Scoped upload fixture');
assert.equal(review.destinationUrl, 'https://jobs.ashbyhq.com/upload-fixture/requisition');
assert.equal(review.canAuthorize, true);
assert.equal(review.answers.length, 10);
assert.equal(review.documents.length, 2);
let operation;
if(batchText){
 assert.match(batchText,/^\d+$/);
 const claim=await request(`/api/application-batches/${batchText}/claim-next`,{});
 assert.equal(claim.item.applicationId,app);
 const dispatch=await request(`/api/application-batches/${batchText}/items/${claim.item.id}/execution`,{claimToken:claim.claimToken});
 assert.equal(dispatch.covered,true);assert(dispatch.operationId,JSON.stringify(dispatch.blockers));
 operation=await request(`/api/applications/${app}/execution/operations`);
 assert.equal(operation.id,dispatch.operationId);
 await request(`/api/application-batches/${batchText}/items/${claim.item.id}/result`,{claimToken:claim.claimToken,state:'READY_FOR_SUBMISSION',resultCode:'APPLICATION_EXECUTION_DISPATCHED',safeReason:'Controlled execution dispatched'});
 // Genuine exceptions do not prevent subsequent peers from being claimed.
 for(let n=0;n<4;n++){
  const peer=await request(`/api/application-batches/${batchText}/claim-next`,{});assert(peer);assert.notEqual(peer.item.applicationId,app);
  await request(`/api/application-batches/${batchText}/items/${peer.item.id}/result`,{claimToken:peer.claimToken,state:'WAITING_FOR_HUMAN',compactReason:n===0?'CAPTCHA':'QUESTION',resultCode:n===0?'CAPTCHA_REQUIRED':'QUESTION_HUMAN_REVIEW_REQUIRED',safeReason:'Synthetic isolated applicant exception'});
 }
}else operation = await request(`/api/applications/${app}/execution/operations`, { expectedScopeHash: review.scopeHash, acknowledged: true });
assert.equal(operation.state, 'AUTHORIZED');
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
let submissionCount = 0, browser, providerPage, session, task, reviewPasses = 0, networkEscapes = 0;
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
const adapter = { provider: 'ASHBY', canHandle: u => u.toString() === url, capabilities: { observation: { openApplicationForm: page => native.openApplicationForm(page), inspectIdentity: async (page) => { assert.equal(page.url(), url); assert.equal(await page.locator('#application').getAttribute('data-application'), String(app)); assert.equal(await page.locator('#application').getAttribute('data-requisition'), 'ashby:upload-fixture:requisition'); return { normalizedFormUrl: page.url(), externalFormKey: 'ashby:upload-fixture:requisition' }; }, collectObservation: async () => ({ questions, materialRequirements: [] }) }, fieldPreparation: native, guardedSelections: guarded, singleFileUpload: { openApplicationForm: page => native.openApplicationForm(page), inspectFileControl: (page, id) => native.inspectFileControl(page, `id:${id}`), prepareSingleFile: uploadOnPage }, humanChallenge: native, requiredStateVerification: { inspectRequiredState: async (page) => { const observed = await native.inspectRequiredState(page, [...textQuestions.map(q => q.externalQuestionId), ...identity.materials.map(m => 'id:' + m.externalId)], []); return { ...observed, controls: observed.controls.map(c => ({ ...c, externalId: c.kind === 'MATERIAL' ? c.externalId.slice(3) : c.externalId })), finalizationState: await page.locator('#submit').isEnabled() ? 'READY' : 'BLOCKED' }; } } } };
try {
    const attempt = await client.startPreparationExecutionAttempt(app, identity);
    const attemptId = attempt.attemptId;
    assert(attemptId);
    session = await client.createSupervisedBrowserSession(app, identity.sessionId);
    const authority = { applicationExecutionId: operation.id, approvalId: identity.preparationApprovalId, approvalVersion: identity.approvalVersion, formFingerprint: identity.snapshotFingerprint, answerVersions: new Map(fields.filter(f => f.selectionBinding).map(f => [f.externalId, f.selectionBinding.answerVersion])), expiresAt: identity.expiresAt, explicitlyAuthorized: true, historicalBlocker: false, requireCurrent: () => client.applicationExecutionStage(app, operation.id, 'RESTORING_ANSWERS'), progress: event => client.recordGuardedFieldProgress(app, identity.executionAuthorizationId, attemptId, { planItemId: field(event.externalId).id, phase: event.phase, state: event.state, failureCategory: event.failureCategory, interactionBegan: event.interactionBegan }) };
    await runContinuousSupervisedApplicationSession({ normalizedFormUrl: url, adapters: [adapter], requiredExternalIds: [...textQuestions.map(q => q.externalQuestionId), ...identity.materials.map(m => m.externalId)], optionalExternalIds: manifest.map(m => m.canonicalId), holdForFinalReview: !batchText,
        launchHeadedBrowser: async () => { browser = await chromium.launch({headless:!batchText}); const newContext = browser.newContext.bind(browser); browser.newContext = async () => { const context = await newContext({ serviceWorkers: 'block' }), newPage = context.newPage.bind(context); context.newPage = async () => { const page = await newPage(); await page.route('**/*', async (route) => { const requested = new URL(route.request().url()); if (requested.origin !== origin) {
            networkEscapes++;
            return route.abort();
        } if (requested.pathname === new URL(url).pathname)
            return route.fulfill({ contentType: 'text/html', body: html }); if (requested.pathname.startsWith('/upload/') || requested.pathname === '/submit') {
            const response = await route.fetch({ url: employer + requested.pathname });
            return route.fulfill({ response });
        } networkEscapes++; return route.abort(); }); return page; }; return context; }; return browser; },
        onProviderPageReady: async (page) => { providerPage = page; await adapter.capabilities.observation.inspectIdentity(page); await client.setSupervisedBrowserSessionState(session.sessionId, 'ACTIVE'); await client.markPreparationExecutionStage(app, identity.executionAuthorizationId, attemptId, 'BROWSER_STARTED'); await client.markPreparationExecutionStage(app, identity.executionAuthorizationId, attemptId, 'PROVIDER_CONTACT_STARTED'); await client.markPreparationProviderStarted(app, identity.executionAuthorizationId, attemptId); await client.applicationExecutionStage(app, operation.id, 'FORM_INSPECTED'); },
        executeTextRestoration: async (page) => { await client.applicationExecutionStage(app, operation.id, 'RESTORING_ANSWERS'); await client.markPreparationExecutionStage(app, identity.executionAuthorizationId, attemptId, 'PROVIDER_MUTATION_STARTED'); await client.markPreparationExecutionStage(app, identity.executionAuthorizationId, attemptId, 'FIELD_INTERACTION_STARTED'); const results = await executeApprovedFields(page, adapter, fields, questions, authority); assert(results.every(r => r.outcome === 'PREPARED')); await verifyAnswers(); await client.recordFieldResults(app, identity.sessionId, results); await client.markPreparationExecutionStage(app, identity.executionAuthorizationId, attemptId, 'FIELD_PREPARATION_COMPLETED'); await client.completeFieldPreparation(app, identity); },
        executeSingleFileUpload: async (page) => { await client.applicationExecutionStage(app, operation.id, 'UPLOADING_DOCUMENTS'); const satisfaction = []; for (const material of identity.materials) {
            const grant = await client.authorizeResumeUpload(app, { sessionId: identity.sessionId, snapshotId: identity.snapshotId, preparationApprovalId: identity.preparationApprovalId, executionAuthorizationId: identity.executionAuthorizationId, approvedFieldPlanId: identity.approvedFieldPlanId, careerMaterialId: material.materialId, expectedPlanHash: identity.planHash, acknowledged: true, providerUploadOperationId: identity.uploadOperationId });
            const c = await client.getResumeUploadContract(app, identity.sessionId, grant.authorizationId);
            assert.equal(await adapter.capabilities.singleFileUpload.inspectFileControl(page, c.externalId), 'EMPTY');
            const bytes = await client.getAuthorizedMaterial(app, grant.authorizationId, c.byteCapability);
            assert.equal(hash(Buffer.from(bytes)), material.sha256);
            await client.beginResumeUploadInteraction(app, identity.sessionId, grant.authorizationId);
            const result = await adapter.capabilities.singleFileUpload.prepareSingleFile(page, c.externalId, { name: c.materialFilename, mimeType: c.materialMimeType, buffer: Buffer.from(bytes) });
            const saved = await client.recordResumeUploadResult(app, grant.authorizationId, result.result, session.sessionId);
            await client.recordResumeUploadProviderVerification(app, saved.resultId, verificationRequest(saved.resultId, result.diagnostic));
            satisfaction.push({ externalId: c.externalId, state: 'VERIFIED_ATTACHED' });
        } await client.providerUploadOperation(app, identity.uploadOperationId, 'reconcile'); await client.applicationExecutionStage(app, operation.id, 'UPLOADS_VERIFIED'); return satisfaction; },
        onFinalReviewReady: async (page) => { assert.equal(page ?? providerPage, providerPage); reviewPasses++; assert(reviewPasses <= 2, 'Review recovery must be bounded in this fixture'); if (reviewPasses === 2)
            await providerPage.evaluate(() => document.querySelector('#application').prepend(window.detachedControl)); await client.setSupervisedBrowserSessionState(session.sessionId, 'WAITING_FOR_HUMAN'); task = await client.queueRetainedBrowserFinalReview(app, identity.sessionId, session.sessionId); await client.markHumanInterventionReturnChannelReady(app, task.id); },
        waitForContinue: async () => { console.error('fixture: review inspection', reviewPasses); assert.equal(submissionCount, 0); await verifyAnswers(); await verifyAttachments(); assert.equal(uploads.size, 2); if (reviewPasses === 1)
            await request(`/api/applications/${app}/human-review/${task.id}/start`, {}); await request(`/api/supervised-browser-sessions/${session.sessionId}/commands/focus`, { applicationId: app, taskId: task.id }); console.error('fixture: focus requested'); const waiting = waitForCareerOsCommand({ client }, session.sessionId, () => providerPage, { pollMs: 10 }); for (let i = 0; i < 100; i++) {
            if ((await client.getSupervisedBrowserSession(session.sessionId)).command === 'NONE')
                break;
            await new Promise(r => setTimeout(r, 10));
        } console.error('fixture: focus observed'); if (reviewPasses === 1)
            await providerPage.evaluate(() => { const n = document.getElementById('answer-0'); if (!n)
                throw new Error('Missing fixture control before detachment'); window.detachedControl = n; n.remove(); }); console.error('fixture: handing back'); await request(`/api/supervised-browser-sessions/${session.sessionId}/commands/hand-back`, { applicationId: app, taskId: task.id }); console.error('fixture: hand-back recorded'); return waiting; },
        onHumanHandBack: async (page) => { assert.equal(page, providerPage); await adapter.capabilities.observation.inspectIdentity(page); assert.equal(await page.locator('#answer-0').count(), 1, 'Detached field requires a fresh observation'); await verifyAnswers(); await verifyAttachments(); },
        onReadyForFinalization: async (page) => { await adapter.capabilities.observation.inspectIdentity(page); await verifyAnswers(); await verifyAttachments(); const contract = await client.applicationExecutionFinalContract(app, operation.id, { destinationUrl: url, formExternalKey: 'ashby:upload-fixture:requisition', answers: await verifyAnswers() }); assert.equal(contract.expectedForms.length, 4); await client.beginSubmissionInteraction(contract); await page.getByRole('button', { name: 'Submit application', exact: true }).click(); await page.getByRole('heading', { name: 'Application received', exact: true }).waitFor(); const receipt = JSON.parse(await page.locator('#confirmation').textContent()); assert.equal(receipt.application, app); assert.equal(receipt.requisition, 'ashby:upload-fixture:requisition'); const observed = enforceSubmissionParticipation({ interactionAttempted: true, outcome: 'ACCEPTED', confirmationStatePresent: true, providerSubmissionReferenceHash: hash(receipt.receipt), safeMessage: 'Synthetic visible correlated confirmation', identityCorrelationVerified: true, formResults: receipt.forms }, contract.expectedForms); assert.equal(observed.outcome, 'ACCEPTED'); const result = await client.recordSubmissionResult(contract, { status: 'SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION', interactionAttempted: true, safeMessage: observed.safeMessage }); await client.recordSubmissionVerification(app, result.resultId, { verificationKey: hash(JSON.stringify(receipt)), outcome: observed.outcome, providerSubmissionReferenceHash: observed.providerSubmissionReferenceHash, confirmationStatePresent: true, observedAt: new Date().toISOString() }); await client.applicationExecutionAction(app, operation.id, 'reconcile'); },
    });
    await client.setSupervisedBrowserSessionState(session.sessionId, 'ENDED');
    await client.finishPreparationExecutionAttempt(app, identity.executionAuthorizationId, attemptId, 'COMPLETED', null);
    assert.equal(submissionCount, 1);
    assert.equal(reviewPasses, batchText ? 0 : 2);
    assert.equal(networkEscapes, 0);
    assert.deepEqual([...uploadCounts.values()], [1, 1]);
    assert.equal((await request(`/api/applications/${app}/execution/operations`)).state, 'CONFIRMED');
    console.log('VERIFIED_BROWSER_JOURNEY: actual DOM fields, 3 persisted surveys, both acknowledged uploads, retained review, one submit and correlated confirmation.');
}
finally {
    for (const release of releaseUploads.values())
        release();
    await browser?.close();
    await new Promise(resolve => server.close(resolve));
}

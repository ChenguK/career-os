import {observeBrowser, inspectSharedHumanChallenge} from '../BrowserObservation.js';
import {verifyJobPageIdentity} from "../JobPageIdentity.js";
import type { Locator, Page, Response } from "playwright";
import type { ApprovedFieldPlanItem, FieldPreparationResult, FormObservation,
  ResumeUploadDiagnostic } from "../domain.js";
import type { AtsAdapter, AtsCapabilities, FileControlState, SingleFilePayload } from "./AtsAdapter.js";
import {ObservationNavigationError} from "../ObservationFailure.js";
import { ObservationContractError } from "../ObservationContract.js";
import {revealApplicationDisclosures} from "../ProgressiveFormDiscovery.js";

export async function inspectionChallengeKind(page: Page): Promise<"SIGN_IN" | "VERIFICATION" | "POSSIBLE_VERIFICATION" | null> {
  const observation = await observeBrowser(page);
  if (observation.condition === 'AUTHENTICATION') return 'SIGN_IN';
  if (observation.condition === 'VERIFICATION') return 'VERIFICATION';
  if (observation.condition === 'POSSIBLE_VERIFICATION') return 'POSSIBLE_VERIFICATION';
  return null;
}

/**
 * Standards-based fallback for deterministic HTML controls. External identities
 * are interpreted at this edge as `id:<value>` or `name:<value>`; core never
 * guesses from labels, visual order, or frontend-framework internals.
 */
export class GenericHtmlAdapter implements AtsAdapter {
  readonly provider = "GENERIC_HTML";
  readonly standardsCapabilityProvider = "NATIVE_HTML" as const;
  private approvedOrigin: string | null = null;
  private readonly navigationDestinations = new Set<string>();
  private readonly redirectTransitions = new Set<string>();

  /** Observation navigation only. This does not authorize fields, files or submission. */
  permitsObservationNavigation(url: string, redirectedFrom?: string): boolean {
    const destination = this.navigationUrl(url);
    if (!destination) return false;
    if (redirectedFrom) {
      const predecessor=this.navigationUrl(redirectedFrom);
      if(!predecessor || !(this.canHandle(predecessor)||this.navigationDestinations.has(predecessor.href)))return false;
      const transition=predecessor.href+" -> "+destination.href;
      if(!this.redirectTransitions.has(transition)){
        if(this.redirectTransitions.size>=4)return false;
        this.redirectTransitions.add(transition);
      }
      this.navigationDestinations.add(destination.href);
    }
    return this.canHandle(destination)||this.navigationDestinations.has(destination.href);
  }

  observeRedirects(response: Response | null): string|null {
    if (!response) return null;
    const chain=[];
    for(let request: import("playwright").Request|null=response.request();request;request=request.redirectedFrom())
      chain.unshift(request);
    if(chain.length>5)throw new ObservationContractError("APPLICATION_NAVIGATION_LIMIT");
    for(const request of chain) {
      if (request.method()!=="GET" || !this.permitsObservationNavigation(request.url(),request.redirectedFrom()?.url()))
        throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
      const previous=request.redirectedFrom();
      if(previous){
        const source=new URL(previous.url()),destination=new URL(request.url());
        console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:"REDIRECT",
          source:source.origin+source.pathname,destination:destination.origin+destination.pathname}));
      }
    }
    return chain[0]?.url()??null;
  }

  private navigationUrl(value: string): URL | null {
    try {
      const url = new URL(value);
      if (url.protocol !== "https:" || url.username || url.password) return null;
      url.hash = "";
      return url;
    } catch { return null; }
  }

  private verifiedJobIdentifier:string|null=null;
  private async verifyJobIdentity(page: Page, identity: {company:string;title:string}): Promise<void> {
    this.verifiedJobIdentifier=await verifyJobPageIdentity(page,identity,this.verifiedJobIdentifier);
    const url=new URL(page.url());
    console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:"IDENTITY_VERIFIED",destination:url.origin+url.pathname}));
  }

  readonly capabilities: AtsCapabilities = {
    observation: this,
    publicDomObservation: this,
    fieldPreparation: this,
    singleFileUpload: this,
    requiredStateVerification:this,
    humanChallenge:this,
  };

  canHandle(url: URL): boolean {
    if (url.protocol !== "https:" || url.username || url.password) return false;
    if (this.approvedOrigin === null) this.approvedOrigin = url.origin;
    return url.origin === this.approvedOrigin;
  }

  // Provider adapters may recognize an exact application container; the generic default
  // still excludes GET/search forms. Discovery and extraction must use the same scope.
  constructor(private readonly formSelector = 'form:not([role="search"]):not([method="get" i])') {}

  private inspectionPage:Page|undefined;
  currentInspectionPage():Page|undefined{return this.inspectionPage;}
  async verifyAssistedPage(page:Page,identity:{company:string;title:string}):Promise<void>{
    if(!this.permitsObservationNavigation(page.url()))throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
    await this.verifyJobIdentity(page,identity);
  }
  /** Human navigation remains read-only; final identity is checked again on handback. */
  async permitsApplicantNavigation(url:string,page:Page,identity?:{company:string;title:string}):Promise<boolean>{
    const destination=this.navigationUrl(url);
    if(!destination)return false;
    if(this.permitsObservationNavigation(url))return true;
    const current=this.navigationUrl(page.url());
    if(!current||!this.permitsObservationNavigation(current.href))return false;
    if(destination.origin!==current.origin){
      if(!identity)return false;
      await this.verifyJobIdentity(page,identity);
      const links=page.getByRole("link",{name:/^(apply|apply now|apply for this job)$/i});
      let matching=false;
      for(const link of await links.all())if(await link.isVisible()){
        const href=await link.getAttribute("href");
        if(href&&this.navigationUrl(new URL(href,page.url()).href)?.href===destination.href)matching=true;
      }
      if(!matching)return false;
    }
    this.navigationDestinations.add(destination.href);
    return true;
  }
  private async hasInspectionChallenge(page:Page):Promise<boolean>{
    return await inspectionChallengeKind(page)!==null;
  }
  private readonly activatedApplyControls=new Set<string>();

  private async followApplyButton(page:Page,identity:{company:string;title:string}|undefined,deadline:number):Promise<Page|null>{
    const candidates=[];
    for(const button of await page.getByRole("button",{name:/^(apply|apply now|apply for this job)$/i}).all())
      if(await button.isVisible())candidates.push(button);
    if(candidates.length===0)return null;
    if(candidates.length!==1)throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
    if(!identity)throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
    await this.verifyJobIdentity(page,identity);
    const button=candidates[0];
    const handler=(await button.getAttribute("onclick"))?.trim()??"";
    const key=page.url()+" "+handler;
    if(this.activatedApplyControls.has(key)||await button.getAttribute("type")!=="button" ||
       await button.evaluate(element=>!!element.closest("form")))
      throw new ObservationContractError("APPLICATION_APPLY_ACTION_UNVERIFIED");
    const navigation=handler.match(/^(?:window\.)?location\.href\s*=\s*(["'])([^"'\\\r\n]+)\1\s*;?$/) ??
      handler.match(/^(?:window\.)?location\.(?:assign|replace)\(\s*(["'])([^"'\\\r\n]+)\1\s*\)\s*;?$/);
    const popup=handler.match(/^(?:return\s+)?window\.open\(\s*(["'])([^"'\\\r\n]+)\1\s*(?:,\s*(["'])_blank\3\s*)?\)\s*;?$/);
    const reveal=handler.match(/^document\.getElementById\(\s*(["'])([A-Za-z][\w:-]{0,100})\1\s*\)\.hidden\s*=\s*false\s*;?$/);
    const timeout=Math.max(1,deadline-Date.now());
    if(reveal){
      const id=reveal[2],target=page.locator(`[id=${JSON.stringify(id)}]`);
      if(await button.getAttribute("aria-controls")!==id || await target.count()!==1 || await target.isVisible() ||
         !await target.evaluate(element=>element.matches("form")||!!element.querySelector("form")))
        throw new ObservationContractError("APPLICATION_APPLY_ACTION_UNVERIFIED");
      this.activatedApplyControls.add(key);
      await button.click({timeout});
      await target.waitFor({state:"visible",timeout});
      console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:"APPLICATION_REVEALED"}));
      return page;
    }
    const effect=navigation??popup;
    const destination=effect&&URL.canParse(effect[2],page.url())?this.navigationUrl(new URL(effect[2],page.url()).href):null;
    if(!destination)throw new ObservationContractError("APPLICATION_APPLY_ACTION_UNVERIFIED");
    this.activatedApplyControls.add(key);
    this.navigationDestinations.add(destination.href);
    const opened:Page[]=[];
    const navigationResponses:Response[]=[];
    const context=page.context();
    const onPage=(surface:Page)=>{opened.push(surface);};
    const onResponse=(response:Response)=>{if(response.request().isNavigationRequest())navigationResponses.push(response);};
    context.on("page",onPage);
    context.on("response",onResponse);
    try{
      let result=page;
      let navigationRoot:string|null=null;
      if(popup){
        const [surface]=await Promise.all([page.waitForEvent("popup",{timeout:Math.min(timeout,5000)}).catch(error=>{
          console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:"POPUP_NOT_OBSERVED",blockedByBrowser:"UNKNOWN",parentAvailable:!page.isClosed()}));
          throw Object.assign(new ObservationNavigationError("NAVIGATION_TIMEOUT",error),{navigationStage:"POPUP_NOT_OBSERVED"});
        }),button.click({timeout})]);
        if(await surface.opener()!==page)throw new ObservationContractError("APPLICATION_APPLY_ACTION_UNVERIFIED");
        result=surface;
        await result.waitForLoadState("domcontentloaded",{timeout});
        const response=navigationResponses.slice().reverse().find(candidate=>candidate.request().frame().page()===result);
        if(response)navigationRoot=this.observeRedirects(response);
      }else{
        const [response]=await Promise.all([page.waitForNavigation({waitUntil:"domcontentloaded",timeout}),button.click({timeout})]);
        navigationRoot=this.observeRedirects(response);
      }
      if(opened.length!==(popup?1:0))throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
      if(this.navigationUrl(navigationRoot??result.url())?.href!==destination.href)throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
      if(!this.permitsObservationNavigation(result.url()))throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
      if(!await this.hasInspectionChallenge(result))await this.verifyJobIdentity(result,identity);
      console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:popup?"APPLY_POPUP":"APPLY_BUTTON",destination:destination.origin+destination.pathname}));
      return result;
    }finally{context.off("page",onPage);context.off("response",onResponse);}
  }

  // Called only during initial authorized observation. Later actions use the bound form directly.
  async discoverApplicationForm(
    page: Page, authorizedUrl = page.url(), identity?: {company:string;title:string}, validateNativeControls=true,
  ): Promise<Page> {
    this.inspectionPage=page;
    const authorized = new URL(authorizedUrl);
    const deadline = Date.now() + 30000;
    for (let depth=0; depth<=4; depth++) {
      const current = new URL(page.url());
      if(await page.getByRole("heading",{name:/^(this (job|position) is no longer accepting applications|this (job|position) has been closed|position closed|job closed)[.!]?$/i}).count()>0)
        throw new ObservationContractError("APPLICATION_LISTING_CLOSED");
      if (/^\/(?:search|jobs\/search|jobs?-search)\/?$/i.test(current.pathname) ||
          await page.getByRole("heading",{name:/^(job )?search results\b/i}).count() > 0)
        throw new ObservationContractError("APPLICATION_SEARCH_RESULTS");
      const challenge=await inspectionChallengeKind(page);
      if(challenge)throw new ObservationContractError(challenge==="SIGN_IN"?"APPLICATION_SIGN_IN_REQUIRED":challenge==="POSSIBLE_VERIFICATION"?"APPLICATION_VERIFICATION_UNCERTAIN":"APPLICATION_VERIFICATION_REQUIRED");
      if (current.origin !== authorized.origin || current.pathname!==authorized.pathname && !this.navigationDestinations.has(current.href)) {
        if (!identity) throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
        await this.verifyJobIdentity(page,identity);
      }
      if (await page.locator(this.formSelector).first().isVisible()) {
        if(identity)await this.verifyJobIdentity(page,identity);
        await this.openApplicationForm(page,validateNativeControls);
        return page;
      }
      const links=page.getByRole("link",{name:/^(apply|apply now|apply for this job)$/i});
      const visible=[];
      for (const link of await links.all()) if (await link.isVisible()) visible.push(link);
      let visibleButton=false;
      for(const button of await page.getByRole("button",{name:/^(apply|apply now|apply for this job)$/i}).all())
        if(await button.isVisible())visibleButton=true;
      if (visible.length>1 || visible.length>0&&visibleButton) throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
      if (visible.length!==1) {
        if(depth===4||Date.now()>=deadline)throw new ObservationContractError("APPLICATION_NAVIGATION_LIMIT");
        let destination:Page|null;
        try{destination=await this.followApplyButton(page,identity,deadline);}
        catch(error){
          if(error instanceof ObservationContractError||error instanceof ObservationNavigationError)throw error;
          throw new ObservationNavigationError(
            page.isClosed()||!page.context().browser()?.isConnected()?"BROWSER_DISCONNECTED":
              error instanceof Error&&error.name==="TimeoutError"?"NAVIGATION_TIMEOUT":"NAVIGATION_FAILED",error);
        }
        if(!destination)break;
        page=destination;
        this.inspectionPage=page;
        continue;
      }
      const link=visible[0];
      const href=await link.getAttribute("href");
      const destination=href && URL.canParse(href,current) ? this.navigationUrl(new URL(href,current).href) : null;
      if (!destination || await link.getAttribute("download")!==null ||
          await link.evaluate(element=>!!element.closest("form"))) break;
      const path=current.pathname.replace(/\/$/,"");
      const legacySameOrigin=current.origin===authorized.origin && current.pathname===authorized.pathname && destination.origin===authorized.origin && path &&
        destination.pathname===path+"/apply";
      if (identity || !legacySameOrigin) {
        if (!identity) throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
        await this.verifyJobIdentity(page,identity);
      }
      if (depth===4 || Date.now()>=deadline)
        throw new ObservationContractError("APPLICATION_NAVIGATION_LIMIT");
      this.navigationDestinations.add(destination.href);
      console.info(JSON.stringify({event:"APPLICATION_NAVIGATION",stage:"FOLLOW_APPLY",
        source:current.origin+current.pathname,destination:destination.origin+destination.pathname}));
      // Only explicit anchors are navigational evidence. Script-only controls need assistance.
      // Resolve the anchor in this page so the existing observation session keeps ownership.
      try {
        this.observeRedirects(await page.goto(destination.href,{waitUntil:"domcontentloaded",timeout:Math.max(1,deadline-Date.now())}));
      } catch(error) {
        if(error instanceof ObservationContractError||error instanceof ObservationNavigationError)throw error;
        throw new ObservationNavigationError(
          page.isClosed() || !page.context().browser()?.isConnected() ? "BROWSER_DISCONNECTED" :
            error instanceof Error && error.name==="TimeoutError" ? "NAVIGATION_TIMEOUT" : "NAVIGATION_FAILED",error);
      }
      if (new URL(page.url()).origin!==authorized.origin&&!await this.hasInspectionChallenge(page)) {
        if (!identity) throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
        await this.verifyJobIdentity(page,identity);
      }
    }
    await this.openApplicationForm(page,validateNativeControls);
    if(identity)await this.verifyJobIdentity(page,identity);
    return page;
  }

  async openApplicationForm(page: Page, validateNativeControls=true): Promise<void> {
    const forms = page.locator(this.formSelector);
    const challenge=await inspectionChallengeKind(page);
    if(challenge)throw new ObservationContractError(challenge==="SIGN_IN"?"APPLICATION_SIGN_IN_REQUIRED":challenge==="POSSIBLE_VERIFICATION"?"APPLICATION_VERIFICATION_UNCERTAIN":"APPLICATION_VERIFICATION_REQUIRED");
    try { await forms.first().waitFor({ state: "visible", timeout: 15000 }); }
    catch { throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND"); }
    if (await forms.count() !== 1)
      throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
    if (validateNativeControls && await forms.getAttribute("novalidate") !== null)
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
  }

  async inspectIdentity(page: Page) {
    const url = new URL(page.url()); url.hash = "";
    return { normalizedFormUrl: url.toString(), externalRequisitionId: null,
      externalFormKey: `generic:${url.origin}${url.pathname}` };
  }

  async collectObservation(page: Page): Promise<FormObservation> {
    await this.openApplicationForm(page,false);
    return collectSharedFormObservation(page,this.formSelector);
  }

  async prepareFields(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]> {
    const results: FieldPreparationResult[] = [];
    let blocked = false;
    for (const field of fields) {
      if (blocked) { results.push(fieldResult(field.id, "SKIPPED", "Not attempted after structural identity failure")); continue; }
      let locator = exactLocator(page, field.externalId); let count = await locator.count();
      if (count > 1 && field.answerType === "TEXT" && field.textValue !== null) {
        const radios = exactLocator(page, field.externalId, "radio", field.textValue);
        if (await radios.count() === 1) { locator = radios; count = 1; }
      }
      if (count !== 1) { results.push(fieldResult(field.id, "FAILED",
        count === 0 ? "Approved field identity was not found" : "Approved field identity was ambiguous")); blocked = true; continue; }
      try {
        if(!await locator.isVisible()||!await locator.isEnabled())throw new Error("Control unavailable");
        if(await locator.evaluate(element=>element.getAttribute('role')==='combobox'||element.hasAttribute('list')||element.hasAttribute('aria-autocomplete')||!!(element.closest('.application-field')??element.parentElement)?.querySelector('[role=listbox],.dropdown-results,input[type=hidden][name*="location" i]')))throw new Error('Structured option selection requires verified support');
        const structure=await nativeStructure(locator);
        if (await locator.evaluate(element => element instanceof HTMLSelectElement)) {
          const option = await approvedNativeOption(locator, field.externalId, field.textValue);
          await locator.selectOption({ value: option.value });
        } else if (await locator.evaluate(element => element instanceof HTMLInputElement && element.type === "radio")) {
          await locator.check();
        } else if (field.answerType === "BOOLEAN") {
          if (field.booleanValue) await locator.check(); else await locator.uncheck();
        }
        else await locator.fill(field.answerType === "NUMBER" ? String(field.numberValue) : field.textValue ?? "");
        const verified=await locator.evaluate((element,expected)=>{
          if((element instanceof HTMLInputElement||element instanceof HTMLTextAreaElement||element instanceof HTMLSelectElement)&&!element.validity.valid)return false;
          if(element instanceof HTMLInputElement&&(element.type==='checkbox'||element.type==='radio'))return element.checked===(element.type==='radio'?true:expected.booleanValue===true);
          if(element instanceof HTMLSelectElement){let value=expected.textValue;try{const parsed=JSON.parse(value??'');if(parsed&&typeof parsed==='object')value=parsed.value;}catch{/* Plain approved value. */}return element.value===(value??'')&&element.selectedOptions.length===1;}
          return (element as HTMLInputElement).value===(expected.answerType==='NUMBER'?String(expected.numberValue):expected.textValue??'');
        },field);
        if(!verified||structure!==await nativeStructure(locator))throw new Error('Readback or conditional structure changed');
        results.push(fieldResult(field.id, "PREPARED", null, new Date().toISOString()));
      } catch { blocked=true;results.push(fieldResult(field.id, "FAILED", "The approved field could not be verified. Review the current form before continuing.")); }
    }
    return results;
  }

  async inspectFileControl(page: Page, externalId: string): Promise<FileControlState> {
    const locator = exactLocator(page, externalId, "file"); const count = await locator.count();
    if (count === 0) return "MISSING"; if (count > 1) return "AMBIGUOUS";
    return await locator.evaluate((input: HTMLInputElement) => input.files?.length ? "EXISTING_FILE_PRESENT" : "EMPTY");
  }

  async prepareSingleFile(page: Page, externalId: string, payload: SingleFilePayload) {
    const locator = exactLocator(page, externalId, "file");
    try {
      await locator.setInputFiles(payload);
      return { result: { status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,
        interactionAttempted: true, safeMessage: "File interaction completed; provider verification is unavailable" },
      diagnostic: indeterminateDiagnostic(await locator.count()) };
    } catch {
      return { result: { status: "FAILED_PROVIDER" as const, interactionAttempted: true,
        safeMessage: "The provider did not complete the authorized file interaction" },
      diagnostic: indeterminateDiagnostic(await locator.count()) };
    }
  }

  async inspectHumanChallenge(page: Page) { return inspectSharedHumanChallenge(page); }
  async inspectRequiredState(page:Page,requiredIds:readonly string[],optionalIds:readonly string[]){
    const form=page.locator(this.formSelector);
    await revealApplicationDisclosures(page,form);
    const controls=[];for(const externalId of requiredIds){const locator=exactLocator(page,externalId);const count=await locator.count();let satisfied=false,kind:"FIELD"|"MATERIAL"="FIELD";
      if(count===1){satisfied=await locator.evaluate((element:HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement)=>{if(element instanceof HTMLInputElement&&element.type==="file")return (element.files?.length??0)>0;if(element instanceof HTMLInputElement&&(element.type==="checkbox"||element.type==="radio"))return element.checked;return element.value.trim().length>0;});kind=await locator.evaluate((element:HTMLInputElement)=>element instanceof HTMLInputElement&&element.type==="file"?"MATERIAL":"FIELD");}controls.push({externalId,required:true,satisfied,kind});}
    const optionalUnansweredIds=[];for(const id of optionalIds){const locator=exactLocator(page,id);if(await locator.count()!==1||!await locator.evaluate((element:HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement)=>element.value.trim().length>0))optionalUnansweredIds.push(id);}
    const known=new Set([...requiredIds,...optionalIds]);
    const unapprovedRequiredExternalIds=await form.locator('input[required]:not([type=hidden]):not([type=submit]),textarea[required],select[required],[aria-required="true"]:is(input,textarea,select)').evaluateAll(elements=>elements.map(element=>{
      const control=element as HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement;
      return control.id?`id:${control.id}`:control.getAttribute("name")?`name:${control.getAttribute("name")}`:null;
    }).filter((id):id is string=>!!id));
    return {controls,optionalUnansweredIds,unapprovedRequiredExternalIds:[...new Set(unapprovedRequiredExternalIds.filter(id=>!known.has(id)))],finalizationState:"INDETERMINATE" as const};
  }
}

function exactLocator(page: Page, externalId: string, type?: string, selectedValue?: string): Locator {
  const split = externalId.indexOf(":"); if (split <= 0) return page.locator(":not(*)");
  const kind = externalId.slice(0, split), value = externalId.slice(split + 1);
  if (!value || (kind !== "id" && kind !== "name")) return page.locator(":not(*)");
  const attribute = kind === "id" ? "id" : "name";
  const control = type ? `input[type="${type}"]` : ":is(input,textarea,select)";
  return page.locator(`${control}[${attribute}="${css(value)}"]${selectedValue === undefined ? "" : `[value="${css(selectedValue)}"]`}`);
}
function css(value: string): string { return value.replace(/\\/g, "\\\\").replace(/"/g, '\\"'); }
async function approvedNativeOption(locator: Locator, externalId: string, approvedValue: string | null) {
  if (approvedValue === null) return { value: "" };
  let value = approvedValue, externalOptionId: string | null = null;
  try {
    const parsed = JSON.parse(approvedValue) as unknown;
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
      const candidate = parsed as { externalOptionId?: unknown; value?: unknown };
      if (typeof candidate.externalOptionId !== "string" || !candidate.externalOptionId ||
          typeof candidate.value !== "string") throw new Error("Approved selection identity is invalid");
      externalOptionId = candidate.externalOptionId; value = candidate.value;
    }
  } catch (error) {
    if (approvedValue.trim().startsWith("{")) throw error;
  }
  const options = await locator.locator("option").evaluateAll(elements => elements.map(element => ({
    id: (element as HTMLOptionElement).id,
    value: (element as HTMLOptionElement).value,
  })));
  const matches = options.filter(option => option.value === value);
  if (matches.length !== 1) throw new Error("Approved selection value is missing or ambiguous");
  if (externalOptionId !== null) {
    const expected = matches[0]!.id ? `id:${matches[0]!.id}` : `${externalId}:value:${value}`;
    if (externalOptionId !== expected) throw new Error("Approved selection identity does not match the provider control");
  }
  return { value };
}
function fieldResult(planItemId: number, outcome: FieldPreparationResult["outcome"], safeMessage: string | null,
  preparedAt: string | null = null): FieldPreparationResult { return { planItemId, outcome, safeMessage, preparedAt }; }
function indeterminateDiagnostic(candidateCount: number): ResumeUploadDiagnostic {
  return { outcome: "PROVIDER_STATE_INDETERMINATE", network: [], widget: { candidateCount,
    enabled: candidateCount === 1, attachmentPresent: false, removeControlPresent: false,
    replaceControlPresent: false, statusRolePresent: false, progressPresent: false,
    errorState: false, successState: false, additionalActionPresent: false }, timedOut: false,
  observationDurationMs: 0, pendingRequestCount: 0 };
}

/** Cheap structural comparison within this field's form; no full provider rediscovery or answer capture. */
async function nativeStructure(control:Locator):Promise<string>{return control.evaluate(element=>JSON.stringify(Array.from((element.closest('form')??element.parentElement!).querySelectorAll('input:not([type=hidden]),textarea,select')).filter(e=>e.getClientRects().length>0).map(e=>({id:e.id,name:e.getAttribute('name'),type:e.getAttribute('type'),required:e.hasAttribute('required'),options:e instanceof HTMLSelectElement?Array.from(e.options).map(o=>[o.id,o.value]):[]}))));}

/** One shared read-only DOM snapshot. Interaction support and authority are evaluated later. */
export async function collectSharedFormObservation(page:Page,formSelector:string):Promise<FormObservation>{
    const form=page.locator(formSelector);
    await revealApplicationDisclosures(page,form);
    return form.evaluate(form => {
      const controls = Array.from(form.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
        "input:not([type=hidden]):not([type=submit]):not([type=button]),textarea,select,[role=combobox]:not(input):not(select)"));
      const required=(e:Element)=>e.hasAttribute('required')||e.getAttribute('aria-required')==='true'||!!e.closest('fieldset[aria-required="true"],[role=group][aria-required="true"]')||[...((e as HTMLInputElement).labels??[])].some(l=>/[*✱]\s*$/.test(l.textContent??''))||/[*✱]\s*$/.test(e.closest('fieldset')?.querySelector(':scope > legend')?.textContent??'');
      const identity = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) =>
        control.id ? `id:${control.id}` : control.name ? `name:${control.name}` : null;
      const label = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) => {
        const clean=(value:string)=>value.replace(/[\s*✱]+$/u,"").trim();
        const referenced=control.getAttribute("aria-labelledby")?.trim().split(/\s+/);
        if(referenced?.length){const nodes=referenced.map(id=>document.getElementById(id));if(nodes.every(Boolean)){const value=clean(nodes.map(n=>n!.textContent??"").join(" "));if(value)return value;}}
        const aria=control.getAttribute("aria-label");if(aria?.trim())return clean(aria);
        const labels=[...control.labels??[]].map(native=>{const copy=native.cloneNode(true) as HTMLElement;copy.querySelectorAll('input,textarea,select,button,script,style,[role=listbox],[aria-live],.dropdown-container,.application-field').forEach(e=>e.remove());return clean(copy.textContent??"");}).filter(Boolean);
        const unique=[...new Set(labels)];if(unique.length===1)return unique[0];
        // A sibling label in the same explicit question/control pair is structural association,
        // unlike a nearest-text search across unrelated questions.
        const pair=control.closest('.application-field')?.parentElement;
        const direct=pair?.querySelectorAll(':scope > .application-label');
        if(direct?.length===1)return clean(direct[0].textContent??'');
        const group=control.closest('fieldset,[role="group"],[data-question-id],.application-question');
        const heading=group?.querySelector(':scope > legend,:scope > .application-label,:scope > [data-question-label]');
        const members=group?.querySelectorAll('input:not([type=hidden]),textarea,select');
        return heading&&members?.length===1?clean(heading.textContent??''):null;
      };
      const questions: FormObservation["questions"] = [];
      const materialRequirements: FormObservation["materialRequirements"] = [];
      const seenGroups=new Set<string>();
      controls.forEach((control, displayOrder) => {
        const externalId = identity(control); if (!externalId) {
          if(control.getClientRects().length>0)throw new Error('CUSTOM_FIELD_IDENTITY_MISSING');return;
        }
        if (control instanceof HTMLInputElement && control.type === "file") {
          const materialLabel=label(control) ?? externalId;
          const normalized=`${externalId} ${materialLabel}`;
          materialRequirements.push({ externalFieldId: externalId, materialType: /(^|\b)resume(\b|$)/i.test(normalized)?"RESUME":/(^|\b)cover[\s_-]*letter(\b|$)/i.test(normalized)?"COVER_LETTER":"OTHER",
            label: materialLabel, required: required(control),
            acceptTypes: control.accept || null, displayOrder, pageKey: "application" }); return;
        }
        const input = control instanceof HTMLInputElement ? control.type : "text";
        const isChoice=input==='radio'||input==='checkbox';
        const group=control.closest('fieldset,[role="group"],[data-question-id],.application-question');
        const choices=isChoice&&control.name?controls.filter(c=>c instanceof HTMLInputElement&&c.type===input&&c.name===control.name&&c.closest('fieldset,[role="group"],[data-question-id],.application-question')===group):[];
        const grouped=choices.length>1;
        const groupId=grouped?`name:${control.name}`:externalId;
        if(grouped&&seenGroups.has(groupId))return;
        if(grouped)seenGroups.add(groupId);
        const parentLabel=group?.querySelector(':scope > legend,:scope > .application-label,:scope > [data-question-label]')?.textContent?.replace(/[\s*✱]+$/u,'').trim();
        const section=control.closest('.section,[data-section-id]');
        const sectionLabel=control.closest('fieldset')?.querySelector(':scope > legend')?.textContent?.trim()||section?.querySelector(':scope > h3,:scope > h4,:scope > legend')?.textContent?.trim()||null;
        const described=control.getAttribute('aria-describedby')?.split(/\s+/).map(id=>document.getElementById(id)?.textContent??'')??[];
        const explicit=group?[...group.querySelectorAll(':scope > .application-question-description,:scope > .application-description,:scope > [data-question-instructions]')].filter(e=>e.getClientRects().length>0).map(e=>e.textContent??''):[];
        const instructions=[sectionLabel,...described,...explicit].filter(Boolean).join(' ').replace(/\s+/g,' ').trim()||null;
        const ownLabel=grouped?parentLabel:label(control);
        // Preserve exact section instructions when they supply the unit/meaning of a card field.
        const fullLabel=ownLabel&&sectionLabel&&/years|months|experience/i.test(sectionLabel)?`${sectionLabel} — ${ownLabel}`:ownLabel;
        const field=control.closest('.application-field')??control.parentElement;
        const interactionKind=control.getAttribute('role')==='combobox'||control.hasAttribute('list')||control.hasAttribute('aria-autocomplete')||!!field?.querySelector('[role=listbox],.dropdown-results,input[type=hidden][name*="location" i]')?'AUTOCOMPLETE':control instanceof HTMLSelectElement?'NATIVE_SELECT':grouped||input==='radio'||!!control.closest('fieldset.checkbox')?'CUSTOM_SELECTION':'PLAIN';
        const answerType = control.getAttribute("role")==="combobox" ? "SINGLE_SELECT" : control instanceof HTMLSelectElement ? (control.multiple ? "MULTI_SELECT" : "SINGLE_SELECT")
          : input === "checkbox" ? (grouped?"MULTI_SELECT":"BOOLEAN") : input === "radio" ? "SINGLE_SELECT"
            : input === "number" ? "NUMBER" : "TEXT";
        questions.push({ externalQuestionId: groupId, questionText: fullLabel ?? externalId,
          answerType, required: grouped?choices.some(required):required(control), pageKey: "application", displayOrder, availability:control.disabled?"DISABLED":control.getClientRects().length===0?"HIDDEN":"AVAILABLE", options: grouped?choices.map((choice,order)=>({externalOptionId:choice.id?`id:${choice.id}`:`${groupId}:value:${(choice as HTMLInputElement).value}`,value:(choice as HTMLInputElement).value,label:label(choice)??"Question text could not be identified.",displayOrder:order})):control instanceof HTMLSelectElement
            ? [...control.options].filter(option=>option.value&&!option.disabled&&!option.hidden&&!(option.parentElement instanceof HTMLOptGroupElement&&option.parentElement.disabled))
              .map((option,order)=>({externalOptionId:option.id?`id:${option.id}`:`${externalId}:value:${option.value}`,value:option.value,label:option.label,displayOrder:order})) : control.getAttribute('role')==='combobox' ? [...document.querySelectorAll(`[id="${CSS.escape(control.getAttribute('aria-controls')??'')}"] [role=option]`)].filter(option=>!!option.id).map((option,order)=>({externalOptionId:option.id?`id:${option.id}`:`${externalId}:option:${order}`,value:option.getAttribute('data-value')??option.textContent?.trim()??'',label:option.textContent?.trim()??'',displayOrder:order})) : [],
          fieldEvidence: {constraints:{observed:true,pattern:control.getAttribute('pattern'),min:control.getAttribute('min'),max:control.getAttribute('max'),inputMode:control.getAttribute('inputmode'),validationMessage:'validity' in control&&control.validity.customError&&!control.value&&'validationMessage' in control?String(control.validationMessage).slice(0,1000):null,customError:'validity' in control&&Boolean(control.validity.customError)},...((control instanceof HTMLInputElement||control instanceof HTMLTextAreaElement)&&control.maxLength>=0?{maxLength:control.maxLength}:{}),parentQuestionId:group?.id||group?.getAttribute("data-question-id")||(control.name?.startsWith("cards[")?`name:${control.name.replace(/\[field[^\]]*\]$/,'')}`:null),conditionalControlId:control.getAttribute("data-depends-on")||group?.getAttribute("data-depends-on")||null,accessibleLabel:fullLabel??null,placeholder:control.getAttribute("placeholder"),instructions,interactionKind,inputName:control.name||null,inputId:control.id||null,
            inputType:control instanceof HTMLSelectElement?'select':control instanceof HTMLTextAreaElement?'textarea':control.type,
            autocomplete:control.getAttribute('autocomplete'),scopeLabel:sectionLabel} });
      });
      return { questions, materialRequirements };
    }).catch(error=>{
      if(String(error).includes('CUSTOM_FIELD_IDENTITY_MISSING'))throw new ObservationContractError('CUSTOM_FIELD_IDENTITY_MISSING');
      throw error;
    });
}

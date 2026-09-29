import type {Locator,Page} from "playwright";

export interface DisclosureDiscoveryPolicy {
  /** Provider adapters may add semantically exact candidates; every candidate still passes the core safety checks. */
  additionalCandidateSelector?:string;
  excludedAccessibleNames?:readonly RegExp[];
  stabilize?: (page:Page)=>Promise<void>;
}
export interface ProgressiveDiscoveryResult {inspected:number;opened:number;openedIds:string[]}
export interface RepeatableGroupCandidate {externalGroupId:string;selector:string;required:boolean}

const MAX_DISCLOSURES=16;
const GENERIC_CANDIDATES='button[aria-expanded],button[aria-controls],button[aria-haspopup][aria-controls],[role="button"][aria-expanded],[role="tab"][aria-controls],details>summary';
const DANGEROUS=/\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|continue|next|previous|back|external)\b/i;

/**
 * Opens only controls whose native/ARIA contract proves a local collapsed disclosure.
 * It never uses button text as positive authority and never clicks ambiguous candidates.
 */
export async function revealApplicationDisclosures(page:Page,form:Locator,
  policy:DisclosureDiscoveryPolicy={}):Promise<ProgressiveDiscoveryResult>{
  const seen=new Set<string>(),openedIds:string[]=[];let inspected=0;
  for(let pass=0;pass<MAX_DISCLOSURES;pass++){
    const selector=policy.additionalCandidateSelector?`${GENERIC_CANDIDATES},${policy.additionalCandidateSelector}`:GENERIC_CANDIDATES;
    const candidates=form.locator(selector);let opened=false;
    for(let i=0;i<await candidates.count();i++){
      const candidate=candidates.nth(i);const evidence=await classify(candidate,form,policy);
      if(evidence.identity)seen.add(evidence.identity);inspected++;
      if(!evidence.safe||!evidence.identity||openedIds.includes(evidence.identity))continue;
      await candidate.click();await policy.stabilize?.(page);
      await page.waitForTimeout(25);
      const expanded=await candidate.getAttribute("aria-expanded").catch(()=>null);
      const target=form.locator(`#${css(evidence.targetId!)}`),details=evidence.identity.startsWith("details:");
      const targetVisible=!details&&await target.isVisible().catch(()=>false);
      const detailsOpen=details&&await target.getAttribute("open").then(value=>value!==null).catch(()=>false);
      if(expanded!=="true"&&!targetVisible&&!detailsOpen)throw new Error("SAFE_DISCLOSURE_DID_NOT_EXPAND");
      openedIds.push(evidence.identity);opened=true;break;
    }
    if(!opened)return {inspected,opened:openedIds.length,openedIds};
  }
  throw new Error("SAFE_DISCLOSURE_LIMIT_EXCEEDED");
}

/**
 * Instantiates only provider-identified, structurally required repeatable groups.
 * Optional groups are observation-only; Core never creates an empty optional item.
 */
export async function revealRequiredRepeatableGroups(page:Page,form:Locator,candidates:readonly RepeatableGroupCandidate[],
  stabilize?:(page:Page)=>Promise<void>):Promise<ProgressiveDiscoveryResult>{
  const openedIds:string[]=[];let inspected=0;
  for(const candidate of candidates){
    inspected++;
    if(!candidate.required)continue;
    if(!candidate.externalGroupId.trim()||!candidate.selector.trim())throw new Error("REPEATABLE_GROUP_IDENTITY_MISSING");
    const control=form.locator(candidate.selector);if(await control.count()!==1)throw new Error("REPEATABLE_GROUP_CONTROL_AMBIGUOUS");
    const before=await editableIdentities(form);const safe=await control.evaluate(element=>{
      const type=element instanceof HTMLButtonElement?(element.getAttribute("type")??"submit").toLowerCase():null;
      const name=(element.getAttribute("aria-label")||element.textContent||"").trim();
      return element instanceof HTMLButtonElement&&type==="button"&&!!element.id&&!!name&&
        !/\b(submit|apply|save|delete|remove|cancel|upload|attach|continue|next|previous|back|external)\b/i.test(name);
    });
    if(!safe)throw new Error("REPEATABLE_GROUP_CONTROL_UNSAFE");
    await control.click();await stabilize?.(page);await page.waitForTimeout(25);
    const after=await editableIdentities(form),inserted=after.filter(id=>!before.includes(id));
    if(!inserted.length)throw new Error("REPEATABLE_GROUP_FIELDS_NOT_INSERTED");
    openedIds.push(candidate.externalGroupId);
  }
  return {inspected,opened:openedIds.length,openedIds};
}

async function classify(control:Locator,form:Locator,policy:DisclosureDiscoveryPolicy){
  return control.evaluate((element,args)=>{
    const {formElement,excluded}=args as {formElement:Element;excluded:string[]};
    if(element instanceof HTMLElement&&element.tagName==="SUMMARY"){
      const details=element.parentElement;if(!(details instanceof HTMLDetailsElement)||details.open)return {identity:"",targetId:"",safe:false};
      const identity=details.id&&element.id?`details:${details.id}->summary:${element.id}`:"";
      const name=(element.getAttribute("aria-label")||element.textContent||"").trim();
      return {identity,targetId:details.id,safe:!!identity&&!!name&&!excluded.some(source=>new RegExp(source,"i").test(name))};
    }
    const id=element.id,controls=element.getAttribute("aria-controls")?.trim()??"";
    const expanded=element.getAttribute("aria-expanded");
    const role=element.getAttribute("role");
    const type=element instanceof HTMLButtonElement?(element.getAttribute("type")??"submit").toLowerCase():null;
    const name=(element.getAttribute("aria-label")||element.textContent||"").trim();
    const target=controls&&!/\s/.test(controls)?document.getElementById(controls):null;
    const targetOwned=!!target&&(formElement.contains(target)||target.getAttribute("role")==="dialog")&&
      (!target.closest("form")||target.closest("form")===formElement);
    const popup=element.getAttribute("aria-haspopup");
    const interactive=(element instanceof HTMLButtonElement&&type==="button")||role==="button"||role==="tab";
    const identity=id&&controls?`${element.tagName.toLowerCase()}:${id}->${controls}`:"";
    const excludedName=excluded.some(source=>new RegExp(source,"i").test(name));
    const dangerous=/\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|continue|next|previous|back|external)\b/i.test(name);
    const targetIsVisible=!!target&&!!(target.getClientRects().length&&(target as HTMLElement).offsetParent!==null);
    const collapsed=expanded==="false"||(popup==="dialog"&&!!target&&!target.matches(":popover-open")&&!targetIsVisible);
    return {identity,targetId:controls,safe:!!identity&&interactive&&collapsed&&targetOwned&&!!name&&!dangerous&&!excludedName};
  },{formElement:await form.elementHandle(),excluded:[DANGEROUS.source,...(policy.excludedAccessibleNames??[]).map(x=>x.source)]});
}

function css(value:string){return value.replace(/\\/g,"\\\\").replace(/"/g,'\\"');}
async function editableIdentities(form:Locator){return form.locator('input:not([type="hidden"]):not([type="submit"]):not([type="button"]),textarea,select').evaluateAll(elements=>elements.map(element=>element.id||element.getAttribute("name")||"").filter(Boolean));}

import type {Locator,Page} from "playwright";

export interface DisclosureDiscoveryPolicy {
  /** Provider adapters may add semantically exact candidates; every candidate still passes the core safety checks. */
  additionalCandidateSelector?:string;
  excludedAccessibleNames?:readonly RegExp[];
  stabilize?: (page:Page)=>Promise<void>;
}
export interface ProgressiveDiscoveryResult {inspected:number;opened:number;openedIds:string[]}

const MAX_DISCLOSURES=16;
const GENERIC_CANDIDATES='button[aria-expanded],button[aria-controls],[role="button"][aria-expanded],[role="tab"][aria-controls]';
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
      const targetVisible=await form.locator(`#${css(evidence.targetId!)}`).isVisible().catch(()=>false);
      if(expanded!=="true"&&!targetVisible)throw new Error("SAFE_DISCLOSURE_DID_NOT_EXPAND");
      openedIds.push(evidence.identity);opened=true;break;
    }
    if(!opened)return {inspected,opened:openedIds.length,openedIds};
  }
  throw new Error("SAFE_DISCLOSURE_LIMIT_EXCEEDED");
}

async function classify(control:Locator,form:Locator,policy:DisclosureDiscoveryPolicy){
  return control.evaluate((element,args)=>{
    const {formElement,excluded}=args as {formElement:Element;excluded:string[]};
    const id=element.id,controls=element.getAttribute("aria-controls")?.trim()??"";
    const expanded=element.getAttribute("aria-expanded");
    const role=element.getAttribute("role");
    const type=element instanceof HTMLButtonElement?(element.getAttribute("type")??"submit").toLowerCase():null;
    const name=(element.getAttribute("aria-label")||element.textContent||"").trim();
    const target=controls&&!/\s/.test(controls)?document.getElementById(controls):null;
    const targetOwned=!!target&&(formElement.contains(target)||target.getAttribute("role")==="dialog")&&
      (!target.closest("form")||target.closest("form")===formElement);
    const interactive=(element instanceof HTMLButtonElement&&type==="button")||role==="button"||role==="tab";
    const identity=id&&controls?`${element.tagName.toLowerCase()}:${id}->${controls}`:"";
    const excludedName=excluded.some(source=>new RegExp(source,"i").test(name));
    const dangerous=/\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|continue|next|previous|back|external)\b/i.test(name);
    return {identity,targetId:controls,safe:!!identity&&interactive&&expanded==="false"&&targetOwned&&!!name&&!dangerous&&!excludedName};
  },{formElement:await form.elementHandle(),excluded:[DANGEROUS.source,...(policy.excludedAccessibleNames??[]).map(x=>x.source)]});
}

function css(value:string){return value.replace(/\\/g,"\\\\").replace(/"/g,'\\"');}

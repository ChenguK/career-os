import type { Page } from "playwright";
import type { AtsAdapter,AtsCapabilities,SingleFilePayload } from "./AtsAdapter.js";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";

/** Public hosted Greenhouse forms currently use deterministic native controls.
 * Final submission is intentionally absent until provider acceptance evidence is characterized. */
export class GreenhouseAdapter implements AtsAdapter {
  readonly provider="GREENHOUSE";
  // Hosted Greenhouse renders its application as a GET form. Match its known
  // container and applicant controls without admitting arbitrary GET/search forms.
  private readonly html=new GenericHtmlAdapter(
    'form:not([role="search"]):not([method="get" i]), form#application-form:not([role="search"]):has(input#first_name):has(input#last_name)');
  readonly capabilities:AtsCapabilities={observation:this,fieldPreparation:this,singleFileUpload:this};
  canHandle(url:URL){return url.protocol==="https:"&&!url.username&&!url.password
    &&(url.hostname==="boards.greenhouse.io"||url.hostname==="job-boards.greenhouse.io");}
  async openApplicationForm(page:Page){if(!this.canHandle(new URL(page.url())))throw new Error("Greenhouse page is outside the supported boundary");
    await this.html.openApplicationForm(page);}
  async inspectIdentity(page:Page){const url=new URL(page.url());if(!this.canHandle(url))throw new Error("Greenhouse adapter cannot inspect this URL");
    url.hash="";const segments=url.pathname.split("/").filter(Boolean);const jobId=segments.at(-1);
    if(!jobId||!/^[0-9]+$/.test(jobId))throw new Error("Greenhouse job identity is unavailable");
    return {normalizedFormUrl:url.toString(),externalRequisitionId:jobId,externalFormKey:`greenhouse:${jobId}`};}
  async collectObservation(page:Page,_progress?:unknown,options?:{captureJobContext:boolean}){const value=await this.html.collectObservation(page);const jobContext=options?.captureJobContext ? await this.readJobContext(page) : undefined;
    return {...value,jobContext,
    materialRequirements:value.materialRequirements.map(item=>({...item,materialType:
      item.externalFieldId==="name:resume"||item.externalFieldId==="id:resume"?"RESUME" as const:item.materialType}))};}
  async readJobContext(page:Page){
    if(!this.canHandle(new URL(page.url())))return undefined;
    return page.evaluate(()=>{
    // Read only the provider's posting container; never collect applicant form text.
    const descriptions=document.querySelectorAll('#content, .job__description');
    const titles=document.querySelectorAll('h1');
    if(descriptions.length!==1||titles.length!==1)return undefined;
    const description=descriptions[0]!;
    if(description.querySelector('form,input,textarea,select'))return undefined;
    const text=(description as HTMLElement).innerText.trim(),title=(titles[0] as HTMLElement).innerText.trim();
    if(text.length<100||text.length>200000||!title)return undefined;
    return {sourceUrl:location.href,postingUrl:location.href,title,text};
  });
  }
  prepareFields(page:Page,fields:Parameters<GenericHtmlAdapter["prepareFields"]>[1]){return this.html.prepareFields(page,fields);}
  inspectFileControl(page:Page,externalId:string){return this.html.inspectFileControl(page,externalId);}
  prepareSingleFile(page:Page,externalId:string,payload:SingleFilePayload){return this.html.prepareSingleFile(page,externalId,payload);}
}

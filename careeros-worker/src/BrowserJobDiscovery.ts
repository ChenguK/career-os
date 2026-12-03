import {lookup} from 'node:dns/promises';
import {createHash} from 'node:crypto';
import {request as httpsRequest} from 'node:https';
import {isIP} from 'node:net';
import {chromium,type Browser,type Page} from 'playwright';
import {observeBrowser} from './BrowserObservation.js';
import {readOnlyRequestAllowed} from './providerFormInspectionWorker.js';

export function publicJobUrl(value:string):URL {
 const u=new URL(value);if(u.protocol!=='https:'||u.username||u.password||u.port||u.hostname==='localhost'||u.hostname.endsWith('.localhost')||isIP(u.hostname.replaceAll('[','').replaceAll(']','')))throw new Error('UNSAFE_URL');u.hash='';return u;
}
export function publicJobAddress(address:string):boolean {
 if(isIP(address)!==4)return false; // IPv6-only destinations remain unavailable until the existing network guard supports them.
 const [a,b]=address.split('.').map(Number);return a!==0&&a!==10&&a!==127&&a<224&&!(a===169&&b===254)&&!(a===172&&b>=16&&b<=31)&&!(a===192&&(b===168||b===0))&&!(a===100&&b>=64&&b<=127)&&!(a===198&&(b===18||b===19||b===51))&&!(a===203&&b===0);
}
export interface IntakeDiagnostic {stage:string;category:string;code:string|null;httpStatus:number|null;urlIdentity:string}
export interface BrowserJob {diagnostic?:IntakeDiagnostic;state:string;sourceUrl:string;postingUrl:string|null;title:string|null;company:string|null;text:string|null;location:string|null;method:string;missing:string[]}
/** Visible/structured job facts only. No profile, cookies, saved answers or execution client. */
export async function readBrowserJob(page:Page,sourceUrl:string):Promise<BrowserJob>{
 const observation=await observeBrowser(page);
 const base={sourceUrl,postingUrl:page.url(),title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[]};
 if(observation.condition==='CLOSED')return {...base,state:'POSTING_UNAVAILABLE'};
 if(observation.condition==='INVALID_DESTINATION')return {...base,state:'MISSING_JOB_IDENTITY'};
 const assistance=['VERIFICATION','POSSIBLE_VERIFICATION','AUTHENTICATION'].includes(observation.condition)?observation.condition==='AUTHENTICATION'?'SIGN_IN_REQUIRED':'VERIFICATION_REQUIRED':null;
 const result=await page.evaluate(({sourceUrl})=>{
  const visible=(e:Element)=>e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden';
  const nodes:Record<string,unknown>[]=[];
  for(const e of document.querySelectorAll('script[type="application/ld+json"]')){try{const visit=(v:unknown)=>{if(Array.isArray(v)){v.forEach(visit);return;}if(v&&typeof v==='object'){const o=v as Record<string,unknown>;if(o['@type']==='JobPosting'||Array.isArray(o['@type'])&&o['@type'].includes('JobPosting'))nodes.push(o);if(o['@graph'])visit(o['@graph']);}};visit(JSON.parse(e.textContent??''));}catch{/* Invalid metadata cannot establish facts. */}}
  const str=(v:unknown)=>typeof v==='string'?v.trim():null;
  const metadata=nodes.length===1?nodes[0]:undefined;
  const headings=[...document.querySelectorAll('h1')].filter(visible);
  const title=headings.length===1?headings[0].textContent?.trim()??null:null;
  const employer=[...document.querySelectorAll('[itemprop="hiringOrganization"],[data-company-name]')].filter(visible);
  const org=metadata?.hiringOrganization as {name?:unknown}|undefined;
  const company=employer.length===1?employer[0].textContent?.trim()??null:str(org?.name);
  const descriptions=[...document.querySelectorAll('[itemprop="description"],#jobDescriptionText,.job-description,[data-job-description]')].filter(visible);
  // Metadata may select an exact visible passage; it cannot introduce hidden factual content.
  const plain=(html:string)=>{const element=document.createElement('div');element.innerHTML=html;return element.textContent?.replace(/\s+/g,' ').trim()??'';};
  const content=(document.querySelector('main')??document.body).innerText.replace(/\s+/g,' ').trim();
  const structured=str(metadata?.description);const candidate=structured?plain(structured):null;
  const text=descriptions.length===1?(descriptions[0] as HTMLElement).innerText.trim():candidate&&content.includes(candidate)?candidate:null;
  const locations=[...document.querySelectorAll('[itemprop="jobLocation"],[data-job-location]')].filter(visible);
  const location=locations.length===1?locations[0].textContent?.trim()??null:null;
  const missing=[!title?'Job title':null,!company?'Employer':null,!text||text.length<100?'Job description':null].filter((v):v is string=>!!v);
  const search=!!document.querySelector('[itemtype*="SearchResultsPage"], [data-job-search-results]')||nodes.length>1||headings.length>1;
  return {state:search?'MISSING_JOB_IDENTITY':missing.length?'INFORMATION_INCOMPLETE':'DISCOVERED',sourceUrl,postingUrl:locationHref(),title,company,text:text?.slice(0,200000)??null,location,method:metadata?'BROWSER_STRUCTURED_VISIBLE':'BROWSER_VISIBLE',missing};
  function locationHref(){return window.location.href;}
 },{sourceUrl});
 return assistance?{...result,state:assistance}:result;
}
/** Socket lookup always uses the already validated address, including Node 22 all-address requests. */
export const pinnedJobLookup=(address:string):NonNullable<import('node:https').RequestOptions['lookup']>=>(_host,options,callback)=>{
 if(options.all)callback(null,[{address,family:4}]);else callback(null,address,4);
};
export function intakeFailure(error:unknown):{category:string;code:string|null}{
 const value=error as {code?:unknown;name?:string};const code=typeof value?.code==='string'&&/^[A-Z0-9_]{3,64}$/.test(value.code)?value.code:null;
 const category=code&&['ENOTFOUND','EAI_AGAIN'].includes(code)?'DNS_FAILURE':code&&/TLS|CERT|SSL|EPROTO|VERIFY_LEAF|SELF_SIGNED/.test(code)?'TLS_FAILURE':code==='ETIMEDOUT'||value?.name==='TimeoutError'?'NAVIGATION_TIMEOUT':code&&['ECONNREFUSED','ECONNRESET','ENETUNREACH','EHOSTUNREACH','EPIPE'].includes(code)?'CONNECTION_FAILURE':'NAVIGATION_FAILED';return {category,code};
}
export async function discoverBrowserJob(url:string,launch:()=>Promise<Browser>=()=>chromium.launch()):Promise<BrowserJob>{
 const initial=publicJobUrl(url);let browser:Browser|undefined,page:Page|undefined,restricted=false;
 const identity=createHash('sha256').update(initial.href).digest('hex');
 let failure:{category:string;code:string|null}|undefined;
 const diagnostic=(category:string,httpStatus:number|null=null):IntakeDiagnostic=>({stage:category==='DNS_FAILURE'?'DNS':category==='TLS_FAILURE'?'TLS':'NAVIGATION',category,code:failure?.code??null,httpStatus,urlIdentity:identity});
 const empty=(state:string):BrowserJob=>({state,sourceUrl:url,postingUrl:page&&page.url()!=='about:blank'?page.url():null,title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[],diagnostic:diagnostic(state)});
 try{browser=await launch();const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});await context.routeWebSocket('**/*',socket=>socket.close());let navigations=0;
  await context.route('**/*',async route=>{
   const r=route.request();const main=r.isNavigationRequest()&&r.frame()===r.frame().page().mainFrame();
   try{
    let destination:URL;try{destination=publicJobUrl(r.url());}catch{restricted=true;return route.abort();}
    if(!readOnlyRequestAllowed(r)||r.method()!=='GET'||['websocket','eventsource'].includes(r.resourceType()))return route.abort();
    if(main&&++navigations>5){restricted=true;return route.abort();}
    const addresses=await lookup(destination.hostname,{all:true,family:4});if(!addresses.length||addresses.some(a=>!publicJobAddress(a.address))){restricted=true;return route.abort();}
    const result=await new Promise<{status:number;headers:Record<string,string>;body:Buffer}>((resolve,reject)=>{
     const req=httpsRequest(destination,{method:'GET',headers:{Accept:'text/html,application/json,*/*;q=0.5'},lookup:pinnedJobLookup(addresses[0].address),timeout:10000},response=>{
      const chunks:Buffer[]=[];let size=0;response.on('data',(chunk:Buffer)=>{size+=chunk.length;if(size>4_000_000){response.destroy();reject(Object.assign(new Error('Response limit'),{code:'RESPONSE_TOO_LARGE'}));}else chunks.push(chunk);});response.on('error',reject);response.on('end',()=>{const headers:Record<string,string>={};for(const key of ['content-type','location'])if(typeof response.headers[key]==='string')headers[key]=response.headers[key]!;resolve({status:response.statusCode??502,headers,body:Buffer.concat(chunks)});});
     });req.on('timeout',()=>req.destroy(Object.assign(new Error('Navigation timeout'),{code:'ETIMEDOUT'})));req.on('error',reject);req.end();
    });await route.fulfill(result);
   }catch(error){if(main)failure=intakeFailure(error);await route.abort();}
  });
  page=await context.newPage();let response:import('playwright').Response|null=null;
  try{response=await page.goto(initial.href,{waitUntil:'domcontentloaded',timeout:20000});}catch(error){failure??=intakeFailure(error);}
  // A challenge document can be available even when navigation timed out or returned 403.
  const available=page.url()!=='about:blank'&&await page.evaluate(()=>!!document.body?.innerText.trim()).catch(()=>false);
  if(!available)return empty(restricted?'UNSAFE_DESTINATION':failure?.category??'NAVIGATION_FAILED');
  const observed=await readBrowserJob(page,url);const status=response?.status()??null;
  if(['VERIFICATION_REQUIRED','SIGN_IN_REQUIRED'].includes(observed.state))return {...observed,diagnostic:diagnostic(observed.state,status)};
  if(status===404||status===410)return {...observed,state:'POSTING_UNAVAILABLE',diagnostic:diagnostic('HTTP_ERROR',status)};
  if(status&&status>=400)return {...observed,state:'PAGE_INACCESSIBLE',diagnostic:diagnostic('HTTP_ERROR',status)};
  if(failure)return {...observed,state:failure.category,diagnostic:diagnostic(failure.category,status)};
  return {...observed,diagnostic:diagnostic(observed.state,status)};
 }catch(error){failure??=intakeFailure(error);return empty(!browser?'BROWSER_UNAVAILABLE':restricted?'UNSAFE_DESTINATION':failure.category);}
 finally{await browser?.close();}
}

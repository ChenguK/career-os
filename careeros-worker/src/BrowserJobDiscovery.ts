import {lookup} from 'node:dns/promises';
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
export interface BrowserJob {state:string;sourceUrl:string;postingUrl:string|null;title:string|null;company:string|null;text:string|null;location:string|null;method:string;missing:string[]}
/** Visible/structured job facts only. No profile, cookies, saved answers or execution client. */
export async function readBrowserJob(page:Page,sourceUrl:string):Promise<BrowserJob>{
 const observation=await observeBrowser(page);
 const base={sourceUrl,postingUrl:page.url(),title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[]};
 if(observation.condition==='CLOSED')return {...base,state:'POSTING_UNAVAILABLE'};
 if(observation.condition==='INVALID_DESTINATION')return {...base,state:'MISSING_JOB_IDENTITY'};
 if(['VERIFICATION','POSSIBLE_VERIFICATION','AUTHENTICATION'].includes(observation.condition))return {...base,state:observation.condition==='AUTHENTICATION'?'SIGN_IN_REQUIRED':'VERIFICATION_REQUIRED'};
 return page.evaluate(({sourceUrl})=>{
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
}
export async function discoverBrowserJob(url:string,launch:()=>Promise<Browser>=()=>chromium.launch()):Promise<BrowserJob>{
 const initial=publicJobUrl(url);let browser:Browser|undefined;let restricted=false;
 try{browser=await launch();const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});await context.routeWebSocket('**/*',socket=>socket.close());let navigations=0;
  await context.route('**/*',async route=>{
   const r=route.request();try{
    let destination:URL;try{destination=publicJobUrl(r.url());}catch{restricted=true;return route.abort();}if(!readOnlyRequestAllowed(r)||r.method()!=='GET'||['websocket','eventsource'].includes(r.resourceType()))return route.abort();
    if(r.isNavigationRequest()&&r.frame()===r.frame().page().mainFrame()&&++navigations>5)return route.abort();
    const addresses=await lookup(destination.hostname,{all:true,family:4});if(!addresses.length||addresses.some(a=>!publicJobAddress(a.address))){restricted=true;return route.abort();}
    // Pin the validated address at the actual socket lookup, including all redirected/subresource requests.
    const result=await new Promise<{status:number;headers:Record<string,string>;body:Buffer}>((resolve,reject)=>{
     const req=httpsRequest(destination,{method:'GET',headers:{Accept:'text/html,application/json,*/*;q=0.5'},lookup:(_host,_options,callback)=>callback(null,addresses[0].address,4),timeout:10000},response=>{
      const chunks:Buffer[]=[];let size=0;response.on('data',(chunk:Buffer)=>{size+=chunk.length;if(size>4_000_000){response.destroy();reject(new Error('RESPONSE_TOO_LARGE'));}else chunks.push(chunk);});response.on('error',reject);response.on('end',()=>{const headers:Record<string,string>={};for(const key of ['content-type','location'])if(typeof response.headers[key]==='string')headers[key]=response.headers[key]!;resolve({status:response.statusCode??502,headers,body:Buffer.concat(chunks)});});
     });req.on('timeout',()=>req.destroy(new Error('NAVIGATION_TIMEOUT')));req.on('error',reject);req.end();
    });await route.fulfill(result);
   }catch{await route.abort();}
  });
  const page=await context.newPage();const response=await page.goto(initial.href,{waitUntil:'domcontentloaded',timeout:20000});
  if(response?.status()===404||response?.status()===410)return {state:'POSTING_UNAVAILABLE',sourceUrl:url,postingUrl:page.url(),title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[]};
  if(response&&response.status()>=400)return {state:'PAGE_INACCESSIBLE',sourceUrl:url,postingUrl:page.url(),title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[]};
  return await readBrowserJob(page,url);
 }catch{return {state:!browser?'BROWSER_UNAVAILABLE':restricted?'UNSAFE_DESTINATION':'NAVIGATION_FAILED',sourceUrl:url,postingUrl:null,title:null,company:null,text:null,location:null,method:'BROWSER_VISIBLE',missing:[]};}
 finally{await browser?.close();}
}

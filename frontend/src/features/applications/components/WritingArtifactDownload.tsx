import {useEffect,useRef,useState} from "react";
import {downloadArtifact} from "../../../shared/api/artifactDownload";
import type {DownloadTrace} from "../../../shared/api/artifactDownload";

export default function WritingArtifactDownload({url,format,filename,mime}:{url:string;format:string;filename:string;mime:string}){
 const pending=useRef(false),mounted=useRef(true);const [state,setState]=useState<"idle"|"pending"|"requested"|"failed">("idle"),[detail,setDetail]=useState("");
 const [traces,setTraces]=useState<DownloadTrace[]>([]),[context,setContext]=useState<Record<string,unknown>|null>(null);
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
 async function download(trusted:boolean){if(pending.current)return;pending.current=true;setState("pending");setDetail("");setTraces([]);setContext({origin:location.origin,windowName:window.name,topLevel:window===window.top,openedByAnotherWindow:!!window.opener,userAgent:navigator.userAgent,clickTrusted:trusted,browserAcceptance:"Not observable by this webpage",filesystemDelivery:"Not observable by this webpage"});try{const name=await downloadArtifact(url,mime,filename,trace=>{if(mounted.current)setTraces(prior=>[...prior,trace]);});setState("requested");setDetail(`Download requested for ${name}. CareerOS cannot confirm that your browser accepted or saved the file.`);}catch(error){setState("failed");setDetail(error instanceof Error?error.message:"CareerOS couldn't download the document. Please retry.");}finally{pending.current=false;}}
 return <>
  <button disabled={state==="pending"} onClick={event=>void download(event.nativeEvent.isTrusted)}>{state==="pending"?`Preparing ${format} download…`:`Download ${format}`}</button>
  {state!=="idle"&&<p role={state==="failed"?"alert":"status"}>{state==="pending"?"Preparing download…":state==="failed"?`Download failed. ${detail}`:detail}</p>}
  {state!=="pending"&&<><p>Alternative download: open the stored-document link in your normal browser. It retrieves the same artifact without regenerating or selecting it.</p><a href={url} target="_blank" rel="noopener noreferrer">Open stored {format} directly</a><p>You can also copy this link and paste it into your normal browser's address bar.</p></>}
  {state!=="idle"&&<details><summary>Download diagnostics — {format}</summary><pre style={{whiteSpace:"pre-wrap",overflowWrap:"anywhere"}}>{JSON.stringify({context,events:traces},null,2)}</pre></details>}
 </>;
}

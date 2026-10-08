import {useRef,useState} from "react";
import {downloadArtifact} from "../../../shared/api/artifactDownload";

export default function WritingArtifactDownload({url,format,filename,mime}:{url:string;format:string;filename:string;mime:string}){
 const pending=useRef(false);const [state,setState]=useState<"idle"|"pending"|"started"|"failed">("idle"),[detail,setDetail]=useState("");
 async function download(){if(pending.current)return;pending.current=true;setState("pending");setDetail("");try{const name=await downloadArtifact(url,mime,filename);setState("started");setDetail(`Your download has started (${name}). Check your browser's downloads.`);}catch(error){setState("failed");setDetail(error instanceof Error?error.message:"CareerOS couldn't download the document. Please retry.");}finally{pending.current=false;}}
 return <><button disabled={state==="pending"} onClick={()=>void download()}>{state==="pending"?`Preparing ${format} download…`:`Download ${format}`}</button>{state!=="idle"&&<p role={state==="failed"?"alert":"status"}>{state==="pending"?"Preparing download…":state==="failed"?`Download failed. ${detail}`:detail}</p>}</>;
}

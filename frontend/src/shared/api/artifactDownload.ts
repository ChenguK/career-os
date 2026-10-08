import { apiDownload } from "./apiClient";

/** Read existing bytes only; never generate, approve, select or upload an artifact. */
export async function downloadArtifact(url:string, mime:string, fallbackFilename:string):Promise<string>{
  const controller=new AbortController(),timeout=window.setTimeout(()=>controller.abort(),30_000);
  let response;
  try{response=await apiDownload(url,{credentials:"same-origin",cache:"no-store",signal:controller.signal});}
  catch(error){
    if(error instanceof TypeError||(error instanceof DOMException&&error.name==="AbortError"))throw new Error("CareerOS couldn't download the document. Check your connection and try again.",{cause:error});
    throw error;
  }finally{window.clearTimeout(timeout);}
  if(response.blob.type.split(";")[0]!==mime||!response.blob.size)throw new Error("CareerOS received an unexpected response while retrieving this document.");
  const filename=Array.from(response.filename||fallbackFilename,char=>char==="/"||char==="\\"||char.charCodeAt(0)<32||char.charCodeAt(0)===127?"_":char).join("");
  const objectUrl=URL.createObjectURL(response.blob),link=document.createElement("a");
  link.href=objectUrl;link.download=filename;document.body.appendChild(link);
  try{link.click();}finally{link.remove();window.setTimeout(()=>URL.revokeObjectURL(objectUrl),30_000);}
  return filename;
}

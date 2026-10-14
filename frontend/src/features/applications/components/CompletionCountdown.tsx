import {useEffect,useRef,useState} from "react";
export default function CompletionCountdown({onClose}:{onClose:()=>void}){
 const [deadline]=useState(()=>Date.now()+3000),done=useRef(false),[remaining,setRemaining]=useState(3);
 function close(){if(done.current)return;done.current=true;onClose();}
 useEffect(()=>{const tick=()=>{const seconds=Math.max(0,Math.ceil((deadline-Date.now())/1000));setRemaining(seconds);if(seconds===0&&!done.current){done.current=true;onClose();}};const timer=window.setInterval(tick,200);window.addEventListener("focus",tick);document.addEventListener("visibilitychange",tick);return()=>{clearInterval(timer);window.removeEventListener("focus",tick);document.removeEventListener("visibilitychange",tick);};},[deadline,onClose]);
 return <section role="status"><h2>Preparation saved</h2><p>CareerOS is continuing preparation. Nothing was submitted.</p><p>This controller will close in {remaining} seconds.</p><button onClick={close}>Close now</button></section>;
}

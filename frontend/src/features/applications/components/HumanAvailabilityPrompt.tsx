import {useCallback,useEffect,useRef} from "react";
export default function HumanAvailabilityPrompt({onYes,onSaveForLater}:{onYes:()=>void;onSaveForLater:()=>void}){
  const decided=useRef(false);const choose=useCallback((action:()=>void)=>{if(!decided.current){decided.current=true;action();}},[]);
  useEffect(()=>{const timer=setTimeout(()=>choose(onSaveForLater),10000);return()=>clearTimeout(timer);},[choose,onSaveForLater]);
  return <section role="dialog" aria-labelledby="availability-heading"><h2 id="availability-heading">Are you available now?</h2><p>A human-only step is ready. This prompt closes after 10 seconds; accepting opens only this task and does not change the batch policy.</p><button onClick={()=>choose(onYes)}>Yes</button><button onClick={()=>choose(onSaveForLater)}>Save for Later</button></section>;
}

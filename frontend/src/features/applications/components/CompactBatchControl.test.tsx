import {fireEvent,render,screen} from "@testing-library/react";
import {expect,test,vi} from "vitest";
import CompactBatchControl from "./CompactBatchControl";
import type {ApplicationBatch} from "../api/applicationBatchesApi";
test("start transforms into compact exclusive counts and queue access, then permits a new batch",()=>{
 const props={batches:[],onSelect:vi.fn(),onAction:vi.fn(),onQueue:vi.fn(),onStart:vi.fn(),startDisabled:false,selected:2};const view=render(<CompactBatchControl {...props} batch={null}/>);expect(screen.getByRole("button",{name:"Review Needs You queue"})).toBeVisible();fireEvent.click(screen.getByRole("button",{name:"Start Application Batch (2)"}));expect(props.onStart).toHaveBeenCalledOnce();
 const batch={id:1,state:"RUNNING",progress:{total:4,completed:1,submitted:0,skipped:0,blocked:0,failed:1},items:[{state:"WAITING_FOR_HUMAN",nextBoundary:{actionableUserWork:true}},{state:"RUNNING",nextBoundary:{actionableUserWork:false}}]} as ApplicationBatch;
 view.rerender(<CompactBatchControl {...props} batch={batch}/>);expect(screen.getByRole("status")).toHaveTextContent("Submitted 0 · Needs You 1 · Remaining 1 · Technical issues 1");expect(screen.getByRole("button",{name:/Start Application Batch/})).toBeVisible();expect(screen.queryByRole("heading",{name:"Application Batch"})).toBeNull();fireEvent.click(screen.getByRole("button",{name:"Review Needs You queue"}));expect(props.onQueue).toHaveBeenCalledOnce();
 view.rerender(<CompactBatchControl {...props} batch={{...batch,state:"COMPLETED"}}/>);expect(screen.getByRole("status")).toHaveTextContent("finished with issues");expect(screen.getByRole("button",{name:/Start Application Batch/})).toBeVisible();
});
test("terminal failed and processed items are not also counted as Needs You",()=>{const batch={id:1,state:"FAILED",progress:{total:2,completed:1,submitted:0,skipped:0,blocked:0,failed:1},items:[{state:"FAILED",nextBoundary:{actionableUserWork:true}},{state:"COMPLETED",nextBoundary:{actionableUserWork:true}}]} as ApplicationBatch;render(<CompactBatchControl batch={batch} batches={[]} onSelect={vi.fn()} onAction={vi.fn()} onQueue={vi.fn()} onStart={vi.fn()} startDisabled selected={0}/>);expect(screen.getByRole("status")).toHaveTextContent("Submitted 0 · Needs You 0 · Remaining 0 · Technical issues 1");});
test("outcome summary distinguishes evidence-backed confirmation and safety blocks",()=>{
 const batch={id:2,state:"PAUSED",progress:{total:8,submitted:2,completed:0,skipped:0,blocked:2,failed:1},items:["CONFIRMED_AUTONOMOUS","CONFIRMED_WITH_ASSISTANCE","NEEDS_YOU","UNSUPPORTED_PROVIDER","ELIGIBILITY_BLOCKED","AUTHORIZATION_REQUIRED","TECHNICAL_FAILURE","SUBMISSION_UNCERTAIN"].map(outcomeCategory=>({outcomeCategory,state:"BLOCKED"}))} as ApplicationBatch;
 render(<CompactBatchControl batch={batch} batches={[]} onSelect={vi.fn()} onAction={vi.fn()} onQueue={vi.fn()} onStart={vi.fn()} startDisabled selected={0}/>);
 expect(screen.getByRole("list",{name:"Batch outcomes"})).toBeVisible();
 for(const label of ["Confirmed automatically","Confirmed after assistance","Awaiting your help","Provider not supported","Outside your requirements","Authorization needed","Technical failure","Submission unconfirmed"])expect(screen.getByText(`${label}: 1`)).toBeVisible();
});

test("tracker omits the explanatory paragraph and keeps consent information on authorization actions",()=>{
 const props={batches:[],onSelect:vi.fn(),onAction:vi.fn(),onQueue:vi.fn(),onStart:vi.fn(),startDisabled:false,selected:1};
 const view=render(<CompactBatchControl {...props} batch={null}/>);
 const start=screen.getByRole("button",{name:"Start Application Batch (1)"});
 expect(screen.getByLabelText("Batch control").querySelector("p")).toBeNull();
 expect(screen.queryByText(/CareerOS will complete and submit eligible applications/)).toBeNull();
 expect(start).toHaveAttribute("title","Batch consent lasts 24 hours; changed or uncertain actions require review.");
 expect(screen.getByRole("button",{name:"Review Needs You queue"}).nextElementSibling).toBe(start);
 const batch:ApplicationBatch={id:3,state:"PAUSED",humanAvailabilityMode:"ASK_EACH_TIME",pauseRequested:true,preview:{selected:1,eligible:1,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:0},progress:{total:1,queued:1,running:0,waitingForHuman:0,readyForSubmission:0,completed:0,submitted:0,skipped:0,blocked:0,failed:0,processed:0},items:[]};
 view.rerender(<CompactBatchControl {...props} batch={batch}/>);
 const resume=screen.getByRole("button",{name:"Resume"});
 expect(resume).toHaveAttribute("title","Batch consent lasts 24 hours; changed or uncertain actions require review.");
 fireEvent.click(resume);expect(props.onAction).toHaveBeenCalledWith("resume");
});

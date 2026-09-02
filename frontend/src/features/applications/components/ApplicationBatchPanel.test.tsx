import {render,screen,waitFor} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {describe,expect,it,vi} from "vitest";
import {setBatchHumanAvailability,type ApplicationBatch} from "../api/applicationBatchesApi";
import ApplicationBatchPanel from "./ApplicationBatchPanel";

vi.mock("../api/applicationBatchesApi",()=>({setBatchHumanAvailability:vi.fn()}));

const batch=(itemId:number,applicationId:number,reason:"REVIEW"|"QUESTION"):ApplicationBatch=>({
  id:1,state:"PAUSED",humanAvailabilityMode:"ASK_EACH_TIME",pauseRequested:false,
  preview:{selected:2,eligible:2,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:2},
  progress:{total:2,queued:0,running:0,waitingForHuman:1,readyForSubmission:0,completed:0,submitted:0,skipped:0,blocked:0,failed:0,processed:2},
  items:[{id:itemId,applicationId,queueOrder:1,state:"WAITING_FOR_HUMAN",compactReason:reason,resultCode:"HUMAN_REVIEW",safeReason:"Needs review"}],
});

describe("ApplicationBatchPanel",()=>{
  it("opens only the current task after Yes and asks again when the task changes",async()=>{
    vi.mocked(setBatchHumanAvailability).mockResolvedValue({});
    const open=vi.fn();
    const labels=new Map([[410,{company:"Luminary",role:"Software Engineer"}],[8,{company:"SimpleClosure",role:"Engineer"}]]);
    const view=render(<ApplicationBatchPanel batch={batch(1,410,"REVIEW")} applicationLabels={labels} onAction={vi.fn()} onOpenHumanReview={open}/>);
    expect(screen.getByText(/Luminary — Software Engineer/)).toBeVisible();
    await userEvent.click(screen.getByRole("button",{name:"Yes"}));
    await waitFor(()=>expect(open).toHaveBeenCalledWith(410,1));
    view.rerender(<ApplicationBatchPanel batch={batch(2,8,"QUESTION")} applicationLabels={labels} onAction={vi.fn()} onOpenHumanReview={open}/>);
    expect(await screen.findByRole("heading",{name:/available to answer a question/i})).toBeVisible();
    expect(screen.getByText(/SimpleClosure — Engineer/)).toBeVisible();
  });
});

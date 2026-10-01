import {render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {expect,it,vi} from "vitest";
import type {ApplicationBatch} from "../api/applicationBatchesApi";
import ApplicationBatchPanel from "./ApplicationBatchPanel";
it("keeps the batch compact and opens the separate Needs You controller",async()=>{
 const batch={id:1,state:"PAUSED",humanAvailabilityMode:"ASK_EACH_TIME",progress:{processed:1,total:1,waitingForHuman:1,queued:0,running:0},items:[{id:2,applicationId:8,state:"WAITING_FOR_HUMAN",compactReason:"REVIEW",resultCode:"COVER_LETTER_WRITING_REVIEW_REQUIRED"}]} as ApplicationBatch;
 const open=vi.fn();render(<ApplicationBatchPanel batch={batch} onAction={vi.fn()} onOpenHumanReview={open}/>);
 expect(screen.getByText(/WRITING \/ COVER LETTER/)).toBeInTheDocument();expect(screen.queryByRole("button",{name:"Yes"})).not.toBeInTheDocument();
 await userEvent.click(screen.getByRole("button",{name:"Open Needs You"}));expect(open).toHaveBeenCalledWith(8,1);
});

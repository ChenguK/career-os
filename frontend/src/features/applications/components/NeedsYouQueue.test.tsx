import {act,fireEvent,render,screen} from "@testing-library/react";
import {expect,test,vi} from "vitest";
import NeedsYouQueue from "./NeedsYouQueue";
import {getNeedsYouQueue} from "../api/applicationsApi";
import type {ApplicationTrackerRow} from "../types/applicationTracker";
vi.mock("../api/applicationsApi",()=>({getNeedsYouQueue:vi.fn()}));
const first={applicationId:1,companyName:"First",positionTitle:"Engineer",nextBoundary:{compactStatus:"Needs You: Questions",actionableUserWork:true}} as ApplicationTrackerRow;
const second={...first,applicationId:2,companyName:"Second"};
test("queue advances only after authoritative resolution, not popup closing",async()=>{
 vi.mocked(getNeedsYouQueue).mockResolvedValue([first,second]);const review=vi.fn(),close=vi.fn();render(<NeedsYouQueue onReview={review} onClose={close}/>);
 fireEvent.click(await screen.findByRole("button",{name:"Review required action"}));expect(review).toHaveBeenCalledWith(1,undefined,undefined);
 await act(async()=>fireEvent(window,new Event("focus")));expect(screen.getByRole("heading",{name:"First — Engineer"})).toBeVisible();
 vi.mocked(getNeedsYouQueue).mockResolvedValue([second]);await act(async()=>fireEvent(window,new Event("focus")));expect(await screen.findByRole("heading",{name:"Second — Engineer"})).toBeVisible();
 vi.mocked(getNeedsYouQueue).mockResolvedValue([]);await act(async()=>fireEvent(window,new Event("focus")));expect(screen.getByRole("status")).toHaveTextContent("does not mean applications were submitted");fireEvent.click(screen.getByRole("button",{name:"Return to tracker"}));expect(close).toHaveBeenCalledOnce();
});

test("missing link work exposes its specific repair action and focuses the queue",async()=>{vi.mocked(getNeedsYouQueue).mockResolvedValue([{...first,jobOpportunityId:11,applicationUrl:"https://fixture.example/job",nextBoundary:{...first.nextBoundary!,kind:"APPLICATION_LINK"}}]);const review=vi.fn();render(<NeedsYouQueue onReview={review} onClose={vi.fn()}/>);fireEvent.click(await screen.findByRole("button",{name:"Fix Application Link"}));expect(review).toHaveBeenCalledWith(1,"APPLICATION_LINK",11);expect(screen.getByRole("heading",{name:"Needs You queue"})).toHaveFocus();expect(screen.getByRole("link",{name:"Open Job Listing"})).toHaveAttribute("href","https://fixture.example/job");});

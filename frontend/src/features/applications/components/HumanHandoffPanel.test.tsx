import {render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {describe,expect,it,vi} from "vitest";
import HumanHandoffPanel from "./HumanHandoffPanel";

describe("HumanHandoffPanel",()=>{it("explains the bounded handoff without implying submission",async()=>{const onContinue=vi.fn(),onCancel=vi.fn();
  render(<HumanHandoffPanel request={{explanation:"Review the prepared application.",checklist:["Review required fields.","Return to CareerOS and choose Continue."],orientationPeriodMs:30000,overallTimeoutMs:900000,browserActive:true,finalReview:true}} onContinue={onContinue} onCancel={onCancel}/>);
  expect(screen.getByRole("heading",{name:"Action needed in the open application"})).toBeInTheDocument();expect(screen.getByText(/Nothing has been submitted/)).toBeInTheDocument();
  expect(screen.getByText(/Protected orientation period/)).toBeInTheDocument();expect(screen.getByText(/Provider browser: Active/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole("button",{name:"Continue"}));expect(onContinue).toHaveBeenCalledOnce();expect(onCancel).not.toHaveBeenCalled();});});

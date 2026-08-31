import {render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {describe,expect,it,vi} from "vitest";
import HumanHandoffPanel from "./HumanHandoffPanel";

describe("HumanHandoffPanel",()=>{it("explains the untimed handoff without implying submission",async()=>{const onContinue=vi.fn(),onCancel=vi.fn();
  render(<HumanHandoffPanel request={{explanation:"Review the prepared application.",checklist:["Review required fields.","Return to CareerOS and choose Continue."],completionTimer:null,browserActive:true,finalReview:true}} onContinue={onContinue} onSaveForLater={onCancel}/>);
  expect(screen.getByRole("heading",{name:"Action needed in the open application"})).toBeInTheDocument();expect(screen.getByText(/Nothing has been submitted/)).toBeInTheDocument();
  expect(screen.getByText(/accepted task is untimed/i)).toBeInTheDocument();expect(screen.getByText(/Provider browser: Active/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole("button",{name:/Hand Back/}));expect(onContinue).toHaveBeenCalledOnce();expect(onCancel).not.toHaveBeenCalled();});});

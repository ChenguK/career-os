import {render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {expect,test,vi} from "vitest";
import ApplicationConstraint from "./ApplicationConstraint";
import {apiRequest} from "../../../shared/api/apiClient";
vi.mock("../../../shared/api/apiClient",()=>({apiRequest:vi.fn()}));
test("conflict offers direct skip and application-only override without automatic action",async()=>{
 vi.mocked(apiRequest).mockReset();vi.mocked(apiRequest).mockResolvedValue({blocked:true,message:"This role requires five office days."});
 const ready=vi.fn();render(<ApplicationConstraint applicationId={7} onSkip={ready}/>);
 expect(await screen.findByRole("button",{name:"Skip This Application"})).toBeVisible();
 expect(screen.getByRole("button",{name:"Make an Exception for This Job"})).toBeVisible();
 expect(apiRequest).toHaveBeenCalledTimes(1);expect(ready).not.toHaveBeenCalled();
 vi.mocked(apiRequest).mockResolvedValue({blocked:false,message:null});
 await userEvent.click(screen.getByRole("button",{name:"Make an Exception for This Job"}));
 expect(apiRequest).toHaveBeenLastCalledWith("/api/applications/7/preparation/constraint",expect.objectContaining({method:"POST",body:JSON.stringify({decision:"OVERRIDE_THIS_APPLICATION"})}));expect(ready).not.toHaveBeenCalled();
});
test("skip saves the explicit choice and returns to the existing workflow",async()=>{
 vi.mocked(apiRequest).mockReset();vi.mocked(apiRequest).mockResolvedValueOnce({blocked:true,message:"Office attendance conflicts with remote-only."}).mockResolvedValueOnce({blocked:false,message:null});const ready=vi.fn();render(<ApplicationConstraint applicationId={7} onSkip={ready}/>);
 await userEvent.click(await screen.findByRole("button",{name:"Skip This Application"}));expect(ready).toHaveBeenCalledOnce();expect(apiRequest).toHaveBeenLastCalledWith("/api/applications/7/preparation/constraint",expect.objectContaining({body:JSON.stringify({decision:"SKIP"})}));
});

test("requirements are directly reviewable and an exception carries the current evidence version",async()=>{vi.mocked(apiRequest).mockReset();const value={blocked:true,message:"Five office days conflict with remote work.",version:"current-requirements",requirements:["In-office availability: 5 days/week in our New York or San Francisco office."]};vi.mocked(apiRequest).mockResolvedValue(value);render(<ApplicationConstraint applicationId={7} onSkip={vi.fn()}/>);await userEvent.click(await screen.findByRole("button",{name:"Review Job Requirements"}));expect(await screen.findByRole("region",{name:"Verified job requirements"})).toHaveTextContent(value.requirements[0]);await userEvent.click(screen.getByRole("button",{name:"Make an Exception for This Job"}));expect(apiRequest).toHaveBeenLastCalledWith("/api/applications/7/preparation/constraint",expect.objectContaining({body:JSON.stringify({decision:"OVERRIDE_THIS_APPLICATION",expectedVersion:"current-requirements"})}));});

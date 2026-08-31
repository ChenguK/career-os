import {act,render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {afterEach,describe,expect,it,vi} from "vitest";
import HumanAvailabilityPrompt from "./HumanAvailabilityPrompt";
describe("HumanAvailabilityPrompt",()=>{afterEach(()=>vi.useRealTimers());
 it("accepts only the current task",async()=>{const yes=vi.fn(),later=vi.fn();render(<HumanAvailabilityPrompt onYes={yes} onSaveForLater={later}/>);await userEvent.click(screen.getByRole("button",{name:"Yes"}));expect(yes).toHaveBeenCalledOnce();expect(later).not.toHaveBeenCalled();});
 it("defers after ten seconds without opening a browser",()=>{vi.useFakeTimers();const later=vi.fn();render(<HumanAvailabilityPrompt onYes={vi.fn()} onSaveForLater={later}/>);act(()=>vi.advanceTimersByTime(9999));expect(later).not.toHaveBeenCalled();act(()=>vi.advanceTimersByTime(1));expect(later).toHaveBeenCalledOnce();});
});

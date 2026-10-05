import {render,screen} from "@testing-library/react";
import {expect,it,vi} from "vitest";
import {apiRequest} from "../../../shared/api/apiClient";
import WritingProviderDisclosure from "./WritingProviderDisclosure";
vi.mock("../../../shared/api/apiClient",()=>({apiRequest:vi.fn()}));
it("discloses provider/model without requesting inference",async()=>{vi.mocked(apiRequest).mockResolvedValue({provider:"GROQ",model:"configured-model",available:true,disclosure:"Selected evidence is sent externally"});render(<WritingProviderDisclosure applicationId={7}/>);expect(await screen.findByText(/Assisted writing: GROQ/)).toHaveTextContent("configured-model");expect(screen.getByText(/does not authorize provider upload/)).toBeInTheDocument();expect(apiRequest).toHaveBeenCalledTimes(1);expect(apiRequest).toHaveBeenCalledWith("/api/applications/7/writing-intelligence/status");});

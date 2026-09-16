import {expect,it} from "vitest";
import {unresolvedHandbackMessage} from "./humanReviewMessages";
it("describes unresolved provider revalidation, not unsupported saving claims",()=>{for(const reason of [null,"PROVIDER_STATE","CHALLENGE","REQUIRED_FIELD","PENDING_PROVIDER_STATE"]){expect(unresolvedHandbackMessage(reason)).not.toMatch(/saving|saved/i);}expect(unresolvedHandbackMessage("CHALLENGE")).toContain("human verification");expect(unresolvedHandbackMessage("REQUIRED_FIELD")).toContain("required application field");expect(unresolvedHandbackMessage()).toContain("provider is not ready");});

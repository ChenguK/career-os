import {expect,test} from "vitest";
import {hasSubstantiveBody} from "./writingReadiness";
test("scaffolds and placeholders are not completed letters",()=>{for(const text of ["", "October 26, 2026\nDear Hiring Manager,\n\nBest,\nApplicant", "Dear Hiring Manager,\n[Your body here]\nSincerely,\nApplicant"])expect(hasSubstantiveBody(text)).toBe(false);});
test("concise substantive prose has no arbitrary minimum length",()=>{expect(hasSubstantiveBody("Dear Hiring Manager,\nI built the verified application in my résumé.\nBest,\nApplicant")).toBe(true);});

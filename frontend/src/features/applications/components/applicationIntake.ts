import { emptyJobInput } from "../../jobs/types/jobFormDefaults";
import type { JobOpportunityInput } from "../../jobs/types/job";
import type { UrlIntakeResult } from "./AddJobByUrl";

export interface IntakeDraft {
  company: string;
  input: JobOpportunityInput;
  salary: string;
  salaryAnswered: boolean;
  arrangementAnswered: boolean;
}
export function salaryFields(
  text: string,
): Pick<JobOpportunityInput, "salaryMin" | "salaryMax" | "salaryCurrency" | "salaryNotes"> {
  const scoped = text.replace(/^.*?(?=(?:USD|CAD|EUR|GBP|\$|€|£)\s*\d)/i, "");
  const match = scoped.match(
    /(\d[\d,]*(?:\.\d+)?\s*[kK]?)(?:\s*(?:[-–—]|to)\s*(?:(?:USD|CAD|EUR|GBP|\$|€|£)\s*)?(\d[\d,]*(?:\.\d+)?\s*[kK]?))?/i,
  );
  const hasCurrency = /(?:USD|CAD|EUR|GBP|\$|€|£)/i.test(text);
  const numbers =
    hasCurrency && match
      ? [match[1], match[2] ?? match[1]].map(
          (v) => Number(v.replace(/[,\sKk]/g, "")) * (/[kK]/.test(v) ? 1000 : 1),
        )
      : [];
  return {
    salaryMin: numbers[0] ?? null,
    salaryMax: numbers[1] ?? numbers[0] ?? null,
    salaryCurrency: /\bCAD\b/i.test(text)
      ? "CAD"
      : /\bEUR\b|€/i.test(text)
        ? "EUR"
        : /\bGBP\b|£/i.test(text)
          ? "GBP"
          : "USD",
    salaryNotes: text.trim(),
  };
}
/** Conservative local extraction; the copied text remains the canonical source, not verified employer evidence. */
export function extractApplication(text: string, url: string): IntakeDraft {
  const lines = text
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter(Boolean);
  const field = (names: string) =>
    lines
      .map((s) => new RegExp(`^(?:${names})\\s*[:：]\\s*(.+)$`, "i").exec(s)?.[1])
      .find(Boolean) ?? "";
  const role =
    /\b(engineer|developer|writer|designer|manager|analyst|specialist|architect|consultant|coordinator|director)\b/i;
  const title =
    field("job title|position(?: title)?|role") ||
    lines
      .slice(0, 4)
      .find(
        (s) =>
          s.length <= 200 &&
          role.test(s) &&
          !/[.!?]$/.test(s) &&
          !/^(we|you|our|the|looking|about|responsibilities|qualifications|requirements|benefits|company|employer)\b/i.test(
            s,
          ),
      ) ||
    "";
  const company =
    field("company|employer") ||
    (lines[1] === title &&
    lines[0]?.length <= 100 &&
    !role.test(lines[0]) &&
    !/indeed|linkedin|ziprecruiter|job search|careers/i.test(lines[0])
      ? lines[0]
      : "");
  const location = field("location|job location");
  const arrangement =
    field("work arrangement|workplace(?: type)?|remote type") ||
    lines.slice(0, 6).find((s) => /^(remote|hybrid|on[ -]?site)(?:\s*[-–—(,].*)?$/i.test(s)) ||
    "";
  const remoteType = /hybrid/i.test(arrangement)
    ? "HYBRID"
    : /on[ -]?site/i.test(arrangement)
      ? "ONSITE"
      : /remote/i.test(arrangement)
        ? "REMOTE"
        : "UNKNOWN";
  const ranges = [
    ...text.matchAll(
      /(?:USD|CAD|EUR|GBP|\$|€|£)\s*\d[\d,.]*\s*[kK]?\s*(?:[-–—]|to)\s*(?:(?:USD|CAD|EUR|GBP|\$|€|£)\s*)?\d[\d,.]*\s*[kK]?(?:\s*(?:\/|per|a)?\s*(?:annually|annual|yearly|years?|hourly|hours?|months?|monthly|weeks?|weekly))?/gi,
    ),
  ];
  const salary =
    field("salary|compensation|pay(?: range)?|salary range") ||
    ranges.find((match) => {
      const index = match.index ?? 0;
      const context = text.slice(Math.max(0, index - 100), index);
      const lineStart = text.lastIndexOf("\n", index - 1) + 1;
      const nextLine = text.indexOf("\n", index + match[0].length);
      return (
        /salary|compensation|pay\s+(?:range|rate)|W2\s+Employment|base\s+pay|hourly\s+pay/i.test(
          context,
        ) ||
        (text.slice(lineStart, index).trim() === "" &&
          text.slice(index + match[0].length, nextLine < 0 ? text.length : nextLine).trim() === "")
      );
    })?.[0] ||
    "";
  return {
    company,
    input: {
      ...emptyJobInput,
      positionTitle: title,
      location,
      remoteType,
      employmentType:
        field("employment type|job type") ||
        lines
          .slice(0, 6)
          .find((v) => /^(full[ -]time|part[ -]time|contract|internship)$/i.test(v)) ||
        "",
      ...salaryFields(salary),
      applicationUrl: /^https?:\/\/\S+$/i.test(
        field("application url|apply url|apply here|apply at|apply"),
      )
        ? field("application url|apply url|apply here|apply at|apply")
        : url.trim(),
      notes: url.trim() ? `Original posting URL: ${url.trim()}` : "",
      jobDescription: text,
      source: "Applicant-pasted posting",
    },
    salary,
    salaryAnswered: !!salary,
    arrangementAnswered: remoteType !== "UNKNOWN",
  };
}
export function observedDraft(result: UrlIntakeResult, source: string): IntakeDraft {
  const p = result.preview ?? {};
  const draft = extractApplication(
    p.Description ?? "",
    p["Application URL"] || result.postingUrl || source,
  );
  draft.company = p.Employer || draft.company;
  draft.input.positionTitle = p["Job title"] || draft.input.positionTitle;
  draft.input.location = p.Location || draft.input.location;
  if (p["Work arrangement"] && p["Work arrangement"] !== "UNKNOWN") {
    draft.input.remoteType = p["Work arrangement"] as JobOpportunityInput["remoteType"];
    draft.arrangementAnswered = true;
  }
  draft.input.employmentType = p["Employment type"] || draft.input.employmentType;
  if (p.Salary) {
    draft.salary = p.Salary;
    draft.salaryAnswered = true;
    Object.assign(draft.input, salaryFields(p.Salary));
  }
  if ((p["Salary min"] || p["Salary max"]) && p.Currency) {
    draft.input.salaryMin = p["Salary min"] ? Number(p["Salary min"]) : null;
    draft.input.salaryMax = p["Salary max"] ? Number(p["Salary max"]) : null;
    draft.input.salaryCurrency = p.Currency;
    draft.input.salaryNotes = p["Salary notes"] ?? "";
  }
  draft.input.source = "Applicant-reviewed URL intake";
  return draft;
}
export function missingDetails(draft: IntakeDraft): string[] {
  return [
    !draft.company.trim() && "company",
    !draft.input.positionTitle.trim() && "title",
    !draft.input.jobDescription.trim() && "description",
    !draft.salaryAnswered && "salary",
    !draft.arrangementAnswered && "arrangement",
  ].filter((v): v is string => !!v);
}

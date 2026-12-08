import { emptyJobInput } from "../../jobs/types/jobFormDefaults";
import type { JobOpportunityInput } from "../../jobs/types/job";
import type { UrlIntakeResult } from "./AddJobByUrl";

export interface IntakeDraft {
  company: string;
  input: JobOpportunityInput;
  salary: string;
  salaryAnswered: boolean;
  arrangementAnswered: boolean;
  alternatives?: Partial<Record<"company" | "title" | "salary", string[]>>;
}
const unique = (values: string[]) => [...new Set(values.map((v) => v.trim()).filter(Boolean))];
const cleanLine = (s: string) => s.trim().replace(/^[•*–—-]\s+/, "");

/** XXX is the existing three-letter currency field's ISO no-currency value; never default a pasted $ to USD. */
export function salaryFields(
  text: string,
): Pick<JobOpportunityInput, "salaryMin" | "salaryMax" | "salaryCurrency" | "salaryNotes"> {
  const amount = "(\\d[\\d,]*(?:\\.\\d+)?\\s*[kK]?)";
  const mark = "(?:(?:USD|CAD|AUD|EUR|GBP|US\\$|C\\$|A\\$|[$€£])\\s*)?";
  const salaryStart =
    /salary|compensation|base pay|pay range|hiring range|W2 Employment|starting at|up to/i.exec(
      text,
    )?.index ?? 0;
  const salaryText = text.slice(salaryStart);
  const money = /(?:USD|CAD|AUD|EUR|GBP|US\$|C\$|A\$|[$€£])\s*\d/i.exec(salaryText);
  const numericText = money ? salaryText.slice(money.index) : salaryText;
  const prefix = money ? salaryText.slice(0, money.index) : salaryText.replace(/\d.*$/, "");
  const range = new RegExp(
    mark + amount + "\\s*(?:\\([^)]*\\)\\s*)?(?:[-–—]|to|and)\\s*" + mark + amount,
    "i",
  ).exec(numericText);
  const exact =
    /(?:USD|CAD|AUD|EUR|GBP|US\$|C\$|A\$|[$€£])\s*(\d[\d,]*(?:\.\d+)?\s*[kK]?)/i.exec(
      numericText,
    ) ??
    /(?:salary|compensation|pay|starting at|up to)\s*:?\s*(\d[\d,]*(?:\.\d+)?\s*[kK]?)/i.exec(
      numericText,
    ) ??
    /^\s*(\d[\d,]*(?:\.\d+)?\s*[kK]?)\s*$/.exec(numericText);
  const matchedAmount = range ?? exact;
  const suffix = matchedAmount
    ? numericText.slice(matchedAmount.index + matchedAmount[0].length)
    : "";
  const currencyText = matchedAmount
    ? matchedAmount[0] + (/^\s*(?:USD|CAD|AUD|GBP|EUR)\b/.exec(suffix)?.[0] ?? "")
    : "";
  const currency = /\bCAD\b|C\$/i.test(currencyText)
    ? "CAD"
    : /\bAUD\b|A\$/i.test(currencyText)
      ? "AUD"
      : /\bEUR\b|€/i.test(currencyText)
        ? "EUR"
        : /\bGBP\b|£/i.test(currencyText)
          ? "GBP"
          : /\bUSD\b|US\$/i.test(currencyText)
            ? "USD"
            : "XXX";
  const parse = (value: string, sharedThousands = false) =>
    Number(value.replace(/[,\sKk]/g, "")) * (/[kK]/.test(value) || sharedThousands ? 1000 : 1);
  let minimum: number | null = null,
    maximum: number | null = null;
  if (range) {
    minimum = parse(
      range[1],
      !/[kK]/.test(range[1]) && /[kK]/.test(range[2]) && Number(range[1].replace(/,/g, "")) < 1000,
    );
    maximum = parse(range[2]);
  } else if (exact) {
    const value = parse(exact[1]);
    if (/up to|maximum|at most|not (?:to )?exceed/i.test(prefix)) {
      maximum = value;
    } else if (/starting (?:at|from)|from|minimum|at least/i.test(prefix)) {
      minimum = value;
    } else {
      minimum = value;
      maximum = value;
    }
  }
  return {
    salaryMin: minimum,
    salaryMax: maximum,
    salaryCurrency: currency,
    salaryNotes: text.trim(),
  };
}

function compensation(lines: string[]): string[] {
  const values: string[] = [];
  let salaryHeading = false;
  for (const line of lines) {
    const heading =
      /^(?:base )?(?:salary|compensation|pay)(?: range| and benefits|, location & benefits)?\s*:?$/i.test(
        line,
      );
    for (const part of line.split(/(?<=[.!?])\s+(?=[A-Z])/)) {
      const hasAmount =
        /(?:[$€£]|\b(?:USD|CAD|AUD|GBP|EUR)\b)\s*\d/i.test(part) ||
        /^(?:salary|compensation|pay)(?:\s+range)?\s*:\s*(?:starting at |up to )?\d/i.test(part);
      const tagged =
        /salary|compensation|hiring range|base pay|pay (?:range|rate)|W2 Employment|starting at|up to/i.test(
          part,
        );
      const qualitative =
        /(?:salary|compensation|pay).*?(?:competitive|not (?:listed|disclosed|published|specified)|depends on experience|depending on experience)/i.test(
          part,
        ) && !hasAmount;
      const standalone =
        /^(?:[$€£]|USD|CAD|AUD|GBP|EUR)\s*\d[\d,.kK\s$€£–—/-]*(?:(?:per|a)\s+)?(?:year|hour|month|week|annually|hourly|monthly|weekly)?s?$/i.test(
          part,
        );
      if ((hasAmount && (tagged || salaryHeading || standalone)) || qualitative) {
        // Benefits and bonuses are not base compensation, even under a compensation heading.
        if (
          /bonus|stipend|budget|reimbursement|student loan/i.test(part) &&
          !/salary|base pay|W2 Employment/i.test(part)
        ) {
          continue;
        }
        if (/^(?:sign[ -]on |annual |performance )?bonus\s*:/i.test(part)) {
          continue;
        }
        values.push(part);
      }
    }
    salaryHeading = heading;
  }
  const groups = new Map<string, string>();
  for (const value of values) {
    const f = salaryFields(value);
    const key =
      f.salaryMin === null && f.salaryMax === null
        ? value.toLowerCase()
        : JSON.stringify([
            f.salaryMin,
            f.salaryMax,
            f.salaryCurrency,
            /hour|month|week|year|annual/i.exec(value)?.[0]?.toLowerCase() ?? "",
          ]);
    if (!groups.has(key)) {
      groups.set(key, value);
    }
  }
  return [...groups.values()];
}

/** Restrict inference to role/workplace statements; references to remote skills or benefits are not arrangements. */
function workplace(
  lines: string[],
  title: string,
): { remoteType: JobOpportunityInput["remoteType"]; location: string; answered: boolean } {
  const explicit = lines
    .filter((line) =>
      /^(?:location(?: requirement)?|job location|work arrangement|workplace(?: type)?|remote type)\s*:/i.test(
        line,
      ),
    )
    .map((line) => line.replace(/^[^:]+:\s*/, ""));
  const statements = lines
    .flatMap((line) => line.split(/(?<=[.!?])\s+/))
    .filter(
      (line) =>
        /^(?:(?:fully |100% )?remote|hybrid[ ,]|on[ -]?site|work from home|in-office availability)/i.test(
          line,
        ) ||
        /(?:this|the|our) (?:job|role|position|company|employer).*(?:fully remote|remote employer|work from home|on[ -]?site)/i.test(
          line,
        ) ||
        /(?:is a |is an |is )(?:100% |fully )?remote (?:employer|role|position)/i.test(line) ||
        /(?:hybrid|on[ -]?site) (?:work |working )?(?:environment|arrangement|schedule)/i.test(
          line,
        ),
    );
  const titleArrangement = /(?:[-–—]\s*|\()(remote|hybrid|on[ -]?site)\)?$/i.exec(title)?.[1];
  const evidence = unique([...explicit, ...statements, titleArrangement ?? ""]).filter(
    (line) =>
      !/\b(?:may|might)\s+(?:be|work)\s+(?:fully )?remote|may offer remote|remote(?: work)?\s+(?:may|might)\s+be|remote.*(?:sometimes|occasionally available)/i.test(
        line,
      ),
  );
  const types = evidence
    .map((line): JobOpportunityInput["remoteType"] => {
      if (
        /remote-first.*(?:required|mandatory|\d+ days).*office|hybrid.*(?:days|office|work|schedule|arrangement)|hybrid$/i.test(
          line,
        )
      ) {
        return "HYBRID";
      }
      if (/on[ -]?site|in-office availability/i.test(line)) {
        return "ONSITE";
      }
      if (/remote|work from home/i.test(line)) {
        return "REMOTE";
      }
      return "UNKNOWN";
    })
    .filter((v) => v !== "UNKNOWN");
  const distinct = unique(types);
  const requiredOffice = lines.some((line) =>
    /required office attendance|(?:office attendance|in-office).*(?:required|mandatory|[1-5] days)|(?:required|mandatory).*office.*attendance/i.test(
      line,
    ),
  );
  const remoteType =
    distinct.includes("HYBRID") || (distinct.includes("REMOTE") && requiredOffice)
      ? "HYBRID"
      : distinct.length === 1
        ? (distinct[0] as JobOpportunityInput["remoteType"])
        : "UNKNOWN";
  const geographicRestriction = lines
    .flatMap((line) => line.split(/(?<=[.!?])\s+/))
    .find((line) =>
      /(?:must reside|must be a resident|residen(?:cy|t) requirement|remote.*(?:within|anywhere|\d+\s*(?:hr|hour).*overlap))/i.test(
        line,
      ),
    );
  const location =
    explicit.find((line) => !/^(remote|hybrid|on[ -]?site|work from home)$/i.test(line)) ??
    geographicRestriction ??
    evidence.find((line) =>
      /within|United States|USA|New Jersey|New York|anywhere|overlap|must reside|office|remote\s*[-–—]/i.test(
        line,
      ),
    ) ??
    "";
  return {
    remoteType,
    location: location.length <= 200 ? location : "",
    answered: remoteType !== "UNKNOWN",
  };
}

/** Conservative local extraction; copied text is applicant-provided, never certified employer evidence. */
export function extractApplication(text: string, url: string): IntakeDraft {
  const lines = text.split(/\r?\n/).map(cleanLine).filter(Boolean);
  const labelled = (names: string) =>
    unique(lines.map((s) => new RegExp(`^(?:${names})\\s*[:：]\\s*(.+)$`, "i").exec(s)?.[1] ?? ""));
  const role =
    /\b(engineer|developer|writer|designer|manager|analyst|specialist|architect|consultant|coordinator|director|assistant|administrator|researcher|fellow|facilitator|teacher|instructor|associate|scientist|technician|producer|registrar|staff)\b/i;
  const companyMark =
    /\b(inc\.?|llc|corp(?:oration)?|technologies|technology|university|foundation|labs?|enterprises|group|college|institute)\b/i;
  const header = lines
    .slice(0, 8)
    .filter(
      (s) =>
        s.length <= 200 &&
        !/[.!?]$/.test(s) &&
        !/[:：]/.test(s) &&
        !/^(?:apply|back to|save|share|search|full[ -]time|part[ -]time|contract|remote|fully remote|hybrid|on[ -]?site|work from|indeed|linkedin|ziprecruiter|about|responsibilities|qualifications|requirements|benefits|location|salary|company overview|\d)/i.test(
          s,
        ),
    );
  let companies = labelled("company|employer"),
    titles = labelled("job title|position(?: title)?|role");
  if (!titles.length) {
    const possible = header.filter(
      (s) =>
        role.test(s) &&
        !/\b(?:inc\.?|llc|corp(?:oration)?|technologies|university|foundation|labs?|enterprises|group|college|institute)$/i.test(
          s,
        ) &&
        !/^(?:we|you|our|the|looking)\b/i.test(s),
    );
    if (possible.length === 1) {
      titles = possible;
    } else if (companies.length === 1 && header[0] && header[0] !== companies[0]) {
      titles = [header[0]];
    } else if (header.length >= 2 && companyMark.test(header[0]) !== companyMark.test(header[1])) {
      titles = [companyMark.test(header[0]) ? header[1] : header[0]];
    } else if (possible.length > 1) {
      titles = possible;
    }
  }
  if (!companies.length && titles.length === 1) {
    const index = header.indexOf(titles[0]);
    const neighbor = index === 0 ? header[1] : index === 1 ? header[0] : undefined;
    if (
      neighbor &&
      !role.test(neighbor) &&
      !/^(?:United States|USA|worldwide|Europe|New Jersey)$/i.test(neighbor)
    ) {
      companies = [neighbor];
    }
  }
  const company = companies.length === 1 ? companies[0] : "",
    title = titles.length === 1 ? titles[0] : "";
  const arrangement = workplace(lines, title),
    salaryOptions = compensation(lines);
  const salary = salaryOptions.length === 1 ? salaryOptions[0] : "";
  return {
    company,
    input: {
      ...emptyJobInput,
      positionTitle: title,
      location: labelled("location|job location")[0] ?? arrangement.location,
      remoteType: arrangement.remoteType,
      employmentType:
        labelled("employment type|job type")[0] ??
        lines
          .slice(0, 8)
          .find((v) => /^(full[ -]time|part[ -]time|contract|internship)$/i.test(v)) ??
        "",
      ...salaryFields(salary),
      applicationUrl: /^https?:\/\/\S+$/i.test(
        labelled("application url|apply url|apply here|apply at|apply")[0] ?? "",
      )
        ? labelled("application url|apply url|apply here|apply at|apply")[0]
        : url.trim(),
      notes: url.trim() ? `Original posting URL: ${url.trim()}` : "",
      jobDescription: text,
      source: "Applicant-pasted posting",
    },
    salary,
    salaryAnswered: salaryOptions.length === 1,
    arrangementAnswered: arrangement.answered,
    alternatives: {
      company: companies.length > 1 ? companies : undefined,
      title: titles.length > 1 ? titles : undefined,
      salary: salaryOptions.length > 1 ? salaryOptions : undefined,
    },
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

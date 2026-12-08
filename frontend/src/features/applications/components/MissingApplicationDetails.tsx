import type { FormEventHandler } from "react";
import type { JobOpportunityInput } from "../../jobs/types/job";
import { salaryFields, type IntakeDraft } from "./applicationIntake";

/** Only unresolved questions; saving and canonical persistence remain with the drawer. */
export default function MissingApplicationDetails({
  draft,
  questions,
  busy,
  setDraft,
  onSubmit,
}: {
  draft: IntakeDraft;
  questions: string[];
  busy: boolean;
  setDraft: (value: IntakeDraft) => void;
  onSubmit: FormEventHandler<HTMLFormElement>;
}) {
  return (
    <section aria-labelledby="missing-application-details">
      <h3 id="missing-application-details">A few details are missing</h3>
      <form onSubmit={onSubmit}>
        {questions.includes("company") && (
          <label>
            Who is the employer?
            <input
              required
              maxLength={200}
              list="intake-employer-alternatives"
              value={draft.company}
              onChange={(e) => setDraft({ ...draft, company: e.target.value })}
            />
            <datalist id="intake-employer-alternatives">
              {draft.alternatives?.company?.map((value) => (
                <option key={value} value={value} />
              ))}
            </datalist>
          </label>
        )}
        {questions.includes("title") && (
          <label>
            What is the job title?
            <input
              required
              maxLength={200}
              list="intake-title-alternatives"
              value={draft.input.positionTitle}
              onChange={(e) =>
                setDraft({
                  ...draft,
                  input: { ...draft.input, positionTitle: e.target.value },
                })
              }
            />
            <datalist id="intake-title-alternatives">
              {draft.alternatives?.title?.map((value) => (
                <option key={value} value={value} />
              ))}
            </datalist>
          </label>
        )}
        {questions.includes("description") && (
          <label>
            What is the job description?
            <textarea
              required
              maxLength={200000}
              value={draft.input.jobDescription}
              onChange={(e) =>
                setDraft({
                  ...draft,
                  input: { ...draft.input, jobDescription: e.target.value },
                })
              }
            />
          </label>
        )}
        {questions.includes("salary") && (
          <fieldset>
            <legend>What salary is listed for this job?</legend>
            {draft.alternatives?.salary && (
              <label>
                Different compensation wording was found. Choose the applicable wording, or enter it
                below.
                <select
                  aria-label="Compensation wording found in this posting"
                  value={draft.alternatives.salary.includes(draft.salary) ? draft.salary : ""}
                  onChange={(e) =>
                    setDraft({
                      ...draft,
                      salary: e.target.value,
                      salaryAnswered: !!e.target.value,
                      input: { ...draft.input, ...salaryFields(e.target.value) },
                    })
                  }
                >
                  <option value="">Choose compensation wording</option>
                  {draft.alternatives.salary.map((value) => (
                    <option key={value} value={value}>
                      {value}
                    </option>
                  ))}
                </select>
              </label>
            )}
            <input
              aria-label="Listed salary"
              value={draft.salary}
              onChange={(e) =>
                setDraft({
                  ...draft,
                  salary: e.target.value,
                  salaryAnswered: !!e.target.value.trim(),
                  input: { ...draft.input, ...salaryFields(e.target.value) },
                })
              }
            />
            <label>
              <input
                type="checkbox"
                checked={draft.salaryAnswered && !draft.salary}
                onChange={(e) =>
                  setDraft({
                    ...draft,
                    salary: "",
                    salaryAnswered: e.target.checked,
                    input: { ...draft.input, ...salaryFields("") },
                  })
                }
              />
              Not listed
            </label>
          </fieldset>
        )}
        {questions.includes("arrangement") && (
          <label>
            What work arrangement does the posting specify?
            <select
              required
              value={draft.arrangementAnswered ? draft.input.remoteType : ""}
              onChange={(e) =>
                setDraft({
                  ...draft,
                  arrangementAnswered: !!e.target.value,
                  input: {
                    ...draft.input,
                    remoteType: e.target.value as JobOpportunityInput["remoteType"],
                  },
                })
              }
            >
              <option value="">Choose</option>
              <option value="REMOTE">Remote</option>
              <option value="HYBRID">Hybrid</option>
              <option value="ONSITE">On-site</option>
              <option value="UNKNOWN">Not specified</option>
            </select>
          </label>
        )}
        {questions.includes("url") && (
          <label>
            What is this opportunity's posting URL?
            <input
              required
              type="url"
              value={draft.input.applicationUrl}
              onChange={(e) =>
                setDraft({
                  ...draft,
                  input: { ...draft.input, applicationUrl: e.target.value },
                })
              }
            />
          </label>
        )}
        <button type="submit" disabled={busy}>
          Save to Tracker
        </button>
      </form>
    </section>
  );
}

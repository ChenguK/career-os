import { useState } from "react";
import LinkAction from "../../shared/LinkAction";
import { deleteApprovedAnswer, updateApprovedAnswer } from "../answers/api/approvedAnswersApi";
import {
  answerToInput,
  type ApprovedAnswer,
  type ApprovedAnswerInput,
} from "../answers/types/approvedAnswer";

function value(answer: ApprovedAnswer) {
  if (answer.resolvedTextValue !== null) {
    return answer.resolvedTextValue;
  }
  if (answer.textValue !== null) {
    return answer.textValue;
  }
  if (answer.resolvedBooleanValue !== null) {
    return answer.resolvedBooleanValue ? "Yes" : "No";
  }
  if (answer.booleanValue !== null) {
    return answer.booleanValue ? "Yes" : "No";
  }
  return String(answer.resolvedNumberValue ?? answer.numberValue ?? "");
}

const hasCurrentValue = (answer: ApprovedAnswer) => value(answer).trim().length > 0;

export default function ReusableAnswersTable({
  answers,
  onChange,
}: {
  answers: ApprovedAnswer[];
  onChange: (answers: ApprovedAnswer[]) => void;
}) {
  const [editing, setEditing] = useState<number | null>(null);
  const [draft, setDraft] = useState<ApprovedAnswerInput | null>(null);
  const [error, setError] = useState("");

  const begin = (answer: ApprovedAnswer) => {
    setEditing(answer.id);
    setDraft(answerToInput(answer));
  };
  const set = <K extends keyof ApprovedAnswerInput>(key: K, next: ApprovedAnswerInput[K]) =>
    setDraft((current) => (current ? { ...current, [key]: next } : current));

  async function save(answer: ApprovedAnswer) {
    if (!draft) {
      return;
    }
    try {
      const updated = await updateApprovedAnswer(answer.id, draft);
      onChange(answers.map((current) => (current.id === updated.id ? updated : current)));
      setEditing(null);
      setDraft(null);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Answer could not be saved.");
    }
  }

  async function remove(answer: ApprovedAnswer) {
    if (
      !window.confirm(
        "Remove this answer from future CareerOS use? Historical versions will remain auditable.",
      )
    ) {
      return;
    }
    try {
      await deleteApprovedAnswer(answer.id);
      onChange(answers.filter((current) => current.id !== answer.id));
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Answer could not be removed.");
    }
  }

  return (
    <section aria-labelledby="reusable-answers-heading">
      <h2 id="reusable-answers-heading">Reusable answers</h2>
      <p>
        Saving a user-authored reusable answer confirms it and authorizes its eligible future use.
      </p>
      {error && <p role="alert">{error}</p>}
      {!answers.length ? (
        <p>No reusable answers saved yet.</p>
      ) : (
        <div className="application-table-container">
          <table className="application-table reusable-answers-table">
            <thead>
              <tr>
                <th>Question</th>
                <th>Answer</th>
                <th>First Found On</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {answers.map((answer) => {
                const isEditing = editing === answer.id && draft !== null;
                return (
                  <tr key={answer.id}>
                    <th scope="row">{answer.representativeQuestion}</th>
                    <td>
                      {isEditing &&
                        answer.answerSource === "MANUAL" &&
                        answer.answerType === "TEXT" && (
                          <textarea
                            aria-label={`Answer for ${answer.representativeQuestion}`}
                            value={draft.textValue ?? ""}
                            onChange={(event) => set("textValue", event.target.value)}
                          />
                        )}
                      {isEditing &&
                        answer.answerSource === "MANUAL" &&
                        answer.answerType === "BOOLEAN" && (
                          <select
                            aria-label={`Answer for ${answer.representativeQuestion}`}
                            value={String(draft.booleanValue)}
                            onChange={(event) => set("booleanValue", event.target.value === "true")}
                          >
                            <option value="true">Yes</option>
                            <option value="false">No</option>
                          </select>
                        )}
                      {isEditing &&
                        answer.answerSource === "MANUAL" &&
                        answer.answerType === "NUMBER" && (
                          <input
                            aria-label={`Answer for ${answer.representativeQuestion}`}
                            type="number"
                            step="0.01"
                            value={draft.numberValue ?? ""}
                            onChange={(event) =>
                              set(
                                "numberValue",
                                event.target.value === "" ? null : Number(event.target.value),
                              )
                            }
                          />
                        )}
                      {isEditing && answer.answerSource === "APPLICANT_PROFILE" && (
                        <>
                          <p>{value(answer)}</p>
                          <small>This value is managed in Applicant Profile.</small>
                        </>
                      )}
                      {!isEditing && value(answer)}
                      {isEditing && (
                        <label className="reusable-answer-notes">
                          Notes
                          <textarea
                            value={draft.notes ?? ""}
                            onChange={(event) => set("notes", event.target.value || null)}
                          />
                        </label>
                      )}
                      {!isEditing && answer.notes && (
                        <details className="reusable-answer-notes">
                          <summary>Notes</summary>
                          <p>{answer.notes}</p>
                        </details>
                      )}
                    </td>
                    <td>{answer.firstFoundOn || "Unknown"}</td>
                    <td>
                      <div className="reusable-answer-actions">
                        {isEditing ? (
                          <>
                            <LinkAction onClick={() => void save(answer)}>Save</LinkAction>
                            <LinkAction
                              onClick={() => {
                                setEditing(null);
                                setDraft(null);
                              }}
                            >
                              Cancel
                            </LinkAction>
                          </>
                        ) : (
                          <LinkAction onClick={() => begin(answer)}>
                            {hasCurrentValue(answer) ? "Edit" : "Add Answer"}
                          </LinkAction>
                        )}
                        <LinkAction variant="destructive" onClick={() => void remove(answer)}>
                          Remove Answer
                        </LinkAction>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

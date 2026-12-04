import { useEffect, useState } from "react";
import {
  actOnNarrative,
  editNarrative,
  getGenerationAssessment,
  getNarratives,
  skipNarrative,
} from "../api/narrativesApi";
import type { GeneratedNarrative, GenerationAssessment } from "../types/narrative";

export default function NarrativeReviewPanel({ applicationId }: { applicationId: number }) {
  const [items, setItems] = useState<GeneratedNarrative[]>([]);
  const [assessment, setAssessment] = useState<GenerationAssessment | null>(null),
    [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    Promise.all([getNarratives(applicationId), getGenerationAssessment(applicationId)])
      .then(([values, next]) => {
        if (active) {
          setItems(values);
          setAssessment(next);
        }
      })
      .catch(
        (e) =>
          active && setError(e instanceof Error ? e.message : "Narratives could not be loaded."),
      );
    return () => {
      active = false;
    };
  }, [applicationId]);
  async function edit(value: GeneratedNarrative) {
    const text = window.prompt("Edit application response", value.text);
    if (text === null) {
      return;
    }
    setItems((current) =>
      current.map((item) => (item.id === value.id ? { ...item, ...value, text } : item)),
    );
    try {
      const saved = await editNarrative(applicationId, value.id, text);
      setItems((current) => current.map((item) => (item.id === saved.id ? saved : item)));
    } catch (e) {
      setError(e instanceof Error ? e.message : "Response could not be edited.");
    }
  }
  async function act(value: GeneratedNarrative, action: "approve" | "reject") {
    try {
      const saved = await actOnNarrative(applicationId, value.id, action);
      setItems((current) => current.map((item) => (item.id === saved.id ? saved : item)));
    } catch (e) {
      setError(e instanceof Error ? e.message : "Response could not be updated.");
    }
  }
  return (
    <section className="narrative-review" aria-labelledby="narrative-review-heading">
      <h2 id="narrative-review-heading">Application narratives</h2>
      {error && <p role="alert">{error}</p>}
      {assessment && !assessment.eligible && (
        <p role="status">
          Generation is safely blocked:{" "}
          {assessment.blockers.join(", ").toLowerCase().replaceAll("_", " ")}.
        </p>
      )}
      {!items.length && <p>No generated application narratives need review.</p>}
      {items.map((value) => (
        <article key={value.id}>
          <h3>{value.questionIntent.replaceAll("_", " ")}</h3>
          <p>
            {value.providerRequired
              ? "Required by employer"
              : value.policyRequired
                ? "Optional for employer • Required by your CareerOS policy"
                : "Optional for employer"}
          </p>
          <p>
            Status: {value.status} · Authorship: {value.answerProvenance.replaceAll("_", " ")} ·
            Writing policy: {value.employerWritingPolicy.replaceAll("_", " ")}
          </p>
          <p>Readiness: {value.responseReadiness.replaceAll("_", " ")}</p>
          <textarea
            aria-label={`Edit ${value.semanticCategory}`}
            value={value.text}
            readOnly
            rows={8}
          />
          <div className="narrative-review__actions">
            <button type="button" onClick={() => void edit(value)}>
              Review / Edit
            </button>
            <button type="button" onClick={() => void act(value, "approve")}>
              Approve
            </button>
            <button type="button" onClick={() => void act(value, "reject")}>
              Reject
            </button>
            {!value.providerRequired && value.policyRequired && (
              <button type="button" onClick={() => void skipNarrative(applicationId, value)}>
                Skip for this application
              </button>
            )}
          </div>
        </article>
      ))}
    </section>
  );
}

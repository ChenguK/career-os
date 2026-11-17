import { useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
import type { CareerMaterial } from "../types/careerMaterial";

type RoutingProfile = {
  primaryFamily: string;
  additionalFamilies: string[];
  specialties: string[];
  titles: string[];
};
type Review = {
  approved: RoutingProfile | null;
  suggested: { profile: RoutingProfile; evidence: string[] } | null;
  notice: string | null;
};
const groups = [
  ["additionalFamilies", "Additional job families"],
  ["specialties", "Specialties"],
  ["titles", "Representative job titles"],
] as const;

export default function ResumeRoutingEditor({ material }: { material: CareerMaterial }) {
  const [review, setReview] = useState<Review | null>(null);
  const [primary, setPrimary] = useState("");
  const [draft, setDraft] = useState({ additionalFamilies: "", specialties: "", titles: "" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const url = `/api/applicant-profile/materials/${material.id}/resume-routing`;

  function edit(profile: RoutingProfile) {
    setPrimary(profile.primaryFamily);
    setDraft({
      additionalFamilies: profile.additionalFamilies.join("\n"),
      specialties: profile.specialties.join("\n"),
      titles: profile.titles.join("\n"),
    });
    setSaved(false);
  }

  async function analyze() {
    setBusy(true);
    setError("");
    try {
      const result = await apiRequest<Review>(`${url}/analyze`, { method: "POST" });
      setReview(result);
      edit(result.approved ?? result.suggested?.profile ?? {
        primaryFamily: material.targetJobFamily ?? "", additionalFamilies: [], specialties: [], titles: [],
      });
    } catch (error) {
      setError(error instanceof Error ? error.message : "Résumé routing could not be loaded.");
    } finally {
      setBusy(false);
    }
  }

  async function save() {
    setBusy(true);
    setError("");
    const lines = (text: string) => text.split("\n").map(value => value.trim()).filter(Boolean);
    try {
      const profile = await apiRequest<RoutingProfile>(url, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          primaryFamily: primary,
          additionalFamilies: lines(draft.additionalFamilies),
          specialties: lines(draft.specialties),
          titles: lines(draft.titles),
        }),
      });
      edit(profile);
      setSaved(true);
    } catch (error) {
      setError(error instanceof Error ? error.message : "Résumé routing could not be saved.");
    } finally {
      setBusy(false);
    }
  }

  return <div>
    {!review && <button type="button" disabled={busy} onClick={() => void analyze()}>
      {busy ? "Reading résumé…" : "Review job matches"}
    </button>}
    {review && <fieldset disabled={busy}>
      <legend>Suggested job matches for this résumé</legend>
      {review.notice && <p>{review.notice}</p>}
      {review.suggested?.evidence.length ? <ul>{review.suggested.evidence.map((item, index) =>
        <li key={index}>{item}</li>)}</ul> : null}
      {review.approved && review.suggested && <button type="button" onClick={() => edit(review.suggested!.profile)}>
        Load current suggestions
      </button>}
      <label>Primary job family <input value={primary} maxLength={160} onChange={event => {
        setPrimary(event.target.value);
        setSaved(false);
      }}/></label>
      <p>Enter one association per line.</p>
      {groups.map(([key, label]) => <label key={key}>{label}
        <textarea rows={3} value={draft[key]} onChange={event => {
          setDraft({ ...draft, [key]: event.target.value });
          setSaved(false);
        }}/>
      </label>)}
      <button type="button" onClick={() => void save()}>Save résumé routing</button>
    </fieldset>}
    {saved && <p role="status">Résumé routing saved.</p>}
    {error && <p role="alert">{error}</p>}
  </div>;
}

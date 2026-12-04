import { useRef, useState } from "react";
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
  suggested: {
    profile: RoutingProfile;
    evidence: string[];
    recommendations?: {
      family: string;
      specialty: string;
      strength: "STRONG" | "RELATED" | "POSSIBLE";
      reason: string;
      titles: string[];
    }[];
  } | null;
  notice: string | null;
};
const groups = [
  ["additionalFamilies", "Additional job families"],
  ["specialties", "Specialties"],
  ["titles", "Representative job titles"],
] as const;

export default function ResumeRoutingEditor({
  material,
  onSaved,
}: {
  material: CareerMaterial;
  onSaved?: () => Promise<void>;
}) {
  const [review, setReview] = useState<Review | null>(null);
  const [primary, setPrimary] = useState("");
  const primaryEdited = useRef(false);
  const [draft, setDraft] = useState({ additionalFamilies: "", specialties: "", titles: "" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const url = `/api/applicant-profile/materials/${material.id}/resume-routing`;

  function edit(profile: RoutingProfile) {
    primaryEdited.current = false;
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
      edit(
        result.approved ??
          result.suggested?.profile ?? {
            primaryFamily: material.targetJobFamily ?? "",
            additionalFamilies: [],
            specialties: [],
            titles: [],
          },
      );
    } catch (error) {
      setError(error instanceof Error ? error.message : "Résumé routing could not be loaded.");
    } finally {
      setBusy(false);
    }
  }

  async function save() {
    setBusy(true);
    setError("");
    const lines = (text: string) =>
      text
        .split("\n")
        .map((value) => value.trim())
        .filter(Boolean);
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
      setReview((current) => (current ? { ...current, approved: profile } : current));
      setSaved(true);
      await onSaved?.();
    } catch (error) {
      setError(error instanceof Error ? error.message : "Résumé routing could not be saved.");
    } finally {
      setBusy(false);
    }
  }

  type Match = NonNullable<
    NonNullable<NonNullable<Review["suggested"]>["recommendations"]>
  >[number];
  const associations = (value: string) =>
    value
      .split("\n")
      .map((item) => item.trim())
      .filter(Boolean);
  const identity = (value: string) => value.toLocaleLowerCase();
  const contains = (values: string[], candidate: string) =>
    values.some((value) => identity(value) === identity(candidate));
  function addMatches(matches: Match[]) {
    const main = primary || matches[0]?.family || "";
    const append = (text: string, values: string[]) => {
      const result = associations(text);
      for (const value of values) {
        if (!contains(result, value)) {
          result.push(value);
        }
      }
      return result.join("\n");
    };
    if (main !== primary) {
      primaryEdited.current = true;
    }
    setPrimary(main);
    setDraft((previous) => ({
      additionalFamilies: append(
        previous.additionalFamilies,
        matches
          .map((match) => match.family)
          .filter((family) => identity(family) !== identity(main)),
      ),
      specialties: append(
        previous.specialties,
        matches.map((match) => match.specialty),
      ),
      titles: append(
        previous.titles,
        matches.flatMap((match) => match.titles),
      ),
    }));
    setSaved(false);
  }
  const [strongNotice, setStrongNotice] = useState("");
  async function saveStrong() {
    setBusy(true);
    setError("");
    setStrongNotice("");
    const previous = review?.approved;
    try {
      const result = await apiRequest<{ profile: RoutingProfile; added: boolean }>(
        `${url}/strong-matches`,
        { method: "POST" },
      );
      if (result.added) {
        if (!primaryEdited.current) {
          setPrimary(result.profile.primaryFamily);
        }
        setDraft((current) => {
          const next = { ...current };
          for (const [key] of groups) {
            const existing = associations(current[key]);
            const additions = result.profile[key].filter(
              (value) => !contains(previous?.[key] ?? [], value) && !contains(existing, value),
            );
            if (additions.length) {
              next[key] = [current[key], ...additions].filter(Boolean).join("\n");
            }
          }
          return next;
        });
      }
      setReview((current) => (current ? { ...current, approved: result.profile } : current));
      setStrongNotice(result.added ? "Strong matches added." : "All strong matches already added.");
      try {
        await onSaved?.();
      } catch {
        setError("Routing was saved, but the library summary could not refresh.");
      }
    } catch (error) {
      setError(error instanceof Error ? error.message : "Strong matches could not be saved.");
    } finally {
      setBusy(false);
    }
  }
  const hasUnsavedEdits =
    review &&
    (primary !== (review.approved?.primaryFamily ?? "") ||
      groups.some(
        ([key]) =>
          JSON.stringify(associations(draft[key])) !== JSON.stringify(review.approved?.[key] ?? []),
      ));
  return (
    <div>
      {!review && (
        <button type="button" disabled={busy} onClick={() => void analyze()}>
          {busy ? "Reading résumé…" : "Review job matches"}
        </button>
      )}
      {review && (
        <fieldset disabled={busy}>
          <legend>Suggested job matches for this résumé</legend>
          {review.notice && <p>{review.notice}</p>}
          {review.suggested?.recommendations?.some((match) => match.strength === "STRONG") && (
            <button type="button" onClick={() => void saveStrong()}>
              Add All Strong Matches
            </button>
          )}
          {review.suggested?.recommendations?.map((match) => {
            const approved = review.approved;
            const covered =
              approved &&
              contains([approved.primaryFamily, ...approved.additionalFamilies], match.family);
            const accepted = approved && contains(approved.specialties, match.specialty);
            return (
              <section key={match.specialty}>
                <h4>
                  {match.specialty} ·{" "}
                  {
                    {
                      STRONG: "Strong match",
                      RELATED: "Related match",
                      POSSIBLE: "Possible match",
                    }[match.strength]
                  }
                </h4>
                <p>
                  {match.family}. {match.reason}
                </p>
                <p>
                  {accepted
                    ? "Specialty approved"
                    : covered
                      ? "Family approved. Specialty available to add."
                      : "Suggested association"}
                </p>
                <p>{match.titles.join(", ")}</p>
                <button type="button" onClick={() => addMatches([match])}>
                  Add {match.specialty}
                </button>
              </section>
            );
          })}
          {review.suggested?.evidence.length ? (
            <details>
              <summary>Evidence from your résumé</summary>
              <ul>
                {review.suggested.evidence.map((item, index) => (
                  <li key={index}>{item}</li>
                ))}
              </ul>
            </details>
          ) : null}
          <label>
            Primary job family{" "}
            <input
              value={primary}
              maxLength={160}
              onChange={(event) => {
                primaryEdited.current = true;
                setPrimary(event.target.value);
                setSaved(false);
              }}
            />
          </label>
          <p>
            Add All Strong Matches saves strong suggestions immediately. Use Save résumé routing for
            manual edits.
          </p>
          {groups.map(([key, label]) => (
            <label key={key}>
              {label}
              <textarea
                rows={3}
                value={draft[key]}
                onChange={(event) => {
                  setDraft({ ...draft, [key]: event.target.value });
                  setSaved(false);
                }}
              />
            </label>
          ))}
          {hasUnsavedEdits && <p>Some routing edits are unsaved.</p>}
          <button type="button" onClick={() => void save()}>
            Save résumé routing
          </button>
        </fieldset>
      )}
      {strongNotice && <p role="status">{strongNotice}</p>}
      {saved && <p role="status">Résumé routing saved.</p>}
      {error && <p role="alert">{error}</p>}
    </div>
  );
}

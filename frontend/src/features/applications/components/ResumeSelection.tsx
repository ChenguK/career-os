import { useCallback, useEffect, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
import {
  uploadCareerMaterial,
  careerMaterialDownloadUrl,
} from "../../profile/api/careerMaterialsApi";
import WritingArtifactDownload from "./WritingArtifactDownload";
import WritingConfirmation from "./WritingConfirmation";
import ResumeFilePicker from "./ResumeFilePicker";
export interface ResumeChoice {
  id: number;
  filename: string;
  mimeType: string;
  bytes: number;
  source: string;
  createdAt: string;
  selected: boolean;
  eligible: boolean;
  issue: string | null;
}
export interface ResumePacket {
  applicationId: number;
  selectedMaterialId: number | null;
  ready: boolean;
  acceptedFormats: string;
  maximumBytes: number | null;
  choices: ResumeChoice[];
}
export default function ResumeSelection({
  applicationId,
  onChanged,
}: {
  applicationId: number;
  onChanged: () => Promise<void>;
}) {
  const [packet, setPacket] = useState<ResumePacket | null>(null),
    [error, setError] = useState("");
  const [loadError, setLoadError] = useState("");
  const [candidate, setCandidate] = useState<{
      choice: ResumeChoice;
      previous: number | null;
    } | null>(null),
    [busy, setBusy] = useState(false);
  const [file, setFile] = useState<File | null>(null);
  const load = useCallback(async () => {
    setPacket(
      await apiRequest<ResumePacket>(`/api/applications/${applicationId}/resume-selection`),
    );
    setLoadError("");
  }, [applicationId]);
  useEffect(() => {
    let active = true;
    void apiRequest<ResumePacket>(`/api/applications/${applicationId}/resume-selection`)
      .then((value) => {
        if (active) {
          setPacket(value);
          setLoadError("");
        }
      })
      .catch(() => {
        if (active) {
          setLoadError("Couldn't load résumés. Please retry.");
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId]);
  useEffect(() => {
    if (busy) {
      return;
    }
    const refresh = () =>
      void load().catch(() =>
        setLoadError("Couldn't refresh résumés. Your selection is unchanged."),
      );
    const timer = window.setInterval(refresh, 5000);
    window.addEventListener("focus", refresh);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("focus", refresh);
    };
  }, [load, busy]);
  async function select() {
    if (!candidate) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      setPacket(
        await apiRequest<ResumePacket>(`/api/applications/${applicationId}/resume-selection`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            materialId: candidate.choice.id,
            expectedMaterialId: candidate.previous,
            confirmed: true,
          }),
        }),
      );
      setCandidate(null);
      await onChanged();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Couldn't select résumé.");
    } finally {
      setBusy(false);
    }
  }
  async function upload() {
    if (!file) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await uploadCareerMaterial(file, {
        displayName: file.name,
        targetJobFamily: "",
        targetSeniority: "",
        versionLabel: "",
        notes: "",
      });
      setFile(null);
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Couldn't add résumé.");
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="material-selection" aria-label="Résumé selection">
      <h3>Résumé — {packet?.ready ? "Ready" : "Choose résumé"}</h3>
      {!packet?.ready && (
        <p>
          Select a résumé for this application. This does not upload to the employer or submit your
          application.
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      {loadError && <p role="alert">{loadError}</p>}
      {!packet ? (
        <button
          onClick={() =>
            void load().catch(() => setLoadError("Couldn't load résumés. Please retry."))
          }
        >
          Retry résumé list
        </button>
      ) : (
        <>
          <p>
            Résumé formats: PDF or DOCX, up to 5 MB in CareerOS. Additional employer restrictions
            are checked before upload.
          </p>
          {packet.choices.length === 0 && (
            <p>No résumés are stored yet. Add a PDF or DOCX to your library below.</p>
          )}
          <ul className="material-choices">
            {packet.choices
              .filter((choice) => !packet.ready || choice.selected)
              .map((choice) => (
                <li key={choice.id}>
                  <strong>{choice.filename}</strong>
                  <p>
                    {choice.mimeType.endsWith("pdf") ? "PDF" : "DOCX"} ·{" "}
                    {choice.bytes.toLocaleString()} bytes ·{" "}
                    {new Date(choice.createdAt).toLocaleDateString()} · {choice.source}
                  </p>
                  {choice.selected && (
                    <p role="status">
                      Selected for application. {choice.eligible ? "Ready." : "Not eligible."}
                    </p>
                  )}
                  {choice.issue && <p>{choice.issue}</p>}
                  <WritingArtifactDownload
                    url={careerMaterialDownloadUrl(choice.id)}
                    format="résumé"
                    filename={choice.filename}
                    mime={choice.mimeType}
                  />
                  {!choice.selected && (
                    <button
                      disabled={busy || !choice.eligible}
                      onClick={() => setCandidate({ choice, previous: packet.selectedMaterialId })}
                    >
                      {packet.selectedMaterialId
                        ? "Replace with this résumé"
                        : "Choose this résumé"}
                    </button>
                  )}
                </li>
              ))}
          </ul>
          {packet.ready && (
            <section aria-label="Change résumé">
              <h4>Change résumé</h4>
              <ul className="material-choices">
                {packet.choices
                  .filter((choice) => !choice.selected)
                  .map((choice) => (
                    <li key={choice.id}>
                      <strong>{choice.filename}</strong>
                      {choice.issue && <p>{choice.issue}</p>}
                      <button
                        disabled={busy || !choice.eligible}
                        onClick={() =>
                          setCandidate({ choice, previous: packet.selectedMaterialId })
                        }
                      >
                        Replace with this résumé
                      </button>
                    </li>
                  ))}
              </ul>
              <p>Replacement requires confirmation. Your existing document is preserved.</p>
            </section>
          )}
          <section aria-label="Add a new résumé">
            <h4>Add a new résumé</h4>
            <p>
              CareerOS library accepts PDF or DOCX up to 5 MB. Employer requirements are checked
              separately. Adding a file does not select it.
            </p>
            <ResumeFilePicker file={file} onFile={setFile} />
            <button disabled={!file || busy} onClick={() => void upload()}>
              Add to résumé library
            </button>
          </section>
        </>
      )}
      {candidate && (
        <WritingConfirmation
          title={candidate.previous ? "Replace selected résumé?" : "Confirm résumé selection"}
          onCancel={() => setCandidate(null)}
        >
          <p>
            {candidate.previous
              ? `Replace ${packet?.choices.find((c) => c.id === candidate.previous)?.filename ?? "the selected résumé"} with `
              : "Use "}
            {candidate.choice.filename}? Existing files and cover-letter selection will be
            preserved.
          </p>
          <button data-writing-cancel disabled={busy} onClick={() => setCandidate(null)}>
            Cancel
          </button>
          <button disabled={busy} onClick={() => void select()}>
            Confirm résumé
          </button>
        </WritingConfirmation>
      )}
    </section>
  );
}

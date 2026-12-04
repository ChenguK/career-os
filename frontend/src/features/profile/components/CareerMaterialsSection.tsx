import { apiRequest } from "../../../shared/api/apiClient";
import ResumeRoutingEditor from "./ResumeRoutingEditor";
import { type FormEvent, useEffect, useRef, useState } from "react";
import type { CareerMaterial } from "../types/careerMaterial";
import {
  careerMaterialDownloadUrl,
  deactivateCareerMaterial,
  deleteCareerMaterial,
  setDefaultCareerMaterial,
  uploadCareerMaterial,
} from "../api/careerMaterialsApi";

function RoutingChips({ values }: { values: string[] }) {
  return (
    <ul className="resume-routing-chips">
      {values.map((value) => (
        <li key={value}>{value}</li>
      ))}
    </ul>
  );
}

export default function CareerMaterialsSection({
  materials,
  onChange,
}: {
  materials: CareerMaterial[];
  onChange: () => Promise<void>;
}) {
  const [file, setFile] = useState<File | null>(null);
  const [displayName, setDisplayName] = useState("");
  const [family, setFamily] = useState("");
  const [seniority, setSeniority] = useState("");
  const [version, setVersion] = useState("");
  const [notes, setNotes] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  async function upload(event: FormEvent) {
    event.preventDefault();
    if (!file) {
      return;
    }
    setBusy(true);
    setError("");
    setMessage("");
    try {
      await uploadCareerMaterial(file, {
        displayName,
        targetJobFamily: family,
        targetSeniority: seniority,
        versionLabel: version,
        notes,
      });
      await onChange();
      setFile(null);
      setDisplayName("");
      setFamily("");
      setSeniority("");
      setVersion("");
      setNotes("");
      setMessage("Resume uploaded to CareerOS.");
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Resume could not be uploaded.");
    } finally {
      setBusy(false);
    }
  }
  async function action(work: () => Promise<unknown>, success: string) {
    setBusy(true);
    setError("");
    try {
      await work();
      await onChange();
      setMessage(success);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Resume action failed.");
    } finally {
      setBusy(false);
    }
  }
  const [pendingDelete, setPendingDelete] = useState<CareerMaterial | null>(null);
  const [deleted, setDeleted] = useState<number[]>([]);
  const deleteDialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = deleteDialog.current;
    if (!pendingDelete || !dialog || dialog.open) {
      return;
    }
    if (typeof dialog.showModal === "function") {
      dialog.showModal();
    } else {
      dialog.open = true;
    }
  }, [pendingDelete]);
  const deleting = useRef(false);
  const visibleMaterials = materials.filter((material) => !deleted.includes(material.id));
  async function remove(material: CareerMaterial) {
    if (deleting.current) {
      return;
    }
    deleting.current = true;
    setBusy(true);
    setError("");
    setMessage("");
    try {
      const result = await deleteCareerMaterial(material.id);
      setDeleted((previous) => [...previous, material.id]);
      setPendingDelete(null);
      const details: Record<string, string> = {
        SHARED: " A separate document still references the stored file.",
        RETAINED_FOR_APPLICATION_HISTORY: " The file is retained for existing application records.",
        CLEANUP_FAILED: " CareerOS could not remove the stored file.",
      };
      setMessage(
        "Résumé deleted." +
          (result.bytes === "REMOVED"
            ? ""
            : (details[result.bytes] ?? " File erasure was not confirmed.")),
      );
      try {
        await onChange();
      } catch {
        setError("Could not refresh the rest of your résumé library.");
      }
    } catch (error) {
      setError(error instanceof Error ? error.message : "Résumé could not be deleted.");
    } finally {
      deleting.current = false;
      setBusy(false);
    }
  }
  function rename(material: CareerMaterial) {
    const name = window.prompt("Résumé display name", material.displayName)?.trim();
    if (name && name !== material.displayName) {
      void action(
        () =>
          apiRequest(`/api/applicant-profile/materials/${material.id}`, {
            method: "PATCH",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ displayName: name }),
          }),
        "Résumé renamed.",
      );
    }
  }
  function replace(material: CareerMaterial, selected: File) {
    if (
      !window.confirm(
        "Replace this résumé with a new version? The old version will be archived and existing approvals will still reference it.",
      )
    ) {
      return;
    }
    const body = new FormData();
    body.append("file", selected);
    void action(
      () =>
        apiRequest(`/api/applicant-profile/materials/${material.id}/replace`, {
          method: "POST",
          body,
        }),
      "New résumé version saved. Review its job matches before using it.",
    );
  }
  return (
    <section className="career-materials-manager" aria-labelledby="career-materials-heading">
      <h2 id="career-materials-heading">Career Materials</h2>
      <p>
        Upload reusable PDF or DOCX résumés. CareerOS stores them locally and never uploads them to
        an ATS from this page.
      </p>
      <form id="upload" onSubmit={upload}>
        <label>
          Resume file{" "}
          <input
            type="file"
            accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            onChange={(e) => {
              const selected = e.target.files?.[0] ?? null;
              setFile(selected);
              if (selected && !displayName) {
                setDisplayName(selected.name.replace(/\.(pdf|docx)$/i, ""));
              }
            }}
            required
          />
        </label>
        <label>
          Display name{" "}
          <input
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            required
            maxLength={200}
          />
        </label>
        <label>
          Target job family{" "}
          <input value={family} onChange={(e) => setFamily(e.target.value)} maxLength={120} />
        </label>
        <label>
          Target seniority{" "}
          <input value={seniority} onChange={(e) => setSeniority(e.target.value)} maxLength={80} />
        </label>
        <label>
          Version label{" "}
          <input value={version} onChange={(e) => setVersion(e.target.value)} maxLength={100} />
        </label>
        <label>
          Notes{" "}
          <textarea value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={2000} />
        </label>
        <button disabled={busy || !file}>{busy ? "Working…" : "Upload resume"}</button>
      </form>
      {error && !pendingDelete && <p role="alert">{error}</p>}
      {message && <p role="status">{message}</p>}
      {pendingDelete && (
        <dialog
          ref={deleteDialog}
          className="writing-confirmation"
          aria-labelledby="resume-delete-title"
          onCancel={(event) => {
            event.preventDefault();
            if (!deleting.current) {
              setPendingDelete(null);
              setError("");
            }
          }}
        >
          <h3 id="resume-delete-title">Permanently delete this résumé?</h3>
          <p>This will permanently delete the record. Are you sure?</p>
          {error && <p role="alert">{error}</p>}
          <button
            type="button"
            disabled={busy}
            onClick={() => {
              setPendingDelete(null);
              setError("");
            }}
          >
            Cancel
          </button>
          <button type="button" disabled={busy} onClick={() => void remove(pendingDelete)}>
            Delete
          </button>
        </dialog>
      )}
      {visibleMaterials.length === 0 ? (
        <p>No resume materials uploaded yet.</p>
      ) : (
        <ul>
          {visibleMaterials.map((material) => (
            <li key={material.id}>
              <strong>{material.displayName}</strong>
              {material.profileDefault ? " — Profile default" : ""}
              {material.active ? " — Active" : " — Archived"}
              <br />
              {material.originalFilename} · {(material.fileSize / 1024).toFixed(1)} KB
              {material.targetJobFamily && <> · {material.targetJobFamily}</>}
              {material.targetSeniority && <> · {material.targetSeniority}</>}
              {material.routing?.current ? (
                <section
                  aria-label={
                    material.active ? "Approved job matches" : "Historical approved job matches"
                  }
                >
                  <strong>
                    {material.active ? "Approved job matches" : "Historical approved job matches"}
                  </strong>
                  {material.routing.primaryFamily && (
                    <div>
                      <span className="resume-routing-label">Primary job family</span>
                      <RoutingChips values={[material.routing.primaryFamily]} />
                    </div>
                  )}
                  {Array.isArray(material.routing.additionalFamilies) &&
                    material.routing.additionalFamilies.length > 0 && (
                      <div>
                        <span className="resume-routing-label">Additional families</span>
                        <RoutingChips values={material.routing.additionalFamilies} />
                      </div>
                    )}
                  {(material.routing.specialties?.length ?? 0) > 0 && (
                    <div>
                      <span className="resume-routing-label">Specialties</span>
                      <RoutingChips values={material.routing.specialties} />
                    </div>
                  )}
                  {Array.isArray(material.routing.titles) && material.routing.titles.length > 0 && (
                    <details className="resume-routing-disclosure">
                      <summary>
                        <span className="resume-routing-show">
                          Show all {material.routing.titles.length} approved{" "}
                          {material.routing.titles.length === 1 ? "title" : "titles"}
                        </span>
                        <span className="resume-routing-hide">Hide approved titles</span>
                      </summary>
                      <RoutingChips values={material.routing.titles} />
                    </details>
                  )}
                </section>
              ) : (
                <p>Routing needs review</p>
              )}
              <div>
                {material.fileAvailable === false ? (
                  <span>File unavailable</span>
                ) : (
                  <a href={careerMaterialDownloadUrl(material.id)}>Download</a>
                )}
                <button type="button" disabled={busy} onClick={() => rename(material)}>
                  Rename
                </button>
                <label>
                  Replace file{" "}
                  <input
                    type="file"
                    disabled={busy}
                    accept=".pdf,.docx"
                    onChange={(event) => {
                      const selected = event.currentTarget.files?.[0];
                      event.currentTarget.value = "";
                      if (selected) {
                        replace(material, selected);
                      }
                    }}
                  />
                </label>
                {material.active && !material.profileDefault && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      void action(
                        () => setDefaultCareerMaterial(material.id),
                        "Default résumé updated.",
                      )
                    }
                  >
                    Set as default
                  </button>
                )}
                {material.active ? (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      void action(() => deactivateCareerMaterial(material.id), "Résumé archived.")
                    }
                  >
                    Archive
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      void action(
                        () =>
                          apiRequest(`/api/applicant-profile/materials/${material.id}/restore`, {
                            method: "POST",
                          }),
                        "Résumé restored.",
                      )
                    }
                  >
                    Restore
                  </button>
                )}
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setError("");
                    if (!pendingDelete) {
                      setPendingDelete(material);
                    }
                  }}
                >
                  Delete Permanently
                </button>
              </div>
              {material.active && <ResumeRoutingEditor material={material} onSaved={onChange} />}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

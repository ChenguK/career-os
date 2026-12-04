import { useCallback, useEffect, useState } from "react";
import {
  getCoverLetterSelection,
  saveHumanCoverLetter,
  type CoverLetterSelection,
} from "../api/applicationsApi";
import { PdfPicker } from "./LocalNeedsYouPanel";
import WritingWorkspace from "./WritingWorkspace";
import WritingConfirmation from "./WritingConfirmation";

export default function EditorMaterials({
  applicationId,
  disabled,
  onChanged,
  onDirtyChange,
}: {
  applicationId: number;
  disabled: boolean;
  onChanged: () => void;
  onReview: () => void;
  onDirtyChange: (dirty: boolean) => void;
}) {
  const [selected, setSelected] = useState<CoverLetterSelection | null>(null),
    [loaded, setLoaded] = useState(false),
    [file, setFile] = useState<File | null>(null),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [editing, setEditing] = useState(false),
    [writing, setWriting] = useState(false),
    [confirm, setConfirm] = useState(false);
  useEffect(() => {
    onDirtyChange(!!file || writing);
  }, [file, writing, onDirtyChange]);
  const refresh = useCallback(async () => {
    try {
      setSelected(await getCoverLetterSelection(applicationId));
      setLoaded(true);
      setError("");
    } catch {
      setError(
        "Selected cover-letter information is unavailable. Try loading the selected document again before changing materials.",
      );
    }
  }, [applicationId]);
  useEffect(() => {
    let active = true;
    void getCoverLetterSelection(applicationId)
      .then((p) => {
        if (active) {
          setSelected(p);
          setLoaded(true);
        }
      })
      .catch(() => {
        if (active) {
          setError("Selected cover-letter information is unavailable.");
        }
      });
    const focus = () => void refresh();
    window.addEventListener("focus", focus);
    return () => {
      active = false;
      window.removeEventListener("focus", focus);
    };
  }, [applicationId, refresh]);

  async function save() {
    if (!file || busy) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await saveHumanCoverLetter(applicationId, file, selected?.materialId ?? undefined);
      setFile(null);
      setConfirm(false);
      await refresh();
      setEditing(false);
      onChanged();
    } catch (reason) {
      setError(
        reason instanceof Error &&
          !/plan|fingerprint|scope|revision|exception/i.test(reason.message)
          ? reason.message
          : "CareerOS needs to check this application’s material requirements first. Start processing or review the current Needs You step.",
      );
    } finally {
      setBusy(false);
    }
  }
  return (
    <section aria-label="Application cover letter">
      <h3>Cover letter</h3>
      <p>
        {loaded
          ? selected?.selected
            ? (selected.deliveryFilename ?? selected.originalFilename)
            : "No cover letter selected"
          : error
            ? "Selected cover letter unavailable"
            : "Loading selected cover letter…"}
      </p>
      {error && (
        <>
          <p role="alert">{error}</p>
          <button type="button" onClick={() => void refresh()}>
            Load Selected Cover Letter
          </button>
        </>
      )}
      <button type="button" disabled={disabled || !loaded} onClick={() => setEditing((v) => !v)}>
        Edit Cover Letter
      </button>
      {editing && (
        <section aria-label="Cover letter selection">
          {selected?.workspaceId && (
            <button type="button" disabled={disabled} onClick={() => setWriting(true)}>
              Open Writing Workspace
            </button>
          )}
          {!selected?.workspaceId && (
            <p>
              CareerOS checks whether it can prepare a cover letter when processing starts. If
              writing needs your help, it will appear in Needs You.
            </p>
          )}
          <PdfPicker file={file} onFile={setFile} onError={setError} />
          <button
            type="button"
            disabled={!file || busy || disabled}
            onClick={() => (selected?.selected ? setConfirm(true) : void save())}
          >
            Save Cover Letter
          </button>
        </section>
      )}
      {confirm && (
        <WritingConfirmation
          title="Replace the selected cover letter?"
          onCancel={() => setConfirm(false)}
        >
          <p>
            Replace {selected?.deliveryFilename ?? selected?.originalFilename} with {file?.name}?
            Existing files and writing history are preserved.
          </p>
          <button type="button" onClick={() => setConfirm(false)}>
            Keep current document
          </button>
          <button type="button" disabled={busy} onClick={() => void save()}>
            Replace cover letter
          </button>
        </WritingConfirmation>
      )}
      {writing && (
        <section aria-label="Application writing workspace">
          <button type="button" onClick={() => setWriting(false)}>
            Return to Application Editor
          </button>
          <WritingWorkspace
            applicationId={applicationId}
            initialWorkspaceId={selected?.workspaceId ?? undefined}
            onReady={() => {
              setWriting(false);
              void refresh();
              onChanged();
            }}
          />
        </section>
      )}
    </section>
  );
}

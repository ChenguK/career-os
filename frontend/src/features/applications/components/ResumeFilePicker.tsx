import { useRef, useState } from "react";

/** Same progressive native picker strategy used by the cover-letter controller. No upload on choice. */
export default function ResumeFilePicker({
  file,
  onFile,
}: {
  file: File | null;
  onFile: (value: File | null) => void;
}) {
  const input = useRef<HTMLInputElement>(null),
    [error, setError] = useState("");
  function accept(value: File | null) {
    setError("");
    if (!value) {
      onFile(null);
      return;
    }
    if (!/\.(pdf|docx)$/i.test(value.name)) {
      setError("Choose a PDF or DOCX résumé.");
      return;
    }
    if (value.size > 5 * 1024 * 1024) {
      setError("CareerOS résumé storage supports files up to 5 MB.");
      return;
    }
    onFile(value);
  }
  async function choose() {
    setError("");
    const picker = (
      window as Window & {
        showOpenFilePicker?: () => Promise<Array<{ getFile: () => Promise<File> }>>;
      }
    ).showOpenFilePicker;
    if (picker) {
      try {
        const handles = await picker.call(window);
        if (handles[0]) {
          accept(await handles[0].getFile());
        }
        return;
      } catch (e) {
        if (e instanceof DOMException && e.name === "AbortError") {
          return;
        }
      }
    }
    input.current?.click();
  }
  return (
    <div
      className="needs-you-file-picker"
      onDragOver={(e) => e.preventDefault()}
      onDrop={(e) => {
        e.preventDefault();
        accept(e.dataTransfer.files[0] ?? null);
      }}
    >
      <input
        ref={input}
        className="visually-hidden"
        type="file"
        accept=".pdf,.docx"
        aria-label="Résumé file"
        onChange={(e) => accept(e.target.files?.[0] ?? null)}
      />
      <button type="button" onClick={() => void choose()}>
        Choose résumé file
      </button>
      <span role="status">
        {file
          ? `Chosen: ${file.name}`
          : "No new résumé chosen. You can also drag and drop it here."}
      </span>
      {file && (
        <button type="button" onClick={() => onFile(null)}>
          Clear chosen file
        </button>
      )}
      {error && <p role="alert">{error}</p>}
    </div>
  );
}

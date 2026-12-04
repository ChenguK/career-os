import { useEffect, useRef, useState } from "react";
import { downloadArtifact } from "../../../shared/api/artifactDownload";
import type { DownloadTrace } from "../../../shared/api/artifactDownload";

export default function WritingArtifactDownload({
  url,
  format,
  filename,
  mime,
}: {
  url: string;
  format: string;
  filename: string;
  mime: string;
}) {
  const pending = useRef(false),
    mounted = useRef(true);
  const [state, setState] = useState<"idle" | "pending" | "requested" | "failed">("idle"),
    [detail, setDetail] = useState("");
  const diagnostics = useRef<{ context: Record<string, unknown>; events: DownloadTrace[] } | null>(
    null,
  );
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  async function download(trusted: boolean) {
    if (pending.current) {
      return;
    }
    pending.current = true;
    setState("pending");
    setDetail("");
    diagnostics.current = {
      context: { topLevel: window === window.top, clickTrusted: trusted },
      events: [],
    };
    try {
      await downloadArtifact(url, mime, filename, (trace) => {
        diagnostics.current?.events.push(trace);
      });
      if (mounted.current) {
        setState("requested");
        setDetail("Download requested.");
      }
    } catch {
      if (mounted.current) {
        setState("failed");
        setDetail("Couldn't download the file. Please try again.");
      }
    } finally {
      pending.current = false;
    }
  }
  return (
    <>
      <button
        disabled={state === "pending"}
        onClick={(event) => void download(event.nativeEvent.isTrusted)}
      >
        {state === "pending" ? `Preparing ${format} download…` : `Download ${format}`}
      </button>
      {state !== "idle" && (
        <p role={state === "failed" ? "alert" : "status"}>
          {state === "pending" ? "Preparing download…" : detail}
        </p>
      )}
    </>
  );
}

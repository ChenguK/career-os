import { useEffect, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
type Status = { provider: string; model: string; available: boolean; disclosure: string };
export default function WritingProviderDisclosure({ applicationId }: { applicationId: number }) {
  const [status, setStatus] = useState<Status | null>(null);
  useEffect(() => {
    let active = true;
    void apiRequest<Status>(`/api/applications/${applicationId}/writing-intelligence/status`)
      .then((value) => {
        if (active) {
          setStatus(value);
        }
      })
      .catch(() => {
        if (active) {
          setStatus(null);
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId]);
  if (!status) {
    return (
      <p>
        Assisted writing uses an external inference provider. Provider status is unavailable; no
        generation has been requested.
      </p>
    );
  }
  return (
    <aside aria-label="Writing Intelligence provider">
      <p>
        Assisted writing: {status.provider} · {status.model} ·{" "}
        {status.available ? "Configured" : "Unavailable"}
      </p>
      <p>{status.disclosure}</p>
      <p>
        Configured does not guarantee current quota or availability. Writing approval does not
        authorize provider upload or submission.
      </p>
    </aside>
  );
}

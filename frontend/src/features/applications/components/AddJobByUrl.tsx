import AddApplicationDrawer from "./AddApplicationDrawer";
import type { JobOpportunity } from "../../jobs/types/job";
export interface UrlIntakeResult {
  candidates?: { job: JobOpportunity; applicationId: number; status: string }[];
  diagnostic?: { challengeFrameCount?: number; localSaveDeferred?: boolean };
  preview?: Record<string, string>;
  state: string;
  message: string;
  job: JobOpportunity | null;
  applicationId: number | null;
  provider: string | null;
  postingUrl: string | null;
  sourceUrl: string | null;
  observedAt: string | null;
  missing: string[];
  eligibility: {
    blocked: boolean;
    message: string | null;
    state: string;
    requirements: string[];
  } | null;
}
/** Compatibility entry: all intake presentation is owned by the unified drawer. */
export default function AddJobByUrl({
  onSaved,
}: {
  onSaved: () => Promise<void>;
  onOpen?: (jobId: number) => Promise<void>;
}) {
  return <AddApplicationDrawer onSaved={onSaved} />;
}

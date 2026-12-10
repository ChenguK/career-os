import { useState } from "react";
import { Navigate } from "react-router-dom";
import { presentExecutionActivity } from "../applications/components/needsYouPresentation";
import ApplicationQuestionWizard from "./ApplicationQuestionWizard";
import { reconcileNeedsYouPacket } from "../applications/api/applicationsApi";

export default function QuestionsPage() {
  const applicationId = Number(new URLSearchParams(window.location.search).get("applicationId"));
  return applicationId > 0 ? (
    <ApplicationQuestionReview applicationId={applicationId} />
  ) : (
    <Navigate to="/profile#answers" replace />
  );
}
function ApplicationQuestionReview({ applicationId }: { applicationId: number }) {
  const [error, setError] = useState("");
  return (
    <main className="application-question-review">
      <ApplicationQuestionWizard
        applicationId={applicationId}
        deferHandback
        onHandback={async () => {
          await reconcileNeedsYouPacket(applicationId);
          if (!presentExecutionActivity(applicationId, "USER_CLICK")) {
            setError(
              "Your review was handed back. Open the Application Workspace to see the next step.",
            );
          }
        }}
        onExit={() => {
          if (!presentExecutionActivity(applicationId, "USER_CLICK")) {
            setError("Allow popups for CareerOS and reopen preparation to get browser assistance.");
          }
        }}
      />
      {error && <p role="alert">{error}</p>}
    </main>
  );
}

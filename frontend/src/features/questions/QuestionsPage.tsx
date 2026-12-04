import { useEffect, useState } from "react";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";
import type { ApprovedAnswer } from "../answers/types/approvedAnswer";
import { presentExecutionActivity } from "../applications/components/needsYouPresentation";
import ApplicationQuestionWizard from "./ApplicationQuestionWizard";
import ReusableAnswersTable from "./ReusableAnswersTable";

export default function QuestionsPage() {
  const applicationId = Number(new URLSearchParams(window.location.search).get("applicationId"));
  return applicationId > 0 ? (
    <ApplicationQuestionReview applicationId={applicationId} />
  ) : (
    <ReusableQuestionPage />
  );
}
function ReusableQuestionPage() {
  const [answers, setAnswers] = useState<ApprovedAnswer[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    let cancelled = false;
    getApprovedAnswers()
      .then((loaded) => {
        if (!cancelled) {
          setAnswers(loaded);
        }
      })
      .catch((caught: unknown) => {
        if (!cancelled) {
          setError(
            caught instanceof Error ? caught.message : "Reusable answers could not be loaded.",
          );
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);
  return (
    <main className="questions-page">
      <header>
        <p>Career OS</p>
        <h1>Questions &amp; Answers</h1>
        <p>Your approved reusable answers. Application-specific questions appear in Needs You.</p>
      </header>
      {error && <p role="alert">{error}</p>}
      {loading ? (
        <p>Loading reusable answers…</p>
      ) : (
        <ReusableAnswersTable answers={answers} onChange={setAnswers} />
      )}
    </main>
  );
}

function ApplicationQuestionReview({ applicationId }: { applicationId: number }) {
  const [error, setError] = useState("");
  return (
    <main className="application-question-review">
      <ApplicationQuestionWizard
        applicationId={applicationId}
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

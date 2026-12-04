import { useEffect, useState } from "react";
import { getQuestionReview, type ReviewPacket } from "../../questions/questionReviewApi";
import {
  getApplicationContinuation,
  type ContinuationDecision,
} from "../api/applicationContinuationApi";
import { careerMaterialDownloadUrl } from "../../profile/api/careerMaterialsApi";
/** Reference only. No answers, selections or document bytes are sent to the employer. */
export default function ApplicantLedReference({ applicationId }: { applicationId: number }) {
  const [answers, setAnswers] = useState<ReviewPacket | null>(null),
    [preparation, setPreparation] = useState<ContinuationDecision | null>(null);
  useEffect(() => {
    let live = true;
    void Promise.all([getQuestionReview(applicationId), getApplicationContinuation(applicationId)])
      .then(([a, p]) => {
        if (live) {
          setAnswers(a);
          setPreparation(p);
        }
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [applicationId]);
  return (
    <>
      <p>{answers ? `${answers.approved} saved approved answers` : "Checking saved answers…"}</p>
      <details>
        <summary>View saved answers and selected documents</summary>
        {answers?.items.map((q) => (
          <p key={q.externalId}>
            <strong>
              {q.questionText}
              {q.required ? "" : " (optional)"}
            </strong>
            <br />
            {q.state === "APPROVED"
              ? q.answerType === "BOOLEAN"
                ? q.answer === "true"
                  ? "Yes"
                  : q.answer === "false"
                    ? "No"
                    : q.answer
                : q.answer
              : q.state === "SKIPPED"
                ? "Intentionally skipped"
                : "Saved approval needs review; do not assume this answer is current."}
          </p>
        ))}
        <p>Selected in CareerOS — verify attachment completion on the employer application.</p>
        {preparation?.materials.map((m) => (
          <p key={m.type}>
            {m.id && m.ready ? (
              <a href={careerMaterialDownloadUrl(m.id)} download>
                {m.filename}
              </a>
            ) : (
              "Document selection needs review"
            )}
          </p>
        ))}
      </details>
    </>
  );
}

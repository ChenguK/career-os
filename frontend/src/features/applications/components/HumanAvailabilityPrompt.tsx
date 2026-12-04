import { useCallback, useEffect, useRef, useState } from "react";

type Kind = "CAPTCHA" | "QUESTION" | "REVIEW" | "MANUAL";
type Decision = "YES" | "SAVE_FOR_LATER" | "TIMEOUT";

const prompt: Record<Kind, string> = {
  CAPTCHA: "Are you there and available to complete a CAPTCHA?",
  QUESTION: "Are you there and available to answer a question?",
  REVIEW: "Are you there and available to review this application?",
  MANUAL: "Are you there and available to complete a manual application step?",
};

export default function HumanAvailabilityPrompt({
  kind,
  company,
  role,
  onDecision,
}: {
  kind: Kind;
  company?: string | null;
  role?: string | null;
  onDecision: (value: Decision) => void;
}) {
  const [seconds, setSeconds] = useState(10);
  const decided = useRef(false);
  const decide = useCallback(
    (value: Decision) => {
      if (decided.current) {
        return;
      }
      decided.current = true;
      onDecision(value);
    },
    [onDecision],
  );

  useEffect(() => {
    const timer = window.setInterval(() => setSeconds((value) => value - 1), 1000);
    const timeout = window.setTimeout(() => decide("TIMEOUT"), 10000);
    return () => {
      clearInterval(timer);
      clearTimeout(timeout);
    };
  }, [decide]);

  return (
    <section role="alertdialog" aria-labelledby="availability-heading">
      <h3 id="availability-heading">{prompt[kind]}</h3>
      {(company || role) && (
        <p>
          <strong>
            {company ?? "Application"}
            {role ? ` — ${role}` : ""}
          </strong>
        </p>
      )}
      <p>
        Action needed:{" "}
        {kind === "QUESTION"
          ? "Answer required application questions"
          : kind === "REVIEW"
            ? "Review the prepared application"
            : kind === "CAPTCHA"
              ? "Complete the provider challenge"
              : "Complete the manual application step"}
        .
      </p>
      <p>{Math.max(0, seconds)} seconds</p>
      <button className="primary-action" onClick={() => decide("YES")}>
        Yes
      </button>
      <p>Not available now?</p>
      <button onClick={() => decide("SAVE_FOR_LATER")}>Save for Later</button>
    </section>
  );
}

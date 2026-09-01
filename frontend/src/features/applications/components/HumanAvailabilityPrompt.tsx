import { useCallback, useEffect, useRef, useState } from "react";

type Kind = "CAPTCHA" | "QUESTION" | "REVIEW" | "MANUAL";
type Decision = "YES" | "SAVE_FOR_LATER" | "TIMEOUT";

const prompt: Record<Kind, string> = {
  CAPTCHA: "Are you there and available to complete a CAPTCHA?",
  QUESTION: "Are you there and available to answer a question?",
  REVIEW: "Are you there and available to review this application?",
  MANUAL: "Are you there and available to complete a manual application step?",
};

export default function HumanAvailabilityPrompt({ kind, onDecision }: {
  kind: Kind;
  onDecision: (value: Decision) => void;
}) {
  const [seconds, setSeconds] = useState(10);
  const decided = useRef(false);
  const decide = useCallback((value: Decision) => {
    if (decided.current) return;
    decided.current = true;
    onDecision(value);
  }, [onDecision]);

  useEffect(() => {
    const timer = window.setInterval(() => setSeconds(value => value - 1), 1000);
    const timeout = window.setTimeout(() => decide("TIMEOUT"), 10000);
    return () => {
      clearInterval(timer);
      clearTimeout(timeout);
    };
  }, [decide]);

  return <section role="alertdialog" aria-labelledby="availability-heading">
    <h2 id="availability-heading">{prompt[kind]}</h2>
    <p>{Math.max(0, seconds)} seconds</p>
    <button onClick={() => decide("YES")}>Yes</button>
    <button onClick={() => decide("SAVE_FOR_LATER")}>Save for Later</button>
  </section>;
}

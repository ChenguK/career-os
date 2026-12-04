import { useState } from "react";

interface SubmissionRecoveryProps {
  boundaryId: number;
  preparedAnswerCount: number;
  materialAttached: boolean;
  browserActive: boolean;
  launching: boolean;
  reportingOutcome: boolean;
  confirmingRetry: boolean;
  returnAt: string | null;
  editingHold: boolean;
  status: string;
  error: string;
  onConfirm: () => void;
  onRetry: () => void;
  onRetryDialog: (open: boolean) => void;
  onHold: (hours: number) => void;
  onEditHold: () => void;
  onFocus: () => void;
}

export default function SubmissionRecoveryPanel({
  boundaryId,
  preparedAnswerCount,
  materialAttached,
  browserActive,
  launching,
  reportingOutcome,
  confirmingRetry,
  returnAt,
  editingHold,
  status,
  error,
  onConfirm,
  onRetry,
  onRetryDialog,
  onHold,
  onEditHold,
  onFocus,
}: SubmissionRecoveryProps) {
  const [emailReceipt, setEmailReceipt] = useState<{
    boundaryId: number;
    choice: "YES" | "NO" | "UNCHECKED";
  } | null>(null);
  const [holdHours, setHoldHours] = useState(24);
  const choice = emailReceipt?.boundaryId === boundaryId ? emailReceipt.choice : null;
  return (
    <section aria-label="Submission confirmation needed">
      <h3>Submission confirmation needed</h3>
      <p>CareerOS couldn't verify that your application was received.</p>
      <fieldset disabled={reportingOutcome}>
        <legend>Did you receive a confirmation email from the employer?</legend>
        {(
          [
            ["YES", "Yes, I received a confirmation email."],
            ["NO", "No, I haven't received one."],
            ["UNCHECKED", "I haven't checked yet."],
          ] as const
        ).map(([value, label]) => (
          <label key={value}>
            <input
              type="radio"
              name="submission-confirmation-email"
              checked={choice === value}
              onChange={() => setEmailReceipt({ boundaryId: boundaryId, choice: value })}
            />
            {label}
          </label>
        ))}
      </fieldset>
      {choice === "YES" && (
        <>
          <p>
            Check that the email confirms receipt for this employer and role before marking this
            application Applied.
          </p>
          <button
            className="primary-action"
            type="button"
            disabled={reportingOutcome}
            onClick={() => void onConfirm()}
          >
            Mark Applied
          </button>
        </>
      )}
      {(choice === "NO" || choice === "UNCHECKED") && (
        <p>Check the employer's confirmation or application status before submitting again.</p>
      )}
      {confirmingRetry ? (
        <section aria-label="Duplicate submission risk">
          <p>
            CareerOS couldn't confirm whether your previous application was received. Submitting
            again could create a duplicate application. Would you like CareerOS to prepare another
            attempt?
          </p>
          <button type="button" disabled={reportingOutcome} onClick={() => void onRetry()}>
            Prepare Another Attempt
          </button>
          <button type="button" disabled={reportingOutcome} onClick={() => onRetryDialog(false)}>
            Cancel
          </button>
        </section>
      ) : (
        <button type="button" disabled={reportingOutcome} onClick={() => onRetryDialog(true)}>
          Try Submitting Again
        </button>
      )}
      {returnAt && (
        <p role="status">Application on hold until {new Date(returnAt).toLocaleString()}.</p>
      )}
      <button type="button" disabled={reportingOutcome} onClick={onEditHold}>
        {returnAt ? "Change Hold" : "Hold Application"}
      </button>
      {returnAt && (
        <button type="button" disabled={reportingOutcome} onClick={() => void onHold(0)}>
          Cancel Hold
        </button>
      )}
      {editingHold && (
        <fieldset disabled={reportingOutcome}>
          <legend>
            How long would you like to hold this application before CareerOS reminds you to check it
            again?
          </legend>
          <label>
            Return to Needs You after
            <select
              value={holdHours}
              onChange={(event) => setHoldHours(Number(event.target.value))}
            >
              {[
                [1, "1 hour"],
                [3, "3 hours"],
                [6, "6 hours"],
                [12, "12 hours"],
                [24, "1 day"],
                [48, "2 days"],
                [72, "3 days"],
                [168, "7 days"],
              ].map(([hours, label]) => (
                <option key={hours} value={hours}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <button type="button" onClick={() => void onHold(holdHours)}>
            Save Hold
          </button>
        </fieldset>
      )}
      {browserActive && (
        <button type="button" disabled={launching} onClick={() => void onFocus()}>
          Open Employer Application
        </button>
      )}
      <details>
        <summary>Review completed application details</summary>
        <p>{preparedAnswerCount} prepared answers</p>
        {materialAttached && <p>Cover letter attached</p>}
      </details>
      {status && <p role="status">{status}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}

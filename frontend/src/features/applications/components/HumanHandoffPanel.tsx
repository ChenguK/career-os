export interface HumanHandoff {
  explanation: string;
  checklist: readonly string[];
  completionTimer: null;
  browserActive: boolean;
  finalReview: boolean;
}
export default function HumanHandoffPanel({
  request,
  onContinue,
  onSaveForLater,
}: {
  request: HumanHandoff;
  onContinue: () => void;
  onSaveForLater?: () => void;
}) {
  return (
    <section role="dialog" aria-labelledby="human-handoff-heading" className="human-handoff">
      <h3 id="human-handoff-heading">Action needed in the open application</h3>
      <p>{request.explanation}</p>
      {request.finalReview && (
        <p>
          <strong>CareerOS has prepared the application. Nothing has been submitted.</strong>
        </p>
      )}
      <ul>
        {request.checklist.map((item) => (
          <li key={item}>{item}</li>
        ))}
      </ul>
      <p>
        This accepted task is untimed. The browser stays open until you hand it back or save it for
        later.
      </p>
      {onSaveForLater && (
        <button type="button" onClick={onSaveForLater}>
          Save for Later
        </button>
      )}
      <div>
        <button className="primary-action" type="button" onClick={onContinue}>
          I’m Done — Hand Back to CareerOS
        </button>
      </div>
    </section>
  );
}

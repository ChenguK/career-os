import { useEffect, useState } from "react";
import { getApplicationTimeline, type ApplicationHistoryItem } from "../api/applicationsApi";
const formatTime = (value: string) =>
  new Intl.DateTimeFormat(undefined, {
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
  }).format(new Date(value));
export default function ApplicationHistoryDrawer({ applicationId }: { applicationId: number }) {
  const [items, setItems] = useState<ApplicationHistoryItem[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    getApplicationTimeline(applicationId)
      .then((value) => {
        if (active) {
          setItems(value);
        }
      })
      .catch((caught) => {
        if (active) {
          setError(
            caught instanceof Error ? caught.message : "Application history could not be loaded.",
          );
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId]);
  if (error) {
    return (
      <div className="application-history" role="alert">
        {error}
      </div>
    );
  }
  if (items === null) {
    return (
      <div className="application-history" role="status">
        Loading application history…
      </div>
    );
  }
  return (
    <section className="application-history" aria-label="Application history">
      <h3>Application History</h3>
      {items.length === 0 ? (
        <p>No application activity is available yet.</p>
      ) : (
        <ol>
          {items.map((item) => (
            <li key={item.id}>
              <time dateTime={item.timestamp} title={new Date(item.timestamp).toISOString()}>
                {formatTime(item.timestamp)}
              </time>
              <span aria-hidden="true"> • </span>
              <span>{item.message}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

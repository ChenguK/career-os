import { presentExecutionActivity } from "./needsYouPresentation";
import { trackerStatus } from "./applicationPresentation";
import { Fragment, useState } from "react";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import ApplicationHistoryDrawer from "./ApplicationHistoryDrawer";
interface Props {
  rows: ApplicationTrackerRow[];
  deletingId: number | null;
  onEdit: (row: ApplicationTrackerRow) => void;
  onDelete: (row: ApplicationTrackerRow) => Promise<void>;
  onAddApplication: (id: number) => void;
  onMarkApplied: (row: ApplicationTrackerRow) => void;
  onProgress?: (row: ApplicationTrackerRow) => void;
  onHumanReview?: (row: ApplicationTrackerRow) => void;
  selectedIds?: Set<number>;
  onSelectionChange?: (ids: Set<number>) => void;
  busyApplicationIds?: Set<number>;
}
function locked(row: ApplicationTrackerRow) {
  return row.lockState === "SUBMITTED" || row.lockState === "ARCHIVED";
}
export default function ApplicationList({
  rows,
  deletingId,
  onEdit,
  onDelete,
  onAddApplication,
  onMarkApplied,
  onHumanReview,
  onProgress,
  selectedIds = new Set(),
  onSelectionChange,
  busyApplicationIds = new Set(),
}: Props) {
  const [expanded, setExpanded] = useState<Set<number>>(new Set());
  const eligible = (row: ApplicationTrackerRow) =>
    !locked(row) && row.status !== "CLOSED" && !busyApplicationIds.has(row.applicationId!);
  const selectable = rows.filter((r) => r.applicationId !== null && eligible(r));
  if (!rows.length) {
    return <p>No tracked jobs found.</p>;
  }
  return (
    <section aria-labelledby="application-list-heading">
      <h2 id="application-list-heading">Applications</h2>
      <div className="application-table-container">
        <table
          className={
            "application-table " + (onSelectionChange ? "application-table--selectable" : "")
          }
        >
          <colgroup>
            {onSelectionChange && <col className="tracker-col-control" />}
            <col className="tracker-col-control" />
            <col className="tracker-col-position" />
            <col className="tracker-col-company" />
            <col className="tracker-col-location" />
            <col className="tracker-col-status" />
            <col className="tracker-col-actions" />
          </colgroup>
          <thead>
            <tr>
              {onSelectionChange && (
                <th scope="col">
                  <input
                    type="checkbox"
                    aria-label="Select all visible applications"
                    checked={
                      selectable.length > 0 &&
                      selectable.every((r) => selectedIds.has(r.applicationId!))
                    }
                    onChange={(e) => {
                      const next = new Set(selectedIds);
                      selectable.forEach((r) => {
                        if (e.target.checked) {
                          next.add(r.applicationId!);
                        } else {
                          next.delete(r.applicationId!);
                        }
                      });
                      onSelectionChange(next);
                    }}
                  />
                </th>
              )}
              <th scope="col">
                <span className="visually-hidden">History</span>
              </th>
              <th scope="col">Position</th>
              <th scope="col">Company</th>
              <th scope="col">Location</th>
              <th scope="col">Status</th>
              <th scope="col">Actions</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => {
              const status = trackerStatus(row);
              const hasApp = row.applicationId !== null;
              const open = hasApp && expanded.has(row.applicationId!);
              return (
                <Fragment key={row.jobOpportunityId}>
                  <tr>
                    {onSelectionChange && (
                      <td>
                        {hasApp ? (
                          <input
                            type="checkbox"
                            aria-label={"Select " + row.positionTitle + " for batch"}
                            disabled={!eligible(row)}
                            checked={eligible(row) && selectedIds.has(row.applicationId!)}
                            onChange={(e) => {
                              const next = new Set(selectedIds);
                              if (e.target.checked) {
                                next.add(row.applicationId!);
                              } else {
                                next.delete(row.applicationId!);
                              }
                              onSelectionChange(next);
                            }}
                          />
                        ) : (
                          "—"
                        )}
                      </td>
                    )}
                    <td>
                      {hasApp ? (
                        <button
                          type="button"
                          className="tracker-history-toggle"
                          aria-expanded={open}
                          aria-label={
                            (open ? "Collapse" : "Expand") + " history for " + row.positionTitle
                          }
                          onClick={() =>
                            setExpanded((current) => {
                              const next = new Set(current);
                              if (open) {
                                next.delete(row.applicationId!);
                              } else {
                                next.add(row.applicationId!);
                              }
                              return next;
                            })
                          }
                        >
                          {open ? "⌄" : "›"}
                        </button>
                      ) : (
                        "—"
                      )}
                    </td>
                    <th scope="row" data-label="Position">
                      <span className="application-table__truncate" title={row.positionTitle}>
                        {row.applicationUrl ? (
                          <a href={row.applicationUrl} target="_blank" rel="noopener noreferrer">
                            {row.positionTitle}
                          </a>
                        ) : (
                          row.positionTitle
                        )}
                      </span>
                    </th>
                    <td data-label="Company">
                      <span className="application-table__truncate">{row.companyName ?? "—"}</span>
                    </td>
                    <td data-label="Location">
                      <span className="application-table__truncate">
                        {row.location ?? (row.remoteType === "REMOTE" ? "Remote" : "—")}
                      </span>
                    </td>
                    <td data-label="Status">
                      {status.action === "progress" ? (
                        <button
                          type="button"
                          className="tracker-link"
                          onClick={() => (onProgress ?? onEdit)(row)}
                        >
                          {status.label}
                        </button>
                      ) : (status.action === "controller" || status.action === "activity") &&
                        onHumanReview &&
                        row.applicationId !== null ? (
                        <button
                          type="button"
                          className="tracker-link"
                          onClick={() => {
                            if (
                              status.action === "controller" ||
                              !presentExecutionActivity(row.applicationId!, "USER_CLICK")
                            ) {
                              onHumanReview(row);
                            }
                          }}
                        >
                          {status.label}
                        </button>
                      ) : (
                        status.label
                      )}
                    </td>
                    <td data-label="Actions">
                      <div className="application-table__actions">
                        <button
                          type="button"
                          title="Edit"
                          aria-label={
                            "Edit " + (hasApp ? "application" : "job") + " for " + row.positionTitle
                          }
                          onClick={() => onEdit(row)}
                        >
                          <ActionIcon kind="edit" />
                        </button>
                        {hasApp &&
                          row.lockState === "NOT_SUBMITTED" &&
                          (row.status === "SAVED" || row.status === "PREPARING") && (
                            <button
                              type="button"
                              title="Mark Applied"
                              aria-label={"Mark " + row.positionTitle + " as applied"}
                              onClick={() => onMarkApplied(row)}
                            >
                              <ActionIcon kind="applied" />
                            </button>
                          )}
                        {hasApp ? (
                          <button
                            type="button"
                            title="Delete"
                            aria-label={"Delete application for " + row.positionTitle}
                            disabled={deletingId === row.applicationId}
                            onClick={() => void onDelete(row)}
                          >
                            {deletingId === row.applicationId ? "…" : <ActionIcon kind="delete" />}
                          </button>
                        ) : (
                          <>
                            <button
                              type="button"
                              title="Add application"
                              aria-label={"Add application for " + row.positionTitle}
                              onClick={() => onAddApplication(row.jobOpportunityId)}
                            >
                              +
                            </button>
                            <button
                              type="button"
                              title="Delete"
                              aria-label={"Delete tracked job for " + row.positionTitle}
                              disabled={deletingId === -row.jobOpportunityId}
                              onClick={() => void onDelete(row)}
                            >
                              <ActionIcon kind="delete" />
                            </button>
                          </>
                        )}
                      </div>
                    </td>
                  </tr>
                  {open && (
                    <tr className="application-history-row">
                      <td colSpan={onSelectionChange ? 7 : 6}>
                        <dl>
                          {(row.importedAt ?? row.applicationCreatedAt) && (
                            <>
                              <dt>{row.importedAt ? "Date Imported" : "Date Created"}</dt>
                              <dd>
                                {new Date(
                                  (row.importedAt ?? row.applicationCreatedAt)!,
                                ).toLocaleDateString()}
                              </dd>
                            </>
                          )}
                          {row.applicationDate &&
                            row.status !== "SAVED" &&
                            row.status !== "PREPARING" && (
                              <>
                                <dt>Date Applied</dt>
                                <dd>{row.applicationDate}</dd>
                              </>
                            )}
                          {row.statusDate && (
                            <>
                              <dt>Status Changed</dt>
                              <dd>{new Date(row.statusDate).toLocaleDateString()}</dd>
                            </>
                          )}
                          {row.followUpDate && (
                            <>
                              <dt>Follow up</dt>
                              <dd>{row.followUpDate}</dd>
                            </>
                          )}
                          {row.recruiterEmail &&
                            /^[^\s@<>:]+@[^\s@<>:]+\.[^\s@<>:]+$/.test(row.recruiterEmail) && (
                              <>
                                <dt>Recruiter</dt>
                                <dd>
                                  <a href={"mailto:" + encodeURIComponent(row.recruiterEmail)}>
                                    Email recruiter
                                  </a>
                                </dd>
                              </>
                            )}
                        </dl>
                        <ApplicationHistoryDrawer applicationId={row.applicationId!} />
                      </td>
                    </tr>
                  )}
                </Fragment>
              );
            })}
          </tbody>
        </table>
      </div>
    </section>
  );
}
function ActionIcon({ kind }: { kind: "edit" | "applied" | "delete" }) {
  return (
    <svg
      aria-hidden="true"
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {kind === "edit" ? (
        <>
          <path d="m15 5 4 4M4 20l4-1L20 7a2.8 2.8 0 0 0-4-4L4 15z" />
        </>
      ) : kind === "applied" ? (
        <path d="m4 12 5 5L20 6" />
      ) : (
        <>
          <path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 10v7M14 10v7" />
        </>
      )}
    </svg>
  );
}

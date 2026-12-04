import MissingApplicationDetails from "./MissingApplicationDetails";
import {
  useEffect,
  useEffectEvent,
  useImperativeHandle,
  useRef,
  useState,
  type ReactNode,
  type Ref,
} from "react";
import { apiRequest } from "../../../shared/api/apiClient";
import JobForm from "../../jobs/components/JobForm";
import type { UrlIntakeResult } from "./AddJobByUrl";
import type { IntakeStatus } from "./JobIntakePanel";
import JobIntakePanel from "./JobIntakePanel";
import {
  extractApplication,
  observedDraft,
  missingDetails,
  salaryFields,
  type IntakeDraft,
} from "./applicationIntake";

const methods = ["Paste Details", "Paste URL", "Enter Manually"] as const;
type Method = (typeof methods)[number];
export type AddApplicationDrawerHandle = { openManual: () => void; close: () => void };
export default function AddApplicationDrawer({
  onSaved,
  ref,
  manualContent,
}: {
  onSaved: (result: UrlIntakeResult) => Promise<void>;
  ref?: Ref<AddApplicationDrawerHandle>;
  manualContent?: ReactNode;
}) {
  const dialog = useRef<HTMLDialogElement>(null),
    trigger = useRef<HTMLButtonElement>(null),
    saving = useRef(false);
  const recovery = new URLSearchParams(window.location.search);
  const recoverPasted = useRef(recovery.get("method") === "details");
  const [open, setOpen] = useState(() => recovery.get("addApplication") === "url"),
    [method, setMethod] = useState<Method>(() =>
      recovery.get("addApplication") === "url" ? "Paste URL" : "Paste Details",
    );
  const [text, setText] = useState(""),
    [url, setUrl] = useState(""),
    [manualCompany, setManualCompany] = useState("");
  const [manualMounted, setManualMounted] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const [drafts, setDrafts] = useState<Partial<Record<Method, IntakeDraft>>>({});
  const [missing, setMissing] = useState<Partial<Record<Method, string[]>>>({});
  const draft = drafts[method] ?? null,
    questions = missing[method] ?? [];
  function setDraft(value: IntakeDraft | null) {
    setDrafts((current) => ({ ...current, [method]: value ?? undefined }));
  }
  function setQuestions(value: string[] | ((current: string[]) => string[])) {
    setMissing((current) => ({
      ...current,
      [method]: typeof value === "function" ? value(current[method] ?? []) : value,
    }));
  }
  const [candidates, setCandidates] = useState<NonNullable<UrlIntakeResult["candidates"]>>([]),
    [selectedCandidate, setSelectedCandidate] = useState("");
  const [capturedSessionId, setCapturedSessionId] = useState<string | null>(null);
  const [sessionId, setSessionId] = useState<string | null>(() => {
      const id = recovery.get("intakeId");
      return id && /^[a-zA-Z0-9-]{1,100}$/.test(id) ? id : null;
    }),
    [restriction, setRestriction] = useState("");
  useEffect(() => {
    if (open) {
      if (dialog.current?.showModal) {
        dialog.current.showModal();
      } else {
        dialog.current?.setAttribute("open", "");
      }
    } else {
      dialog.current?.close?.();
      dialog.current?.removeAttribute("open");
    }
  }, [open]);
  function close() {
    if (!saving.current) {
      dialog.current?.close?.();
      setOpen(false);
      trigger.current?.focus();
    }
  }
  useImperativeHandle(ref, () => ({
    openManual() {
      setMethod("Enter Manually");
      setManualMounted(true);
      setOpen(true);
    },
    close,
  }));
  async function saved(result: UrlIntakeResult) {
    await onSaved(result);
    dialog.current?.close?.();
    setOpen(false);
    setText("");
    setUrl("");
    setDrafts({});
    setMissing({});
    setSessionId(null);
    setCapturedSessionId(null);
    setCandidates([]);
    setSelectedCandidate("");
    setRestriction("");
    setManualMounted(false);
    setManualCompany("");
    setMethod("Paste Details");
    trigger.current?.focus();
  }
  async function persist(value: IntakeDraft, distinctOpportunity = false) {
    setDraft(value);
    const body = {
      companyName: value.company,
      input: value.input,
      ...(distinctOpportunity ? { distinctOpportunity: true } : {}),
    };
    const result =
      capturedSessionId && method !== "Enter Manually" && value.input.applicationUrl
        ? (
            await apiRequest<IntakeStatus>(
              `/api/jobs/url-intake/sessions/${capturedSessionId}/approve`,
              {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ ...body, approved: true }),
              },
            )
          ).result
        : await apiRequest<UrlIntakeResult>("/api/jobs/url-intake/details", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(body),
          });
    if (!result) {
      throw new Error("The application could not be saved. Your input is preserved.");
    }
    if (!result.job) {
      if (result.candidates?.length) {
        setCandidates(result.candidates);
        setQuestions([]);
        throw new Error(result.message);
      }
      if (result.state === "AMBIGUOUS_DUPLICATE") {
        setQuestions((current) => [...new Set([...current, "url"])]);
      }
      throw new Error(result.message);
    }
    await saved(result);
    return result.job;
  }
  async function resolve(value: IntakeDraft) {
    setDraft(value);
    const missing = missingDetails(value);
    setQuestions(missing);
    if (!missing.length) {
      await persist(value);
    }
  }
  async function run(work: () => Promise<void>) {
    if (saving.current) {
      return;
    }
    saving.current = true;
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (e) {
      setError(
        e instanceof Error
          ? e.message
          : "The application could not be saved. Your input is preserved.",
      );
    } finally {
      saving.current = false;
      setBusy(false);
    }
  }
  async function acceptResult(result: UrlIntakeResult) {
    if (result.candidates?.length) {
      setCandidates(result.candidates);
      setQuestions([]);
      return;
    }
    if (result.job) {
      await saved(result);
      return;
    }
    if (
      result.state === "REVIEW_REQUIRED" ||
      result.state === "DISCOVERED" ||
      (result.state === "INFORMATION_INCOMPLETE" &&
        result.preview &&
        Object.keys(result.preview).length > 0)
    ) {
      await resolve(observedDraft(result, url));
    } else {
      if (result.preview && Object.keys(result.preview).length) {
        setDraft(observedDraft(result, url));
      }
      setRestriction(result.message || "We couldn't read this page.");
    }
  }
  const receiveSession = useEffectEvent(async (status: IntakeStatus) => {
    if (!url) {
      setUrl(status.url);
    }
    if (status.result?.preview && Object.keys(status.result.preview).length) {
      setCapturedSessionId(status.sessionId);
      if (!draft) {
        setDraft(observedDraft(status.result, status.url));
      }
    }
    if (recoverPasted.current) {
      recoverPasted.current = false;
      const value = status.result ? observedDraft(status.result, status.url) : null;
      setMethod("Paste Details");
      setSessionId(null);
      setText(value?.input.jobDescription ?? "");
      if (value) {
        setDrafts((current) => ({ ...current, "Paste Details": value }));
      }
      return;
    }
    if (
      status.result?.job ||
      (!status.active &&
        (status.result?.state === "REVIEW_REQUIRED" ||
          (status.result?.state === "INFORMATION_INCOMPLETE" &&
            status.result.preview &&
            Object.keys(status.result.preview).length > 0)))
    ) {
      setSessionId(null);
      await run(() => acceptResult(status.result!));
    } else if (!status.active) {
      setSessionId(null);
      if (status.result?.preview) {
        setDraft(observedDraft(status.result, status.url));
      }
      setRestriction("We couldn't read this page.");
    }
  });
  useEffect(() => {
    if (!open || !sessionId || method !== "Paste URL") {
      return;
    }
    let live = true,
      pending = false;
    const poll = async () => {
      if (pending) {
        return;
      }
      pending = true;
      try {
        const status = await apiRequest<IntakeStatus>(`/api/jobs/url-intake/sessions/${sessionId}`);
        if (!live) {
          return;
        }
        await receiveSession(status);
      } catch (e) {
        if (live) {
          setError(e instanceof Error ? e.message : "The saved intake could not be checked.");
        }
      } finally {
        pending = false;
      }
    };
    void poll();
    const timer = setInterval(() => void poll(), 1500);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, [open, sessionId, method]);
  function pasteFallback() {
    if (draft) {
      setDrafts((current) => ({ ...current, "Paste Details": current["Paste Details"] ?? draft }));
    }
    setMethod("Paste Details");
    setRestriction("");
    if (draft?.input.jobDescription && !text) {
      setText(draft.input.jobDescription);
    }
  }
  return (
    <>
      <button ref={trigger} type="button" onClick={() => setOpen(true)}>
        Add Application
      </button>
      <dialog
        ref={dialog}
        className="add-application-drawer"
        aria-labelledby="add-application-title"
        onKeyDown={(event) => {
          if (event.key !== "Tab") {
            return;
          }
          const controls = [
            ...event.currentTarget.querySelectorAll<HTMLElement>(
              "button,input,select,textarea,a[href],[tabindex]",
            ),
          ].filter(
            (element) =>
              element.tabIndex >= 0 &&
              !element.matches(":disabled") &&
              !element.closest("[hidden]") &&
              getComputedStyle(element).display !== "none" &&
              getComputedStyle(element).visibility !== "hidden",
          );
          const first = controls[0],
            last = controls.at(-1);
          if (event.shiftKey && document.activeElement === first) {
            event.preventDefault();
            last?.focus();
          } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault();
            first?.focus();
          }
        }}
        onCancel={(e) => {
          e.preventDefault();
          close();
        }}
      >
        <header>
          <h2 id="add-application-title">Add Application</h2>
          <button type="button" disabled={busy} onClick={close}>
            Close
          </button>
        </header>
        <div role="group" aria-label="Application entry method">
          {methods.map((name) => (
            <button
              type="button"
              key={name}
              aria-pressed={method === name}
              disabled={busy}
              onClick={() => {
                setMethod(name);
                if (name === "Enter Manually") {
                  setManualMounted(true);
                }
              }}
            >
              {name}
            </button>
          ))}
        </div>
        <div
          hidden={
            method !== "Paste Details" || (!!draft && questions.length > 0) || candidates.length > 0
          }
        >
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void run(async () => {
                const value = extractApplication(text, url);
                const sameOpportunity =
                  draft &&
                  (!!value.company ||
                    !!value.input.positionTitle ||
                    draft.input.source === "Applicant-reviewed URL intake") &&
                  (!value.company ||
                    !draft.company ||
                    value.company.toLowerCase() === draft.company.toLowerCase()) &&
                  (!value.input.positionTitle ||
                    !draft.input.positionTitle ||
                    value.input.positionTitle.toLowerCase() ===
                      draft.input.positionTitle.toLowerCase());
                if (sameOpportunity) {
                  if (draft?.company && !value.company) {
                    value.company = draft.company;
                  }
                  if (draft && !value.input.positionTitle) {
                    value.input.positionTitle = draft.input.positionTitle;
                  }
                  if (draft && !value.input.location) {
                    value.input.location = draft.input.location;
                  }
                  if (draft?.salaryAnswered && !value.salaryAnswered) {
                    value.salary = draft.salary;
                    value.salaryAnswered = true;
                    Object.assign(value.input, salaryFields(draft.salary));
                  }
                  if (draft?.arrangementAnswered && !value.arrangementAnswered) {
                    value.arrangementAnswered = true;
                    value.input.remoteType = draft.input.remoteType;
                  }
                }
                await resolve(value);
              });
            }}
          >
            <label>
              Paste the job description
              <textarea
                required
                maxLength={200000}
                value={text}
                onChange={(e) => setText(e.target.value)}
              />
            </label>
            <label>
              Original posting URL (optional)
              <input
                type="url"
                maxLength={1000}
                value={url}
                onChange={(e) => setUrl(e.target.value)}
              />
            </label>
            {!draft || !questions.length ? (
              <button disabled={busy} type="submit">
                Extract Application Details
              </button>
            ) : null}
          </form>
        </div>
        <div
          hidden={
            method !== "Paste URL" || (!!draft && questions.length > 0) || candidates.length > 0
          }
        >
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void run(async () => {
                setRestriction("");
                const result = await apiRequest<UrlIntakeResult | IntakeStatus>(
                  "/api/jobs/url-intake",
                  {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ url, collectOnly: true }),
                  },
                );
                if ("sessionId" in result) {
                  setSessionId(result.sessionId);
                } else {
                  await acceptResult(result);
                }
              });
            }}
          >
            <label>
              Job posting or application URL
              <input
                required
                type="url"
                maxLength={1000}
                value={url}
                onChange={(e) => setUrl(e.target.value)}
              />
            </label>
            {!draft || !questions.length ? (
              <button type="submit" disabled={busy || !!sessionId}>
                Extract Application Details
              </button>
            ) : null}
          </form>
          {restriction && (
            <section>
              <h3>We couldn't read this page.</h3>
              <p>{restriction}</p>
              <p>You can paste the job description instead. Your original link is saved.</p>
              <button type="button" onClick={pasteFallback}>
                Paste Details
              </button>
            </section>
          )}
          {sessionId && <JobIntakePanel id={sessionId} onFallback={pasteFallback} collectionOnly />}
        </div>
        {candidates.length > 0 && (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (selectedCandidate === "new") {
                setCandidates([]);
                if (draft && !draft.input.applicationUrl) {
                  void run(async () => {
                    await persist(draft, true);
                  });
                } else {
                  if (draft) {
                    setQuestions(["url"]);
                  }
                  setError("Provide the unique posting URL for the different opportunity.");
                }
                return;
              }
              const candidate = candidates.find((c) => String(c.job.id) === selectedCandidate);
              if (!candidate) {
                setError("Choose the matching application or a different opportunity.");
                return;
              }
              void run(() =>
                saved({
                  state: "EXISTING_JOB_FOUND",
                  message: "Already in Tracker.",
                  job: candidate.job,
                  applicationId: candidate.applicationId,
                  provider: null,
                  postingUrl: candidate.job.applicationUrl,
                  sourceUrl: url,
                  observedAt: null,
                  missing: [],
                  eligibility: null,
                }),
              );
            }}
          >
            <label>
              Which application is already in Tracker?
              <select
                required
                value={selectedCandidate}
                onChange={(e) => setSelectedCandidate(e.target.value)}
              >
                <option value="">Choose</option>
                {candidates.map((c) => (
                  <option key={c.job.id} value={c.job.id}>
                    {c.job.companyName} — {c.job.positionTitle} — {c.status} —{" "}
                    {new Date(c.job.createdAt).toLocaleString()}
                  </option>
                ))}
                <option value="new">This is a different opportunity</option>
              </select>
            </label>
            <button type="submit" disabled={busy}>
              Continue
            </button>
          </form>
        )}
        {method !== "Enter Manually" && !candidates.length && draft && questions.length > 0 && (
          <>
            <MissingApplicationDetails
              draft={draft}
              questions={questions}
              busy={busy}
              setDraft={setDraft}
              onSubmit={(e) => {
                e.preventDefault();
                void run(async () => {
                  if (missingDetails(draft).length) {
                    throw new Error(
                      "Answer the remaining questions, or choose Not listed / Not specified.",
                    );
                  }
                  await persist(draft);
                });
              }}
            />
            {method === "Paste Details" && (
              <button type="button" disabled={busy} onClick={() => setQuestions([])}>
                Edit pasted text
              </button>
            )}
          </>
        )}
        <div hidden={method !== "Enter Manually" || candidates.length > 0}>
          {manualContent ??
            (manualMounted && (
              <JobForm
                heading="Application details"
                submitLabel="Save to Tracker"
                companies={[]}
                companyName={manualCompany}
                onCompanyNameChange={setManualCompany}
                onCancel={close}
                onSubmit={async (input) => {
                  if (saving.current) {
                    throw new Error("Saving is already in progress.");
                  }
                  saving.current = true;
                  setBusy(true);
                  try {
                    return await persist({
                      company: manualCompany,
                      input: {
                        ...input,
                        source: "Applicant-entered details",
                        notes: [
                          input.notes,
                          input.source ? `Applicant-entered source: ${input.source}` : "",
                        ]
                          .filter(Boolean)
                          .join("\n"),
                      },
                      salary: input.salaryNotes,
                      salaryAnswered: true,
                      arrangementAnswered: true,
                    });
                  } finally {
                    saving.current = false;
                    setBusy(false);
                  }
                }}
              />
            ))}
        </div>
        {busy && <p role="status">Extracting and saving application details…</p>}
        {error && <p role="alert">{error}</p>}
      </dialog>
    </>
  );
}

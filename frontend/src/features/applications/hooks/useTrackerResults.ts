import { useCallback, useEffect, useRef, useState, type SetStateAction } from "react";
import { getApplicationTracker } from "../api/applicationsApi";
import type {
  ApplicationTrackerPage,
  ApplicationTrackerQuery,
  ApplicationTrackerRow,
} from "../types/applicationTracker";

/** One owner for tracker responses. Filters and the requested page remain with page navigation. */
export function useTrackerResults(
  query: ApplicationTrackerQuery,
  revision: number,
  onPage: (page: number) => void,
  onError: (message: string) => void,
) {
  const [result, setResult] = useState<ApplicationTrackerPage | null>(null);
  const [isTrackerLoading, setLoading] = useState(true);
  const lifecycle = useRef({ generation: 0, mounted: false });
  useEffect(() => {
    const state = lifecycle.current;
    state.mounted = true;
    return () => {
      state.mounted = false;
      state.generation++;
    };
  }, []);
  const loadTracker = useCallback(
    async (requested: ApplicationTrackerQuery, clampAfterMutation = true) => {
      const state = lifecycle.current;
      const request = ++state.generation;
      setLoading(true);
      const current = () => state.mounted && request === state.generation;
      try {
        let page = await getApplicationTracker(requested);
        if (!current()) {
          return;
        }
        // Mutation refreshes may remove the final row; ordinary navigation preserves the returned page.
        if (clampAfterMutation && page.totalRows > 0 && page.page >= page.totalPages) {
          page = await getApplicationTracker({
            ...requested,
            page: Math.max(0, page.totalPages - 1),
          });
        }
        if (!current()) {
          return;
        }
        setResult(page);
        onPage(page.page);
      } catch (error) {
        if (current()) {
          onError(error instanceof Error ? error.message : "Tracker data could not be loaded.");
        }
      } finally {
        if (current()) {
          setLoading(false);
        }
      }
    },
    [onPage, onError],
  );
  useEffect(() => {
    const state = lifecycle.current;
    const timer = window.setTimeout(() => void loadTracker(query, false), 0);
    return () => {
      window.clearTimeout(timer);
      state.generation++;
    };
  }, [query, revision, loadTracker]);
  function setTrackerRows(update: SetStateAction<ApplicationTrackerRow[]>) {
    setResult((current) =>
      current
        ? { ...current, content: typeof update === "function" ? update(current.content) : update }
        : current,
    );
  }
  return {
    trackerRows: result?.content ?? [],
    trackerTotalRows: result?.totalRows ?? 0,
    trackerTotalPages: result?.totalPages ?? 0,
    isTrackerLoading,
    loadTracker,
    setTrackerRows,
  };
}

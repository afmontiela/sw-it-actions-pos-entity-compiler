import { configureStore } from "@reduxjs/toolkit";
import { describe, expect, it, vi, beforeEach } from "vitest";

import { apiSlice } from "@/api/apiSlice";
import { externalHealthReducer } from "@/features/externalHealth/externalHealthSlice";
import { realtimeReducer } from "@/features/realtime/realtimeSlice";
import { dispatchInvalidationsFor } from "../useRealtimeInvalidation";

/**
 * Isolated unit coverage of the mapping function — we don't exercise the hook itself
 * via `renderHook` because that would require pulling in `@testing-library/react-hooks`
 * (not installed) and a jsdom environment. The hook is a thin `useEffect` wrapper around
 * the singleton + this mapping function; the singleton is already covered by its own
 * suite, so verifying the mapping is sufficient.
 */

function createStore() {
  return configureStore({
    reducer: {
      [apiSlice.reducerPath]: apiSlice.reducer,
      realtime: realtimeReducer,
      externalHealth: externalHealthReducer,
    },
    middleware: (gdm) => gdm().concat(apiSlice.middleware),
  });
}

describe("useRealtimeInvalidation.dispatchInvalidationsFor", () => {
  let store: ReturnType<typeof createStore>;
  let dispatchSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    store = createStore();
    dispatchSpy = vi.spyOn(store, "dispatch");
  });

  function invalidateTagsAction(tags: unknown[]) {
    return apiSlice.util.invalidateTags(tags as never);
  }

  it("run.created invalidates the Run LIST tag", () => {
    dispatchInvalidationsFor({ type: "run.created", correlationId: "cid-1" }, store.dispatch);
    expect(dispatchSpy).toHaveBeenCalledWith(
      invalidateTagsAction([{ type: "Run", id: "LIST" }]),
    );
  });

  it("run.updated invalidates LIST + the specific run", () => {
    dispatchInvalidationsFor({ type: "run.updated", correlationId: "cid-9" }, store.dispatch);
    expect(dispatchSpy).toHaveBeenCalledWith(
      invalidateTagsAction([
        { type: "Run", id: "LIST" },
        { type: "Run", id: "cid-9" },
      ]),
    );
  });

  it("run.updated without correlationId falls back to LIST-only invalidation", () => {
    dispatchInvalidationsFor({ type: "run.updated" }, store.dispatch);
    expect(dispatchSpy).toHaveBeenCalledWith(
      invalidateTagsAction([{ type: "Run", id: "LIST" }]),
    );
  });

  it("item.updated with correlationId invalidates RunItems + Item", () => {
    dispatchInvalidationsFor(
      { type: "item.updated", fileName: "exrates-a.xml", correlationId: "cid-5" },
      store.dispatch,
    );
    expect(dispatchSpy).toHaveBeenCalledWith(
      invalidateTagsAction([
        { type: "RunItems", id: "cid-5" },
        { type: "Item", id: "exrates-a.xml" },
      ]),
    );
  });

  it("item.updated without correlationId only invalidates the Item tag", () => {
    dispatchInvalidationsFor({ type: "item.updated", fileName: "orphan.xml" }, store.dispatch);
    expect(dispatchSpy).toHaveBeenCalledWith(
      invalidateTagsAction([{ type: "Item", id: "orphan.xml" }]),
    );
  });

  it("item.updated without fileName is ignored (malformed frame)", () => {
    dispatchInvalidationsFor({ type: "item.updated", correlationId: "cid-x" }, store.dispatch);
    // The invalidate action must NOT be dispatched.
    const invalidateCall = dispatchSpy.mock.calls.find(
      (c) => (c[0] as { type?: string })?.type === "api/invalidateTags",
    );
    expect(invalidateCall).toBeUndefined();
  });

  it("error frame triggers no invalidation (and warns)", () => {
    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    dispatchInvalidationsFor(
      { type: "error", message: "unknown topic: zebras" },
      store.dispatch,
    );
    const invalidateCall = dispatchSpy.mock.calls.find(
      (c) => (c[0] as { type?: string })?.type === "api/invalidateTags",
    );
    expect(invalidateCall).toBeUndefined();
    expect(warnSpy).toHaveBeenCalled();
    warnSpy.mockRestore();
  });

  it("unknown type triggers no invalidation (and warns)", () => {
    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    dispatchInvalidationsFor({ type: "future.event" }, store.dispatch);
    const invalidateCall = dispatchSpy.mock.calls.find(
      (c) => (c[0] as { type?: string })?.type === "api/invalidateTags",
    );
    expect(invalidateCall).toBeUndefined();
    expect(warnSpy).toHaveBeenCalled();
    warnSpy.mockRestore();
  });

  // --- external-health -----------------------------------------------------------

  it("external-health.snapshot dispatches snapshotReceived with endpoints", () => {
    dispatchInvalidationsFor(
      {
        type: "external-health.snapshot",
        endpoints: [
          {
            name: "estate-manager",
            status: "UP",
            lastCheckedAt: "2026-10-15T10:00:00Z",
            changedAt: "2026-10-15T09:30:00Z",
          },
        ],
      },
      store.dispatch,
    );
    // State should now reflect the snapshot.
    expect(store.getState().externalHealth.endpoints["estate-manager"]).toEqual({
      name: "estate-manager",
      status: "UP",
      lastCheckedAt: "2026-10-15T10:00:00Z",
      changedAt: "2026-10-15T09:30:00Z",
    });
    expect(store.getState().externalHealth.receivedSnapshot).toBe(true);
  });

  it("external-health.snapshot with empty endpoints array flips the flag", () => {
    dispatchInvalidationsFor(
      { type: "external-health.snapshot", endpoints: [] },
      store.dispatch,
    );
    expect(store.getState().externalHealth.receivedSnapshot).toBe(true);
    expect(store.getState().externalHealth.endpoints).toEqual({});
  });

  it("external-health.snapshot without endpoints array is ignored", () => {
    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    dispatchInvalidationsFor({ type: "external-health.snapshot" }, store.dispatch);
    expect(store.getState().externalHealth.receivedSnapshot).toBe(false);
    expect(warnSpy).toHaveBeenCalled();
    warnSpy.mockRestore();
  });

  it("external-health.changed updates the slice", () => {
    // Pre-populate via a snapshot.
    dispatchInvalidationsFor(
      {
        type: "external-health.snapshot",
        endpoints: [
          { name: "estate-manager", status: "UP", lastCheckedAt: null, changedAt: null },
        ],
      },
      store.dispatch,
    );

    dispatchInvalidationsFor(
      {
        type: "external-health.changed",
        name: "estate-manager",
        status: "DOWN",
        lastCheckedAt: "2026-10-15T10:05:00Z",
        changedAt: "2026-10-15T10:05:00Z",
      },
      store.dispatch,
    );

    expect(store.getState().externalHealth.endpoints["estate-manager"]).toEqual({
      name: "estate-manager",
      status: "DOWN",
      lastCheckedAt: "2026-10-15T10:05:00Z",
      changedAt: "2026-10-15T10:05:00Z",
    });
  });

  it("external-health.changed without name/status is ignored (defensive)", () => {
    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    dispatchInvalidationsFor({ type: "external-health.changed" }, store.dispatch);
    expect(store.getState().externalHealth.endpoints).toEqual({});
    expect(warnSpy).toHaveBeenCalled();
    warnSpy.mockRestore();
  });
});

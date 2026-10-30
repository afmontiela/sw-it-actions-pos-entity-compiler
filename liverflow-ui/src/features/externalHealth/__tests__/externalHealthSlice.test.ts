import { configureStore } from "@reduxjs/toolkit";
import { describe, expect, it } from "vitest";
import {
  externalHealthReducer,
  reset,
  selectExternalEndpointList,
  selectExternalEndpoints,
  selectExternalHealth,
  selectHasReceivedExternalHealthSnapshot,
  snapshotReceived,
  statusChanged,
  type ExternalEndpoint,
} from "../externalHealthSlice";

function createStore() {
  return configureStore({
    reducer: { externalHealth: externalHealthReducer },
  });
}

const estateManagerUp: ExternalEndpoint = {
  name: "estate-manager",
  status: "UP",
  lastCheckedAt: "2026-10-15T10:00:00Z",
  changedAt: "2026-10-15T09:30:00Z",
};

const estateManagerDown: ExternalEndpoint = {
  name: "estate-manager",
  status: "DOWN",
  lastCheckedAt: "2026-10-15T10:05:00Z",
  changedAt: "2026-10-15T10:05:00Z",
};

describe("externalHealthSlice", () => {
  it("initial state is empty endpoints with receivedSnapshot=false", () => {
    const store = createStore();
    expect(selectExternalHealth(store.getState())).toEqual({
      endpoints: {},
      receivedSnapshot: false,
    });
  });

  it("snapshotReceived with 1 endpoint populates the map and flips the flag", () => {
    const store = createStore();
    store.dispatch(snapshotReceived([estateManagerUp]));

    expect(selectHasReceivedExternalHealthSnapshot(store.getState())).toBe(true);
    expect(selectExternalEndpoints(store.getState())).toEqual({
      "estate-manager": estateManagerUp,
    });
  });

  it("empty snapshot still flips receivedSnapshot=true (backend confirmed zero endpoints)", () => {
    const store = createStore();
    store.dispatch(snapshotReceived([]));

    expect(selectHasReceivedExternalHealthSnapshot(store.getState())).toBe(true);
    expect(selectExternalEndpoints(store.getState())).toEqual({});
  });

  it("snapshot REPLACES the map (does not merge)", () => {
    const store = createStore();
    const other: ExternalEndpoint = {
      name: "other-service",
      status: "UP",
      lastCheckedAt: "2026-10-15T10:00:00Z",
      changedAt: "2026-10-15T10:00:00Z",
    };

    store.dispatch(snapshotReceived([estateManagerUp, other]));
    expect(Object.keys(selectExternalEndpoints(store.getState()))).toEqual([
      "estate-manager",
      "other-service",
    ]);

    // Second snapshot only has `other-service` — `estate-manager` must disappear.
    store.dispatch(snapshotReceived([other]));
    expect(Object.keys(selectExternalEndpoints(store.getState()))).toEqual([
      "other-service",
    ]);
  });

  it("statusChanged updates an existing endpoint", () => {
    const store = createStore();
    store.dispatch(snapshotReceived([estateManagerUp]));

    store.dispatch(statusChanged(estateManagerDown));

    expect(selectExternalEndpoints(store.getState())).toEqual({
      "estate-manager": estateManagerDown,
    });
  });

  it("statusChanged on an unknown endpoint creates it (defensive)", () => {
    const store = createStore();
    // Simulate `.changed` arriving before `.snapshot` (shouldn't happen in practice but
    // we don't crash if it does — just insert the entry).
    store.dispatch(statusChanged(estateManagerDown));

    expect(selectExternalEndpoints(store.getState())).toEqual({
      "estate-manager": estateManagerDown,
    });
    // receivedSnapshot stays false — the snapshot hook will still fire when the WS catches up.
    expect(selectHasReceivedExternalHealthSnapshot(store.getState())).toBe(false);
  });

  it("reset() restores initial state", () => {
    const store = createStore();
    store.dispatch(snapshotReceived([estateManagerUp, estateManagerDown]));

    store.dispatch(reset());
    expect(selectExternalHealth(store.getState())).toEqual({
      endpoints: {},
      receivedSnapshot: false,
    });
  });

  it("selectExternalEndpointList sorts by name", () => {
    const store = createStore();
    const zeta: ExternalEndpoint = {
      name: "zeta",
      status: "UP",
      lastCheckedAt: null,
      changedAt: null,
    };
    const alpha: ExternalEndpoint = {
      name: "alpha",
      status: "DOWN",
      lastCheckedAt: null,
      changedAt: null,
    };
    store.dispatch(snapshotReceived([zeta, alpha]));

    const list = selectExternalEndpointList(store.getState());
    expect(list.map((e) => e.name)).toEqual(["alpha", "zeta"]);
  });
});

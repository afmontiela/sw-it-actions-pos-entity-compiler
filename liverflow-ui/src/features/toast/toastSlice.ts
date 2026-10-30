import { createSlice, nanoid, type PayloadAction } from "@reduxjs/toolkit";

export type ToastKind = "info" | "success" | "warning" | "error";

export interface Toast {
  id: string;
  kind: ToastKind;
  message: string;
  /** Optional label for the action button (e.g., "Reintentar"). */
  actionLabel?: string;
  /** Opaque identifier the component resolves back to a refetch handler. */
  actionId?: string;
  /** Milliseconds before auto-dismiss. 0 = sticky until dismissed. */
  autoDismissMs?: number;
  createdAt: number;
}

export interface ShowToastInput {
  kind: ToastKind;
  message: string;
  actionLabel?: string;
  actionId?: string;
  autoDismissMs?: number;
}

interface ToastsState {
  items: Toast[];
}

const initialState: ToastsState = { items: [] };

const toastsSlice = createSlice({
  name: "toasts",
  initialState,
  reducers: {
    showToast: {
      reducer: (state, action: PayloadAction<Toast>) => {
        state.items.push(action.payload);
      },
      prepare: (input: ShowToastInput) => ({
        payload: {
          id: nanoid(),
          createdAt: Date.now(),
          autoDismissMs: input.autoDismissMs ?? 5000,
          ...input,
        } satisfies Toast,
      }),
    },
    dismissToast: (state, action: PayloadAction<string>) => {
      state.items = state.items.filter((t) => t.id !== action.payload);
    },
    clearToasts: (state) => {
      state.items = [];
    },
  },
});

export const { showToast, dismissToast, clearToasts } = toastsSlice.actions;
export const toastReducer = toastsSlice.reducer;

// Selector
export const selectToasts = (state: { toasts: ToastsState }) =>
  state.toasts.items;

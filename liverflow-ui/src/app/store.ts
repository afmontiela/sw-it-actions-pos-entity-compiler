import { configureStore } from "@reduxjs/toolkit";
import { setupListeners } from "@reduxjs/toolkit/query";
import { apiSlice } from "@/api/apiSlice";
import { entityCompilerApi } from "@/api/entityCompiler";
import { externalHealthReducer } from "@/features/externalHealth/externalHealthSlice";
import { realtimeReducer } from "@/features/realtime/realtimeSlice";
import { toastReducer } from "@/features/toast/toastSlice";

export const store = configureStore({
  reducer: {
    [apiSlice.reducerPath]: apiSlice.reducer,
    [entityCompilerApi.reducerPath]: entityCompilerApi.reducer,
    toasts: toastReducer,
    realtime: realtimeReducer,
    externalHealth: externalHealthReducer,
  },
  middleware: (getDefaultMiddleware) =>
    getDefaultMiddleware()
      .concat(apiSlice.middleware)
      .concat(entityCompilerApi.middleware),
});

/**
 * Habilita refetchOnFocus / refetchOnReconnect de RTK Query.
 * Sin esto, los flags de `pollingOptions()` son no-ops.
 */
setupListeners(store.dispatch);

export type RootState = ReturnType<typeof store.getState>;
export type AppDispatch = typeof store.dispatch;

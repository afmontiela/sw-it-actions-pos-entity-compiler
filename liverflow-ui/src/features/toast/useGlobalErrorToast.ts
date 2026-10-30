import { useEffect, useRef } from "react";
import { useDispatch } from "react-redux";
import { nanoid } from "@reduxjs/toolkit";
import type { AppDispatch } from "@/app/store";
import {
  extractErrorMessage,
  isNetworkError,
  isServerError,
} from "@/api/apiSlice";
import { showToast } from "./toastSlice";
import {
  registerRetryHandler,
  unregisterRetryHandler,
} from "./retryRegistry";

interface Options {
  /** Función `refetch` del hook de RTK Query (expuesta por el componente). */
  refetch: () => void;
  /** Error actual del hook de RTK Query. Puede ser `undefined`. */
  error: unknown;
  /** Flag `isError` del hook. */
  isError: boolean;
}

/**
 * Observa el estado de un `useGetXxxQuery` y dispara un Toast global cuando:
 *   - error.status es >= 500 (INTERNAL_ERROR del backend).
 *   - error.status === "FETCH_ERROR"/"TIMEOUT_ERROR" (red / backend caído).
 *
 * No dispara para 400 (que ya se muestra como banner inline por los componentes)
 * ni para 404 (que se muestra como pantalla not-found por los detalles).
 *
 * Expone un botón "Reintentar" que invoca `refetch()` del componente consumidor.
 * El `actionId` del Toast se registra en el `retryRegistry` para que el click
 * del botón pueda resolverlo (los callbacks no son serializables en Redux).
 */
export function useGlobalErrorToast({ refetch, error, isError }: Options) {
  const dispatch = useDispatch<AppDispatch>();
  // Deduplica: no disparar un Toast nuevo mientras el error anterior no se resuelva
  const activeToastRef = useRef<string | null>(null);

  useEffect(() => {
    if (!isError || !error) {
      // Si el error se resolvió, limpiamos el registro.
      if (activeToastRef.current) {
        unregisterRetryHandler(activeToastRef.current);
        activeToastRef.current = null;
      }
      return;
    }

    // Sólo 5xx o red
    const isCritical = isServerError(error) || isNetworkError(error);
    if (!isCritical) return;

    // No duplicar
    if (activeToastRef.current) return;

    const actionId = nanoid();
    registerRetryHandler(actionId, refetch);
    activeToastRef.current = actionId;

    dispatch(
      showToast({
        kind: "error",
        message: extractErrorMessage(error),
        actionLabel: "Reintentar",
        actionId,
        autoDismissMs: 0, // sticky hasta que el user actúe
      }),
    );

    return () => {
      unregisterRetryHandler(actionId);
      if (activeToastRef.current === actionId) {
        activeToastRef.current = null;
      }
    };
  }, [dispatch, error, isError, refetch]);
}

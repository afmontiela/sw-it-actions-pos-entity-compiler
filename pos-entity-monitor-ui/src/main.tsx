import React from "react";
import ReactDOM from "react-dom/client";
import { Provider } from "react-redux";
import { BrowserRouter } from "react-router-dom";
import { MotionConfig } from "framer-motion";
import { store } from "@/app/store";
import { AppRoutes } from "@/app/routes";
import "@/index.css";

const rootEl = document.getElementById("root");
if (!rootEl) {
  throw new Error("No se encontró el elemento #root en index.html");
}

ReactDOM.createRoot(rootEl).render(
  <React.StrictMode>
    <Provider store={store}>
      <BrowserRouter>
        <MotionConfig reducedMotion="user">
          <AppRoutes />
        </MotionConfig>
      </BrowserRouter>
    </Provider>
  </React.StrictMode>,
);

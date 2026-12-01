import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MotionConfig } from "framer-motion";
import { App } from "./shell";
import "./styles.css";

const client = new QueryClient({
  defaultOptions: {
    queries: { retry: false, staleTime: 15_000, refetchOnReconnect: "always", networkMode: "always" },
    mutations: { retry: false, networkMode: "always" }
  }
});

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={client}>
        <BrowserRouter><App /></BrowserRouter>
      </QueryClientProvider>
    </MotionConfig>
  </StrictMode>
);

if (import.meta.env.PROD && "serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    const assets = [
      ...Array.from(document.querySelectorAll<HTMLScriptElement>("script[src]"), script => script.src),
      ...Array.from(document.querySelectorAll<HTMLLinkElement>('link[rel="stylesheet"]'), link => link.href)
    ];
    const cacheAssets = (worker: ServiceWorker | null) => worker?.postMessage({ type: "CACHE_ASSETS", assets });
    navigator.serviceWorker.addEventListener("controllerchange", () => cacheAssets(navigator.serviceWorker.controller));
    navigator.serviceWorker.register("/sw.js").then(async () => {
      const ready = await navigator.serviceWorker.ready;
      cacheAssets(navigator.serviceWorker.controller ?? ready.active);
    }).catch(() => { /* Online functionality remains available. */ });
  });
}

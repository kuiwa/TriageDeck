import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { RetailApp } from "./RetailApp";
import "../shared/theme.css";
import "./retail.css";

const queryClient = new QueryClient();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RetailApp />
    </QueryClientProvider>
  </StrictMode>,
);

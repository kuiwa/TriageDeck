import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { RetailApp } from "./RetailApp";
import "../shared/theme.css";

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <RetailApp />
  </StrictMode>,
);

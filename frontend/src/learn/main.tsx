import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { LearnApp } from "./LearnApp";
import "../shared/theme.css";
import "./learn.css";

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <LearnApp />
  </StrictMode>,
);

import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { LandingApp } from "./LandingApp";
import { I18nProvider, initLocale } from "../shared/i18n";
import "../shared/theme.css";
import "./landing.css";

const initialLocale = initLocale();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <I18nProvider initialLocale={initialLocale}>
      <LandingApp />
    </I18nProvider>
  </StrictMode>
);

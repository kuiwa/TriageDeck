import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App } from "./App";
import { I18nProvider, initLocale } from "./shared/i18n";
import "./shared/theme.css";
import "./styles.css";

const queryClient = new QueryClient();

// 渲染前定语言：?lang= → 本地偏好 → 浏览器 → zh。locale=zh 时 app 文案与改动前一致。
const initialLocale = initLocale();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <I18nProvider initialLocale={initialLocale}>
      <QueryClientProvider client={queryClient}>
        <App />
      </QueryClientProvider>
    </I18nProvider>
  </StrictMode>
);

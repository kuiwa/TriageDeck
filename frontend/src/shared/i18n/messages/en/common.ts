import { common as zhCommon } from "../zh/common";

type CommonKey = keyof typeof zhCommon;

export const common: { [K in CommonKey]: string } = {
  "common.action.login": "Sign in",
  "common.action.enter": "Open console",
  "common.language.switch": "Switch language",
  "common.language.switchTo": "Switch to {language}",
  "common.brand.tagline": "Alert triage · unified audit",
};

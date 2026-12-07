import { useMutation } from "@tanstack/react-query";
import { collectWeather } from "../../../shared/api/apiClient";

/**
 * 手动触发所有已注册城市的天气采集。
 */
export function useWeatherCollect(accessToken: string | null) {
  return useMutation<{ count: number }, Error, void>({
    mutationFn: async () => {
      if (!accessToken) throw new Error("NO_TOKEN");
      return await collectWeather(accessToken);
    },
  });
}
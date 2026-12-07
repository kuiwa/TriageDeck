import { useMutation } from "@tanstack/react-query";
import type { WeatherCollectResult } from "../../../shared/api/apiClient";
import { collectWeather } from "../../../shared/api/apiClient";

/**
 * 手动触发所有已注册城市的天气采集。
 */
export function useWeatherCollect(accessToken: string | null) {
  return useMutation<WeatherCollectResult, Error, void>({
    mutationFn: async () => {
      if (!accessToken) throw new Error("未登录或登录已过期，请重新登录");
      return await collectWeather(accessToken);
    },
  });
}
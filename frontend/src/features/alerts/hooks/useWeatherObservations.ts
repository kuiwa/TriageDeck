import { useQuery } from "@tanstack/react-query";
import type { WeatherObservationSeries } from "../../../shared/api/types";
import { fetchWeatherObservations } from "../../../shared/api/apiClient";

/** 某城市某个业务日期的观测曲线（按时间升序，最多 500 点）。 */
export function useWeatherObservations(
  locationKey: string | null,
  date: string | null,
  enabled = true,
) {
  return useQuery<WeatherObservationSeries, Error>({
    queryKey: ["weather", "observations", locationKey ?? "", date ?? ""],
    queryFn: () => fetchWeatherObservations(locationKey ?? "", date ?? ""),
    enabled: enabled && !!locationKey && !!date,
    staleTime: 60_000,
  });
}

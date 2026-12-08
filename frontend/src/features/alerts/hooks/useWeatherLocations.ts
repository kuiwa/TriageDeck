import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import type { WeatherLocationList } from "../../../shared/api/types";
import {
  addWeatherLocation,
  fetchWeatherLocations,
  removeWeatherLocation,
  type WeatherLocationRequest,
} from "../../../shared/api/apiClient";

/**
 * 天气城市注册表：列表 + 增删。
 * 删除后停止后续采集，但不会删除该城市已有告警（由每日过期任务清理）。
 */
export function useWeatherLocations(enabled = true) {
  const queryClient = useQueryClient();

  const query = useQuery<WeatherLocationList, Error>({
    queryKey: ["weather", "locations"],
    queryFn: () => fetchWeatherLocations(),
    enabled,
    staleTime: 30_000,
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ["weather", "locations"] });
    void queryClient.invalidateQueries({ queryKey: ["weather", "rules"] });
  };

  const add = useMutation({
    mutationFn: (request: WeatherLocationRequest) => addWeatherLocation(request),
    onSuccess: invalidate,
  });

  const remove = useMutation({
    mutationFn: (location: string) => removeWeatherLocation(location),
    onSuccess: invalidate,
  });

  return {
    locations: query.data?.locations ?? [],
    persisted: query.data?.persisted ?? false,
    isLoading: query.isLoading,
    isError: query.isError,
    error: query.error,
    refetch: query.refetch,
    addLocation: add.mutateAsync,
    isAdding: add.isPending,
    addError: add.error,
    removeLocation: remove.mutateAsync,
    isRemoving: remove.isPending,
    removeError: remove.error,
  };
}

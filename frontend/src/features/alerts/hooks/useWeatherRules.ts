import { useMutation, useQuery } from "@tanstack/react-query";
import type { WeatherRulesUpdateRequest, WeatherRulesView } from "../../../shared/api/types";
import {
  fetchWeatherRules,
  updateWeatherRules,
} from "../../../shared/api/apiClient";
import { ApiRequestError } from "../../../shared/api/apiError";

/**
 * 天气门限规则：查询 + 热更新。
 * 保存后后端立即生效，无需重启。无权限时不发查询。
 */
export function useWeatherRules(accessToken: string | null, enabled = true) {
  const query = useQuery<WeatherRulesView, Error>({
    queryKey: ["weather", "rules"],
    queryFn: async () => {
      if (!accessToken) throw new ApiRequestError("UNAUTHORIZED");
      return await fetchWeatherRules(accessToken);
    },
    enabled: enabled && !!accessToken,
    staleTime: 30_000,
  });

  const mutation = useMutation<WeatherRulesView, Error, WeatherRulesUpdateRequest>({
    mutationFn: async (rules) => {
      if (!accessToken) throw new ApiRequestError("UNAUTHORIZED");
      return await updateWeatherRules(accessToken, rules);
    },
  });

  return {
    rules: query.data,
    isLoading: query.isLoading,
    isError: query.isError,
    error: query.error,
    refetch: query.refetch,
    updateRules: mutation.mutateAsync,
    isUpdating: mutation.isPending,
    updateError: mutation.error,
  };
}
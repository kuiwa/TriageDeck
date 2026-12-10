import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  getGuestbookMessages,
  postGuestbookMessage,
  type GuestbookMessagePage,
  type GuestbookMessageView,
} from "../../../shared/api/apiClient";
import { ApiRequestError } from "../../../shared/api/apiError";

export function useGuestbookMessages(
  accessToken: string | null,
  page: number,
  size: number,
  enabled: boolean,
) {
  return useQuery<GuestbookMessagePage>({
    queryKey: ["guestbook", "messages", page, size],
    queryFn: async () => {
      if (!accessToken) throw new ApiRequestError("NO_TOKEN");
      return getGuestbookMessages(page, size);
    },
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
  });
}

export function usePostGuestbookMessage() {
  const queryClient = useQueryClient();
  return useMutation<GuestbookMessageView, Error, string>({
    mutationFn: (content) => postGuestbookMessage(content),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ["guestbook", "messages"] });
    },
  });
}
